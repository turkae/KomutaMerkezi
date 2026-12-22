package com.komuta.merkezi.data.marauder

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Seri hat (gerçekte USB; testte sahte). */
interface MarauderLink {
    /** Tümü yazılamazsa false. */
    fun write(bytes: ByteArray): Boolean
    fun close()
}

interface MarauderLinkListener {
    fun onBytes(bytes: ByteArray, length: Int)

    /** Hat beklenmedik biçimde koptu. */
    fun onClosed(reason: String)
}

fun interface MarauderLinkOpener {
    /** Açamazsa anlaşılır Türkçe mesajlı istisna fırlatır. */
    suspend fun open(listener: MarauderLinkListener): MarauderLink
}

/** Kullanıcı USB iznini vermedi: kendiliğinden yeniden denenmez (izin penceresi tekrar tekrar açılmasın). */
class UsbDeniedException : IllegalStateException("USB izni verilmedi. Bağlanmak için tekrar dokunup İZİN VER'i seçin")

enum class MarauderStatus(val label: String) {
    DISCONNECTED("Bağlı değil"),
    CONNECTING("Bağlanıyor"),
    CHECKING("Kart yoklanıyor"),
    CONNECTED("Bağlı"),
    NO_RESPONSE("Yanıt yok"),
    ERROR("Hata"),
}

data class LogLine(val outgoing: Boolean, val text: String, val corrupt: Boolean = false)

data class MarauderState(
    val status: MarauderStatus = MarauderStatus.DISCONNECTED,
    val message: String? = null,
    val running: MarauderTool? = null,
    val data: MarauderData = MarauderData(),
    val log: List<LogLine> = emptyList(),
    val rxLines: Int = 0,
    val corruptLines: Int = 0,
)

data class MarauderTiming(
    val replyTimeoutMs: Long = 3_000,
    /** "stopscan" sonrası kartın boşa çıkması için bekleme. */
    val idleGapMs: Long = 400,
    val reconnectDelayMs: Long = 1_500,
    val reconnectAttempts: Int = 8,
)

/**
 * Marauder ile seri oturum: bağlanma, yoklama, komut sırası, zaman aşımı, kopma ve yeniden bağlanma.
 * Komutlar tek sırayla gider; her komutun "#komut" yankısı beklenir.
 */
class MarauderSession(
    private val scope: CoroutineScope,
    private val opener: MarauderLinkOpener,
    private val timing: MarauderTiming = MarauderTiming(),
) {
    private val _state = MutableStateFlow(MarauderState())
    val state: StateFlow<MarauderState> = _state.asStateFlow()

    private val parser = MarauderParser()
    private val sendLock = Mutex()
    private val echoes = MutableStateFlow(Echo(0, ""))
    @Volatile private var link: MarauderLink? = null
    @Volatile private var generation = 0
    private var connectJob: Job? = null
    @Volatile private var denied = false

    private data class Echo(val count: Int, val command: String)

    fun connect() {
        if (connectJob?.isActive == true || link != null) return
        val gen = ++generation
        connectJob = scope.launch {
            if (openLink(gen)) probe(gen)
        }
    }

    fun disconnect() {
        generation++
        connectJob?.cancel()
        closeLink()
        _state.update { it.copy(status = MarauderStatus.DISCONNECTED, message = null, running = null) }
    }

    fun send(request: MarauderRequest) {
        val gen = generation
        if (link == null) {
            _state.update { it.copy(message = "Önce karta bağlanın") }
            return
        }
        scope.launch { sendNow(gen, request) }
    }

    fun stop() {
        val gen = generation
        if (link == null) return
        scope.launch {
            sendLock.withLock {
                if (gen != generation) return@withLock
                if (awaitEcho("stopscan", "stopscan")) {
                    parser.stream = null
                    _state.update { it.copy(running = null, message = "Durduruldu") }
                }
            }
        }
    }

    fun clearResults() {
        _state.update { it.copy(data = MarauderData(), log = emptyList(), rxLines = 0, corruptLines = 0) }
    }

    private suspend fun openLink(gen: Int): Boolean {
        _state.update { it.copy(status = MarauderStatus.CONNECTING, message = null, running = null) }
        denied = false
        return try {
            val assembler = LineAssembler()
            val opened = opener.open(object : MarauderLinkListener {
                override fun onBytes(bytes: ByteArray, length: Int) {
                    if (gen == generation) assembler.feed(bytes, length).forEach(::receive)
                }

                override fun onClosed(reason: String) = lost(gen, reason)
            })
            if (gen != generation) {
                opened.close()
                false
            } else {
                link = opened
                true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            denied = e is UsbDeniedException
            if (gen == generation) _state.update { it.copy(status = MarauderStatus.ERROR, message = e.message ?: "Seri hat açılamadı") }
            false
        }
    }

    /** Karşıda gerçekten Marauder var mı: "info" cevabında sürüm satırı beklenir. */
    private suspend fun probe(gen: Int) {
        _state.update { it.copy(status = MarauderStatus.CHECKING, message = null) }
        sendLock.withLock {
            parser.stream = null
            write(MarauderTool.LEAVE.command.substringBefore(' '))
            delay(timing.idleGapMs)
            repeat(2) {
                if (gen != generation) return
                parser.query = MarauderTool.INFO
                _state.update { s -> s.copy(data = s.data.clearedFor(MarauderTool.INFO)) }
                write(MarauderTool.INFO.command)
                val version = withTimeoutOrNull(timing.replyTimeoutMs) { state.first { s -> "Version" in s.data.info } }
                if (version != null) {
                    _state.update { s -> s.copy(status = MarauderStatus.CONNECTED, message = "Marauder ${s.data.info["Version"]}") }
                    return
                }
            }
            if (gen == generation) {
                _state.update { it.copy(status = MarauderStatus.NO_RESPONSE, message = NO_REPLY) }
            }
        }
    }

    private suspend fun sendNow(gen: Int, request: MarauderRequest) = sendLock.withLock {
        if (gen != generation) return@withLock
        val tool = request.tool
        if (tool.needsIdle) {
            parser.stream = null
            write(MarauderTool.LEAVE.command.substringBefore(' '))
            _state.update { it.copy(running = null) }
            delay(timing.idleGapMs)
        }
        if (tool.stream) parser.stream = tool else parser.query = tool
        _state.update { it.copy(data = it.data.clearedFor(tool), message = null) }
        if (!awaitEcho(request.line, request.secretShown)) return@withLock
        _state.update {
            it.copy(
                status = MarauderStatus.CONNECTED,
                running = when {
                    tool.stream -> tool
                    tool == MarauderTool.LEAVE || tool == MarauderTool.REBOOT -> null
                    else -> it.running
                },
            )
        }
    }

    /** Komutu yazar ve kartın yankısını bekler; gelmezse durumu "yanıt yok" yapar. */
    private suspend fun awaitEcho(line: String, shown: String): Boolean {
        val before = echoes.value.count
        if (!write(line, shown)) return false
        val ok = withTimeoutOrNull(timing.replyTimeoutMs) { echoes.first { it.count > before && it.command == line } } != null
        if (!ok) _state.update { it.copy(status = MarauderStatus.NO_RESPONSE, message = NO_REPLY, running = null) }
        return ok
    }

    private fun write(line: String, shown: String = line): Boolean {
        val l = link ?: return false
        appendLog(LogLine(outgoing = true, text = shown))
        val ok = runCatching { l.write((line + "\n").toByteArray(Charsets.UTF_8)) }.getOrDefault(false)
        if (!ok) _state.update { it.copy(message = "Karta yazılamadı: kabloyu ve köprüyü kontrol edin") }
        return ok
    }

    private fun receive(line: SerialLine) {
        val shown = SECRET.replace(line.text) { it.groupValues[1] + "••••••" }
        val event = if (line.corrupt) null else parser.parse(line.text)
        _state.update {
            var next = it.copy(
                log = (it.log + LogLine(false, shown, line.corrupt)).takeLast(LOG_LIMIT),
                rxLines = it.rxLines + 1,
                corruptLines = it.corruptLines + if (line.corrupt) 1 else 0,
            )
            if (event != null) next = next.copy(data = next.data.apply(event))
            if (event is MarauderEvent.BoardError) next = next.copy(message = event.text)
            next
        }
        if (event is MarauderEvent.Echo) echoes.update { Echo(it.count + 1, event.command) }
    }

    private fun appendLog(line: LogLine) {
        _state.update { it.copy(log = (it.log + line).takeLast(LOG_LIMIT)) }
    }

    private fun lost(gen: Int, reason: String) {
        if (gen != generation) return
        val next = ++generation
        closeLink()
        parser.stream = null
        _state.update { it.copy(status = MarauderStatus.CONNECTING, message = "$reason · yeniden bağlanılıyor", running = null) }
        connectJob = scope.launch {
            repeat(timing.reconnectAttempts) {
                delay(timing.reconnectDelayMs)
                if (next != generation) return@launch
                if (openLink(next)) {
                    probe(next)
                    return@launch
                }
                if (denied) return@launch
            }
            if (next == generation) _state.update { it.copy(status = MarauderStatus.DISCONNECTED, message = reason) }
        }
    }

    private fun closeLink() {
        val l = link
        link = null
        runCatching { l?.close() }
    }

    companion object {
        private const val LOG_LIMIT = 400
        private val SECRET = Regex("""(join -a \d+ -p ).+""")
        const val NO_REPLY =
            "Karttan yanıt gelmedi. Flipper'da GPIO > USB-UART Bridge açık mı, kart Flipper'a takılı mı ve kartta Marauder yazılımı yüklü mü?"
    }
}
