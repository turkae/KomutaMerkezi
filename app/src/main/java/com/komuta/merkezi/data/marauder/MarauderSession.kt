package com.komuta.merkezi.data.marauder

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import java.util.concurrent.atomic.AtomicInteger

/** Seri hat (gerçekte USB; testte sahte). */
interface MarauderLink {
    /** Tümü yazılamazsa false. */
    fun write(bytes: ByteArray): Boolean
    fun close()
}

interface MarauderLinkListener {
    fun onBytes(bytes: ByteArray, length: Int)

    /** Android izin penceresi açıldı; kullanıcının cevabı bekleniyor. */
    fun onPermissionPrompt() {}

    /** Hat beklenmedik biçimde koptu. */
    fun onClosed(reason: String)
}

interface MarauderLinkOpener {
    /** Açılabilecek bir seri cihaz takılı mı (izin istemez). */
    fun devicePresent(): Boolean

    /** Açamazsa anlaşılır Türkçe mesajlı istisna fırlatır; gerekirse izin ister. */
    suspend fun open(listener: MarauderLinkListener): MarauderLink
}

/** Kullanıcı USB iznini vermedi: kendiliğinden yeniden denenmez (izin penceresi tekrar tekrar açılmasın). */
class UsbDeniedException(message: String = "USB izni verilmedi. Tekrar denemek için dokunun ve İZİN VER'i seçin") :
    IllegalStateException(message)

enum class MarauderStatus(val label: String) {
    DISCONNECTED("Bağlı değil"),
    CONNECTING("Bağlanıyor"),
    PERMISSION("USB izni bekleniyor"),
    DENIED("USB izni yok"),
    WAITING_DEVICE("Kablo bekleniyor"),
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
    /** Bir komut ya da kart yoklaması sürüyor; bitmeden yenisi kabul edilmez. */
    val busy: Boolean = false,
    /** Yankısı beklenen komutun ekrandaki adı. */
    val pendingTool: MarauderTool? = null,
) {
    /** Seri hat açık (komut gönderilebilir). */
    val linked: Boolean
        get() = status == MarauderStatus.CHECKING || status == MarauderStatus.CONNECTED || status == MarauderStatus.NO_RESPONSE

    /** Bağlanma sürüyor; yeni bağlanma başlatılmaz, yalnız vazgeçilebilir. */
    val connecting: Boolean
        get() = status == MarauderStatus.CONNECTING || status == MarauderStatus.PERMISSION || status == MarauderStatus.WAITING_DEVICE
}

data class MarauderTiming(
    val replyTimeoutMs: Long = 3_000,
    /** "stopscan" yankısından sonra kartın boşa çıkması için bekleme. */
    val idleGapMs: Long = 400,
    /** Cihaz takılı mı diye bakma aralığı ve takıldıktan sonra oturması için bekleme. */
    val reconnectDelayMs: Long = 1_000,
    /** Takılı cihaz açılamazsa en fazla deneme. */
    val reconnectAttempts: Int = 3,
    /** Kablo bu süre içinde takılmazsa beklemekten vazgeçilir. */
    val waitDeviceMs: Long = 10 * 60_000,
)

/**
 * Marauder ile seri oturum: bağlanma, yoklama, komut sırası, zaman aşımı, kopma ve yeniden bağlanma.
 *
 * Kurallar:
 * - Her bağlantı bir "kuşak"tır. Kesme ya da kopma kuşağı kapatır: o kuşağın bütün işleri iptal edilir,
 *   sonradan gelen baytlar yok sayılır.
 * - Aynı anda tek komut vardır; sürerken gelen istek kuyruğa alınmaz, reddedilir.
 * - Ayrıştırma bağlamı komut gönderilince değil, kartın "#komut" yankısı gelince değişir: yankıdan
 *   önceki satırlar yeni komuta yazılmaz.
 * - Kopan bağlantıdaki komut kendiliğinden yeniden gönderilmez.
 * - Port kapanmadan yenisi açılmaz.
 */
class MarauderSession(
    private val scope: CoroutineScope,
    private val opener: MarauderLinkOpener,
    private val timing: MarauderTiming = MarauderTiming(),
) {
    private val _state = MutableStateFlow(MarauderState())
    val state: StateFlow<MarauderState> = _state.asStateFlow()

    /** Geçerli "kuşak" sayacı: her [connect]/[disconnect] ve her yeniden bağlanma denemesinde artar.
     * Salt okunur, davranışı değiştirmez; oturum bazlı izleme (LabScope denetim kaydı) içindir. */
    val generationId: Int get() = generation

    private val parser = MarauderParser()
    private val lock = Any()
    private val commandLock = Mutex()
    private val fatalErrors = AtomicInteger(0)

    // Hepsi [lock] altında yazılır
    @Volatile private var generation = 0
    @Volatile private var link: MarauderLink? = null
    private var work: Job = Job(scope.coroutineContext[Job])
    private var closing: Job? = null
    private var owner: Any? = null

    /** Yankısı beklenen komut; [onEcho] okuma iş parçacığında, sonraki satırlardan önce çalışır. */
    private class Pending(val line: String, val echo: CompletableDeferred<Unit>, val onEcho: () -> Unit)

    @Volatile private var pending: Pending? = null
    @Volatile private var denied = false

    /** Kullanıcı isteğiyle bağlanır (reddedilmiş izin de burada yeniden istenir). Zaten bağlıysa bir şey yapmaz. */
    fun connect() {
        synchronized(lock) {
            val status = state.value.status
            if (link != null || status == MarauderStatus.CONNECTING || status == MarauderStatus.PERMISSION) return
            val gen = newGeneration()
            _state.update { it.copy(status = MarauderStatus.CONNECTING, message = null) }
            scope.launch(work) { if (openLink(gen)) probe(gen) }
        }
    }

    fun disconnect() {
        synchronized(lock) {
            if (link == null && state.value.status == MarauderStatus.DISCONNECTED) return
            newGeneration()
            _state.update { it.copy(status = MarauderStatus.DISCONNECTED, message = null) }
        }
    }

    fun send(request: MarauderRequest) {
        synchronized(lock) {
            val gen = generation
            if (!ready()) return
            val version = state.value.data.info["Version"]
            if (!request.tool.availableOn(version)) {
                _state.update { it.copy(message = "\"${request.tool.title}\" karttaki Marauder $version sürümünde yok") }
                return
            }
            exclusive(request.tool) { sendNow(gen, request) }
        }
    }

    fun stop() {
        synchronized(lock) {
            val gen = generation
            if (ready()) exclusive(null) {
                if (awaitEcho(gen, "stopscan") { parser.stream = null }) {
                    _state.update { it.copy(running = null, message = "Durduruldu") }
                }
            }
        }
    }

    /** Komut yalnız hat açık ve yoklama başlamışken alınır. [lock] altında çağrılır. */
    private fun ready(): Boolean {
        val s = state.value
        if (link != null && s.linked) return true
        _state.update { it.copy(message = if (s.connecting) "Bağlantı sürüyor, bitince tekrar dokunun" else "Önce karta bağlanın") }
        return false
    }

    fun clearResults() {
        _state.update { it.copy(data = MarauderData(), log = emptyList(), rxLines = 0, corruptLines = 0) }
    }

    /** Eski kuşağı kapatır: işleri iptal eder, bekleyen komutu düşürür, portu kapatır. [lock] altında çağrılır. */
    private fun newGeneration(): Int {
        generation++
        work.cancel()
        work = Job(scope.coroutineContext[Job])
        pending?.echo?.cancel()
        pending = null
        owner = null
        parser.stream = null
        parser.query = null
        closeLink()
        _state.update { it.copy(running = null, busy = false, pendingTool = null) }
        return generation
    }

    /** Kapatma okuma/yazmanın bitmesini bekleyebilir; arayüz iş parçacığı tutulmaz. [lock] altında çağrılır. */
    private fun closeLink() {
        val old = link ?: return
        link = null
        val previous = closing
        closing = scope.launch(Dispatchers.IO) {
            previous?.join()
            runCatching { old.close() }
        }
    }

    /** Komutu çalıştırır; bir komut sürüyorsa reddeder. [lock] altında çağrılır. */
    private fun exclusive(tool: MarauderTool?, block: suspend () -> Unit) {
        if (owner != null) {
            _state.update { it.copy(message = "Önceki komut sürüyor, bitince tekrar dokunun") }
            return
        }
        val token = Any()
        owner = token
        _state.update { it.copy(busy = true, pendingTool = tool, message = null) }
        scope.launch(work) {
            try {
                commandLock.withLock { block() }
            } finally {
                release(token)
            }
        }
    }

    private fun release(token: Any) {
        synchronized(lock) {
            if (owner === token) {
                owner = null
                _state.update { it.copy(busy = false, pendingTool = null) }
            }
        }
    }

    private suspend fun openLink(gen: Int): Boolean {
        val previous = synchronized(lock) {
            if (gen != generation) return false
            _state.update { it.copy(status = MarauderStatus.CONNECTING) }
            closing
        }
        previous?.join()
        denied = false
        return try {
            val assembler = LineAssembler()
            val opened = opener.open(object : MarauderLinkListener {
                override fun onBytes(bytes: ByteArray, length: Int) {
                    if (gen == generation) assembler.feed(bytes, length).forEach { receive(gen, it) }
                }

                override fun onPermissionPrompt() {
                    if (gen == generation) {
                        _state.update { it.copy(status = MarauderStatus.PERMISSION, message = "Açılan pencerede İZİN VER'e dokunun") }
                    }
                }

                override fun onClosed(reason: String) = lost(gen, reason)
            })
            // Açılırken kullanıcı vazgeçtiyse port açık bırakılmaz
            val current = synchronized(lock) {
                if (gen == generation) link = opened
                gen == generation
            }
            if (!current) opened.close()
            current
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            denied = e is UsbDeniedException
            val status = if (denied) MarauderStatus.DENIED else MarauderStatus.ERROR
            synchronized(lock) {
                if (gen == generation) _state.update { it.copy(status = status, message = e.message ?: "Seri hat açılamadı") }
            }
            false
        }
    }

    /** Karşıda gerçekten Marauder var mı: "info" cevabında sürüm satırı beklenir. Sürerken komut alınmaz. */
    private suspend fun probe(gen: Int, note: String? = null) {
        val token = Any()
        synchronized(lock) {
            if (gen != generation) return
            owner = token
            _state.update { it.copy(status = MarauderStatus.CHECKING, message = null, busy = true) }
        }
        try {
            val found = commandLock.withLock { findMarauder(gen) }
            // Sonuç ve kilidin bırakılması tek adım: "Bağlı" görünen oturum komut kabul eder
            synchronized(lock) {
                if (gen != generation) return
                owner = null
                _state.update {
                    it.copy(
                        status = if (found) MarauderStatus.CONNECTED else MarauderStatus.NO_RESPONSE,
                        message = if (found) "Marauder ${it.data.info["Version"]}" + note.orEmpty() else NO_REPLY,
                        busy = false,
                    )
                }
            }
        } finally {
            release(token)
        }
    }

    private suspend fun findMarauder(gen: Int): Boolean {
        // Kart önceki oturumdan tarama yapıyor olabilir
        awaitEcho(gen, "stopscan", report = false) { parser.stream = null }
        repeat(2) {
            val echoed = awaitEcho(gen, MarauderTool.INFO.command, report = false) {
                parser.query = MarauderTool.INFO
                _state.update { s -> s.copy(data = s.data.clearedFor(MarauderTool.INFO)) }
            }
            if (echoed && withTimeoutOrNull(timing.replyTimeoutMs) { state.first { s -> "Version" in s.data.info } } != null) return true
        }
        return false
    }

    private fun report(gen: Int, status: MarauderStatus, message: String) {
        synchronized(lock) {
            if (gen == generation) _state.update { it.copy(status = status, message = message) }
        }
    }

    private suspend fun sendNow(gen: Int, request: MarauderRequest) {
        val tool = request.tool
        if (tool.needsIdle) {
            val idle = awaitEcho(gen, "stopscan") {
                parser.stream = null
                _state.update { it.copy(running = null) }
            }
            // Kart durdurmayı onaylamadıysa asıl komut körlemesine gönderilmez
            if (!idle) return
            delay(timing.idleGapMs)
        }
        val errorsBefore = fatalErrors.get()
        val echoed = awaitEcho(gen, request.line, request.secretShown) {
            if (tool.stream) parser.stream = tool else parser.query = tool
            _state.update { it.copy(data = it.data.clearedFor(tool)) }
        }
        if (!echoed) return
        synchronized(lock) {
            if (gen != generation) return
            _state.update {
                val refused = fatalErrors.get() != errorsBefore
                it.copy(
                    status = MarauderStatus.CONNECTED,
                    running = when {
                        refused -> it.running
                        tool.stream -> tool
                        tool == MarauderTool.LEAVE || tool == MarauderTool.REBOOT -> null
                        else -> it.running
                    },
                )
            }
        }
    }

    /** Komutu yazar ve kartın yankısını bekler. [report] ise gelmediğinde durum "yanıt yok" olur. */
    private suspend fun awaitEcho(
        gen: Int,
        line: String,
        shown: String = line,
        report: Boolean = true,
        onEcho: () -> Unit,
    ): Boolean {
        val waiting = Pending(line, CompletableDeferred(), onEcho)
        val target = synchronized(lock) {
            if (gen != generation) return false
            pending = waiting
            link
        } ?: return false
        try {
            appendLog(LogLine(outgoing = true, text = shown))
            // Kesme bu arada başladıysa hiçbir şey yazılmaz
            if (gen != generation) return false
            if (!runCatching { target.write((line + "\n").toByteArray(Charsets.UTF_8)) }.getOrDefault(false)) {
                report(gen, MarauderStatus.NO_RESPONSE, WRITE_FAILED)
                return false
            }
            val ok = withTimeoutOrNull(timing.replyTimeoutMs) { waiting.echo.await() } != null
            if (!ok && report) {
                report(gen, MarauderStatus.NO_RESPONSE, NO_REPLY)
                synchronized(lock) { if (gen == generation) _state.update { it.copy(running = null) } }
            }
            return ok
        } finally {
            if (pending === waiting) pending = null
        }
    }

    /** Kuşak denetimi ve veriye yazma bölünmez: kesilen bağlantının satırı sonradan işlenmez. */
    private fun receive(gen: Int, line: SerialLine) {
        synchronized(lock) { if (gen == generation) accept(line) }
    }

    private fun accept(line: SerialLine) {
        val shown = SECRET.replace(line.text) { it.groupValues[1] + "••••••" }
        val event = if (line.corrupt) null else parser.parse(line.text)
        val answered = (event as? MarauderEvent.Echo)?.let { echo -> pending?.takeIf { it.line == echo.command } }
        answered?.onEcho?.invoke()
        _state.update {
            var next = it.copy(
                log = (it.log + LogLine(false, shown, line.corrupt)).takeLast(LOG_LIMIT),
                rxLines = it.rxLines + 1,
                corruptLines = it.corruptLines + if (line.corrupt) 1 else 0,
            )
            if (event != null) next = next.copy(data = next.data.apply(event))
            if (event is MarauderEvent.BoardError) {
                next = next.copy(message = "Kart hatası: ${event.text}", running = if (event.fatal) null else next.running)
            }
            next
        }
        if (event is MarauderEvent.BoardError && event.fatal) {
            fatalErrors.incrementAndGet()
            parser.stream = null
        }
        answered?.echo?.complete(Unit)
    }

    private fun appendLog(line: LogLine) {
        _state.update { it.copy(log = (it.log + line).takeLast(LOG_LIMIT)) }
    }

    /** Hat koptu: kaynakları kapat, cihaz yeniden takılana kadar bekle, sonra denetimli olarak bağlan. */
    private fun lost(gen: Int, reason: String) {
        synchronized(lock) {
            if (gen != generation) return
            val interrupted = owner != null || state.value.running != null
            val next = newGeneration()
            _state.update { it.copy(status = MarauderStatus.WAITING_DEVICE, message = "$reason. Takılınca yeniden bağlanılacak") }
            val note = if (interrupted) " · yarım kalan komut tekrar gönderilmedi" else null
            scope.launch(work) { reconnect(next, reason, note) }
        }
    }

    private suspend fun reconnect(gen: Int, reason: String, note: String?) {
        var waited = 0L
        var attempts = 0
        while (gen == generation && attempts < timing.reconnectAttempts) {
            delay(timing.reconnectDelayMs)
            if (gen != generation) return
            if (!opener.devicePresent()) {
                waited += timing.reconnectDelayMs
                if (waited >= timing.waitDeviceMs) break
                synchronized(lock) { if (gen == generation) _state.update { it.copy(status = MarauderStatus.WAITING_DEVICE) } }
                continue
            }
            attempts++
            if (openLink(gen)) {
                probe(gen, note)
                return
            }
            // İzin reddi: pencere tekrar tekrar açılmaz, kullanıcı kendisi dener
            if (denied) return
        }
        synchronized(lock) {
            if (gen == generation && state.value.status != MarauderStatus.ERROR) {
                _state.update { it.copy(status = MarauderStatus.DISCONNECTED, message = reason) }
            }
        }
    }

    companion object {
        private const val LOG_LIMIT = 400
        private val SECRET = Regex("""(join -a \d+ -p ).+""")
        const val WRITE_FAILED = "Karta yazılamadı: kabloyu ve Flipper'daki köprüyü kontrol edin"
        const val NO_REPLY =
            "Karttan yanıt gelmedi. Flipper'da GPIO > USB-UART Bridge açık mı, kart Flipper'a takılı mı ve kartta Marauder yazılımı yüklü mü?"
    }
}
