package com.komuta.merkezi.ui.screens

import androidx.compose.ui.platform.LocalView
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.data.hardware.FlipperIrSender
import com.komuta.merkezi.data.ir.AcFan
import com.komuta.merkezi.data.ir.AcMode
import com.komuta.merkezi.data.ir.AcProtocol
import com.komuta.merkezi.data.ir.AcState
import com.komuta.merkezi.data.ir.IrDeviceType
import com.komuta.merkezi.data.ir.IrFile
import com.komuta.merkezi.data.ir.IrFunction
import com.komuta.merkezi.data.ir.IrSignal
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.flipper.FlipperStatus
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.MenuEntry
import com.komuta.merkezi.ui.components.cyberdeck.MenuList
import com.komuta.merkezi.ui.components.cyberdeck.MonoLine
import com.komuta.merkezi.ui.components.cyberdeck.Notice
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.components.cyberdeck.moveSelection
import com.komuta.merkezi.ui.theme.Cd
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/*
 * AION IR ağacı: Hazır Komutlar → Cihaz Türü → komut, Klima Kontrol, Öğren, Kayıtlı.
 * Hiçbir kod uydurulmaz: TV/projeksiyon sinyalleri Flipper SD kartındaki evrensel kütüphaneden,
 * klima sinyalleri protokol kodlayıcılarından, kayıtlı kumandalar Flipper dosyalarından gelir.
 */

/** Tarama parçası: Flipper'a her seferinde en çok bu kadar sinyal yazılır. */
private const val SCAN_CHUNK = 40

private class Row2(val label: String, val detail: String? = null, val enabled: Boolean = true, val run: () -> Unit)

/** Sayaçlı liste; ◀▶ [onSide] ile değer değiştirir (null dönerse ◀ geri gider). */
@Composable
private fun RowScreen(
    title: String,
    rows: List<Row2>,
    selected: Int,
    onSelect: (Int) -> Unit,
    hint: String,
    status: String? = null,
    notice: String? = null,
    noticeColor: androidx.compose.ui.graphics.Color = Cd.Cyan,
    onKey: (DeckKey) -> Boolean = { false },
) {
    val sel = selected.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
    OnDeckKey { key ->
        if (onKey(key)) return@OnDeckKey
        when (key) {
            DeckKey.Up, DeckKey.Down -> onSelect(moveSelection(key, sel, rows.size))
            DeckKey.Ok, DeckKey.Enter -> rows.getOrNull(sel)?.takeIf { it.enabled }?.run?.invoke()
            else -> {}
        }
    }
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader(title, if (rows.isEmpty()) "0/0" else "${sel + 1}/${rows.size}")
        notice?.let { Notice(it, noticeColor) }
        MenuList(rows.map { MenuEntry(it.label, it.detail, it.enabled) }, sel, Modifier.weight(1f), onSelect) { i ->
            rows.getOrNull(i)?.takeIf { it.enabled }?.run?.invoke()
        }
        status?.let { MonoLine(it, if (it.startsWith("HATA")) Cd.Red else Cd.Green, 9) }
        KeyHint(hint)
    }
}

// ───────────────────────────── Cihaz türü ─────────────────────────────

@Composable
fun IrTypesScreen() {
    val deck = LocalDeck.current
    var selected by remember { mutableIntStateOf(0) }
    val rows = IrDeviceType.entries.map { type ->
        val tag = when {
            type == IrDeviceType.AirConditioner -> "protokol"
            type.libraryFiles.isNotEmpty() -> "Flipper kütüphanesi"
            else -> "kendi kumandan"
        }
        Row2(type.label, tag) {
            if (type == IrDeviceType.AirConditioner) deck.navigate(DeckScreen.IrAc) else deck.openIrType(type)
        }
    } + Row2("Klasik liste", "NEC · özel kod") { deck.navigate(DeckScreen.InfraredCommands) } +
        Row2("Geri") { deck.back() }
    RowScreen(
        "CİHAZ TÜRÜ", rows, selected, { selected = it }, "▲▼ seç · OK aç · ◀ geri",
        notice = "Videoda ${IrDeviceType.VIDEO_TOTAL} türün ilk ${IrDeviceType.entries.size}'sı göründü; kalanlar tahmin edilmedi.",
    )
}

// ───────────────────────────── Komut listesi ─────────────────────────────

@Composable
fun IrCommandsScreen() {
    val deck = LocalDeck.current
    val c = LocalContainer.current
    val learned by c.settings.irLearned.collectAsState()
    val type = deck.irType
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableIntStateOf(0) }

    if (type.libraryFiles.isEmpty()) {
        RowScreen(
            type.label, listOf(
                Row2("Öğren", "Flipper ile") { deck.navigate(DeckScreen.IrLearn) },
                Row2("Kayıtlı", "Flipper dosyaları") { deck.navigate(DeckScreen.IrSaved) },
                Row2("Geri") { deck.back() },
            ),
            selected, { selected = it }, "OK aç · ◀ geri",
            notice = "Flipper'ın evrensel kütüphanesinde ${type.label} yok. Kendi kumandanızı Flipper'a öğretip buradan gönderin.",
            noticeColor = Cd.Amber,
        )
        return
    }
    val locale = java.util.Locale("tr", "TR")
    val needle = query.lowercase(locale)
    val matches = type.functions.filter { needle.isEmpty() || it.label.lowercase(locale).contains(needle) || it.libraryName.lowercase().contains(query.lowercase()) }
    val rows = listOf(Row2("Komut ara", if (query.isEmpty()) "yazın" else "\"$query\"") { deck.setKeyboardFocus(true) }) +
        matches.map { f -> Row2(f.label, if (type.key(f) in learned) "kayıtlı ✓" else f.libraryName) { deck.openIrCommand(type, f) } } +
        Row2("Geri") { deck.back() }
    RowScreen(
        type.label, rows, selected, { selected = it }, "OK aç · harfler aramaya yazılır · ◀ geri",
    ) { key ->
        when {
            key is DeckKey.Text && key.value.all { it.isLetterOrDigit() || it == ' ' || it == '+' || it == '-' } -> {
                query = (query + key.value).take(16); selected = 0; true
            }
            key == DeckKey.Backspace -> { query = query.dropLast(1); selected = 0; true }
            else -> false
        }
    }
}

// ───────────────────────────── Komut gönderme / evrensel tarama ─────────────────────────────

@Composable
fun IrCommandScreen() {
    val deck = LocalDeck.current
    val c = LocalContainer.current
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    val type = deck.irType
    val function = deck.irFunction
    val key = type.key(function)
    val learned by c.settings.irLearned.collectAsState()
    val favorites by c.settings.irFavorites.collectAsState()
    val connection by c.flipper.connection.collectAsState()
    val ready = connection.status == FlipperStatus.READY
    val sender = remember { FlipperIrSender(c.flipper.client) }
    var signals by remember { mutableStateOf<List<IrSignal>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var index by remember { mutableIntStateOf(-1) } // son gönderilen sinyal
    var job by remember { mutableStateOf<Job?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var selected by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) { onDispose { job?.cancel(); sender.close() } }

    LaunchedEffect(ready) {
        if (!ready || signals != null) return@LaunchedEffect
        status = "Kütüphane Flipper'dan okunuyor (ilk seferde uzun sürer)…"
        try {
            signals = c.irLibrary.load(type).filter { it.name == function.libraryName }
            status = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            status = null
            loadError = e.message ?: "Kütüphane okunamadı"
        }
    }

    suspend fun sendAt(i: Int) {
        val list = signals ?: return
        val start = i - i % SCAN_CHUNK
        val part = list.subList(start, minOf(list.size, start + SCAN_CHUNK))
        sender.sendContent(FlipperIrSender.SCAN_PATH, IrFile.build(part) { n, _ -> "S$n" }, "S${i - start}")
        index = i
    }
    fun run(block: suspend () -> Unit) {
        if (sending || scanning) return
        if (!ready) { feedback.reject(); status = "HATA: Flipper bağlı değil"; return }
        sending = true
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = "HATA: ${e.message}"
                feedback.reject()
            } finally {
                sending = false
            }
        }
    }
    fun step(delta: Int) {
        val list = signals
        if (list.isNullOrEmpty()) { feedback.reject(); return }
        run {
            val next = if (index < 0) 0 else (index + delta + list.size) % list.size
            status = "Gönderiliyor ${next + 1}/${list.size}…"
            sendAt(next)
            status = "GÖNDERİLDİ ${next + 1}/${list.size} — cihaz tepki verdiyse 'Bu çalıştı'"
            feedback.confirm()
        }
    }
    fun stopScan() {
        job?.cancel(); job = null; scanning = false
        if (index >= 0) status = "DURDURULDU ${index + 1}/${signals?.size ?: 0}. sinyalde"
    }
    fun startScan() {
        val list = signals
        if (list.isNullOrEmpty() || sending) { feedback.reject(); return }
        if (!ready) { feedback.reject(); status = "HATA: Flipper bağlı değil"; return }
        scanning = true
        job = scope.launch {
            try {
                var i = if (index < 0 || index >= list.size - 1) 0 else index + 1
                while (isActive && i < list.size) {
                    status = "TARANIYOR ${i + 1}/${list.size} — cihaz tepki verince OK"
                    sendAt(i)
                    delay(700)
                    i++
                }
                status = "Tarama bitti (${list.size} sinyal)"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = "HATA: ${e.message}"
                feedback.reject()
            } finally {
                scanning = false
            }
        }
    }

    val saved = learned[key]
    val total = signals?.size ?: 0
    val favKey = "$COMMAND_FAVORITE$key"
    val rows = if (scanning) {
        listOf(Row2("DURDUR", "${index + 1}/$total") { stopScan() })
    } else buildList {
        if (saved != null) {
            add(Row2("Gönder", "kayıtlı sinyal", ready) {
                run {
                    sender.sendContent(FlipperIrSender.SIGNAL_PATH, IrFile.build(listOf(IrSignal("S0", saved))), "S0")
                    status = "GÖNDERİLDİ (kayıtlı sinyal)"
                    feedback.confirm()
                }
            })
            add(Row2("Kaydı unut") { c.settings.removeIrSignal(key); feedback.button() })
        }
        add(Row2("Sonraki sinyali dene", if (total > 0) "${index + 1}/$total" else "…", ready && total > 0) { step(1) })
        add(Row2("Önceki sinyali dene", null, ready && index >= 0) { step(-1) })
        add(Row2("Otomatik tara", null, ready && total > 0) { startScan() })
        add(Row2("Bu çalıştı: kaydet", if (index >= 0) "sinyal ${index + 1}" else null, index >= 0) {
            signals?.getOrNull(index)?.let { c.settings.saveIrSignal(key, it.body) }
            status = "Kaydedildi: bundan sonra 'Gönder' yalnız bu sinyali yollar"
            feedback.confirm()
        })
        add(Row2(if (favKey in favorites) "★ Favorilerden çıkar" else "☆ Favorilere ekle") { c.settings.toggleIrFavorite(favKey); feedback.button() })
        add(Row2("Geri") { deck.back() })
    }
    RowScreen(
        "${type.label} · ${function.label}", rows, selected, { selected = it },
        if (scanning) "OK / ESC durdur" else "OK uygula · ◀ geri",
        status = status,
        notice = loadError ?: when {
            !ready -> "Flipper bağlı değil. Bu sinyaller Flipper'ın kızılötesi vericisinden gönderilir."
            signals != null && total == 0 -> "Kütüphanede '${function.libraryName}' sinyali yok."
            else -> null
        },
        noticeColor = if (loadError != null) Cd.Red else Cd.Amber,
    ) { k ->
        when {
            scanning && (k == DeckKey.Esc || k == DeckKey.Ok || k == DeckKey.Enter) -> { stopScan(); true }
            scanning -> true
            k == DeckKey.Esc -> { deck.back(); true }
            else -> false
        }
    }
}

/** Favori listesinde cihaz komutlarını hazır komutlardan ayıran önek. */
const val COMMAND_FAVORITE = "cmd:"

// ───────────────────────────── Klima ─────────────────────────────

private fun decodeAc(saved: String): Pair<AcProtocol, AcState> {
    val p = saved.split('|')
    val protocol = AcProtocol.entries.firstOrNull { it.name == p.getOrNull(0) } ?: AcProtocol.Coolix
    val base = AcState()
    return protocol to AcState(
        power = p.getOrNull(5)?.toBooleanStrictOrNull() ?: base.power,
        mode = AcMode.entries.firstOrNull { it.name == p.getOrNull(1) } ?: base.mode,
        temp = protocol.clampTemp(p.getOrNull(2)?.toIntOrNull() ?: base.temp),
        fan = AcFan.entries.firstOrNull { it.name == p.getOrNull(3) } ?: base.fan,
        swing = p.getOrNull(4)?.toBooleanStrictOrNull() ?: base.swing,
    )
}

private val TIMER_MINUTES = listOf(1, 15, 30, 60, 120)

private fun <T> List<T>.cycle(current: T, delta: Int): T = this[(indexOf(current) + delta + size) % size]

@Composable
fun IrAcScreen() {
    val deck = LocalDeck.current
    val c = LocalContainer.current
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    val connection by c.flipper.connection.collectAsState()
    val ready = connection.status == FlipperStatus.READY
    val phone = c.infrared.available
    val sender = remember { FlipperIrSender(c.flipper.client) }
    DisposableEffect(Unit) { onDispose { sender.close() } }
    val initial = remember { decodeAc(c.settings.acState) }
    var protocol by remember { mutableStateOf(initial.first) }
    var state by remember { mutableStateOf(initial.second) }
    var selected by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }

    fun update(p: AcProtocol = protocol, s: AcState = state) {
        protocol = p
        state = s.copy(temp = p.clampTemp(s.temp))
        c.settings.acState = listOf(p.name, state.mode.name, state.temp, state.fan.name, state.swing, state.power).joinToString("|")
        feedback.dial()
    }
    fun transmit(timings: IntArray, what: String) {
        if (sending) return
        if (!phone && !ready) { feedback.reject(); status = "HATA: Flipper bağlı değil"; return }
        sending = true
        status = "Gönderiliyor…"
        scope.launch {
            try {
                if (phone) c.infrared.sendRaw(timings).getOrThrow()
                else sender.sendContent(FlipperIrSender.SIGNAL_PATH, IrFile.build(listOf(IrFile.raw("AC", timings))), "AC")
                status = "GÖNDERİLDİ: $what"
                feedback.confirm()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = "HATA: ${e.message}"
                feedback.reject()
            } finally {
                sending = false
            }
        }
    }

    // Kapatma zamanlayıcısı telefonda sayar; süre dolunca o anki protokolle "kapat" gönderilir
    var timerMinutes by remember { mutableIntStateOf(30) }
    var timerLeft by remember { mutableStateOf<Int?>(null) }
    var timerJob by remember { mutableStateOf<Job?>(null) }
    val view = LocalView.current
    DisposableEffect(timerLeft != null) {
        view.keepScreenOn = timerLeft != null
        onDispose { view.keepScreenOn = false }
    }
    fun startTimer() {
        if (!phone && !ready) { feedback.reject(); status = "HATA: Flipper bağlı değil"; return }
        val deadline = SystemClock.elapsedRealtime() + timerMinutes * 60_000L
        timerLeft = timerMinutes
        status = "Zamanlayıcı bu ekran açık kaldığı sürece çalışır"
        feedback.confirm()
        timerJob = scope.launch {
            while (SystemClock.elapsedRealtime() < deadline) {
                timerLeft = ((deadline - SystemClock.elapsedRealtime() + 59_999) / 60_000).toInt()
                delay(1_000)
            }
            timerLeft = null
            transmit(protocol.encode(state.copy(power = false)), "zamanlayıcı: ${protocol.label} KAPAT")
        }
    }

    // Sıra videodaki gibi: Güç, Mod, Sıcaklık, Fan hızı, Salınım, Dene, Timer. Başta protokol seçimi.
    val changers: List<((Int) -> Unit)?> = listOf(
        { d -> update(p = AcProtocol.entries.cycle(protocol, d)) },
        { _ -> update(s = state.copy(power = !state.power)) },
        { d -> update(s = state.copy(mode = AcMode.entries.cycle(state.mode, d))) },
        { d -> update(s = state.copy(temp = if (state.temp + d > protocol.maxTemp) protocol.minTemp else if (state.temp + d < protocol.minTemp) protocol.maxTemp else state.temp + d)) },
        { d -> update(s = state.copy(fan = AcFan.entries.cycle(state.fan, d))) },
        if (protocol.swingIsToggle) null else { _ -> update(s = state.copy(swing = !state.swing)) },
        null, // Dene
        if (timerLeft != null) null else { d -> timerMinutes = TIMER_MINUTES.cycle(timerMinutes, d); feedback.dial() },
    )
    val rows = listOf(
        Row2("Protokol: ${protocol.label}", protocol.brands) { changers[0]!!(1) },
        Row2("Güç — ${if (state.power) "Açık" else "Kapalı"}") { changers[1]!!(1) },
        Row2("Mod — ${state.mode.label}") { changers[2]!!(1) },
        Row2("Sıcaklık — ${state.temp} C", "◀▶") { changers[3]!!(1) },
        Row2("Fan hızı — ${state.fan.label}") { changers[4]!!(1) },
        if (protocol.swingIsToggle) Row2("Salınım aç/kapa", "gönderir") { transmit(protocol.swingToggle()!!, "salınım aç/kapa") }
        else Row2("Salınım — ${if (state.swing) "Açık" else "Kapalı"}") { changers[5]!!(1) },
        Row2("Dene", "gönder") {
            val summary = if (state.power) "${protocol.label} ${state.mode.label} ${state.temp}C fan ${state.fan.label}" else "${protocol.label} KAPAT"
            transmit(protocol.encode(state), summary)
        },
        if (timerLeft != null) Row2("Timer — $timerLeft dk sonra kapat", "OK iptal") {
            timerJob?.cancel(); timerJob = null; timerLeft = null
            status = "Zamanlayıcı iptal edildi"
        }
        else Row2("Timer — $timerMinutes dk sonra kapat", "◀▶ · OK başlat", phone || ready) { startTimer() },
        Row2("Geri") { deck.back() },
    )
    RowScreen(
        "KLİMA", rows, selected, { selected = it }, "◀▶ değer · OK uygula/gönder",
        status = status,
        notice = when {
            phone -> "Telefonun vericisinden gönderilir. Klimada denenmedi: tepki yoksa başka protokol seçin."
            ready -> "Flipper'dan gönderilir. Klimada denenmedi: tepki yoksa başka protokol seçin."
            else -> "Flipper bağlı değil: ayar yapabilirsiniz, göndermek için bağlanın."
        },
        noticeColor = if (phone || ready) Cd.Cyan else Cd.Amber,
    ) { k ->
        when (k) {
            DeckKey.Left, DeckKey.Right -> {
                val change = changers.getOrNull(selected)
                if (change != null) change(if (k == DeckKey.Left) -1 else 1)
                else if (k == DeckKey.Left) deck.back()
                true
            }
            else -> false
        }
    }
}

// ───────────────────────────── Öğren ─────────────────────────────

@Composable
fun IrLearnScreen() {
    val deck = LocalDeck.current
    val c = LocalContainer.current
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    val connection by c.flipper.connection.collectAsState()
    val ready = connection.status == FlipperStatus.READY
    var selected by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val rows = listOf(
        Row2("Flipper'da Infrared'i aç", "ekranı göster", ready) {
            if (busy) return@Row2
            busy = true
            status = "Flipper'da Infrared açılıyor…"
            scope.launch {
                try {
                    c.flipper.client.startApp("Infrared")
                    status = null
                    deck.navigate(DeckScreen.FlipperLive)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    status = "HATA: ${e.message}"
                    feedback.reject()
                } finally {
                    busy = false
                }
            }
        },
        Row2("Kayıtlı kumandalar") { deck.navigate(DeckScreen.IrSaved) },
        Row2("Geri") { deck.back() },
    )
    RowScreen(
        "ÖĞREN", rows, selected, { selected = it }, "OK uygula · ◀ geri",
        status = status,
        notice = if (ready) "Açılan ekranda Learn New Remote'u seçin, kumandayı Flipper'a doğrultup düğmeye basın ve Save ile kaydedin. Kayıt 'Kayıtlı'da görünür."
        else "Öğrenme Flipper'ın kızılötesi alıcısıyla yapılır. Önce Flipper'ı bağlayın.",
        noticeColor = if (ready) Cd.Cyan else Cd.Amber,
    )
}

// ───────────────────────────── Kayıtlı ─────────────────────────────

private const val IR_DIR = "/ext/infrared"

@Composable
fun IrSavedScreen() {
    val deck = LocalDeck.current
    val c = LocalContainer.current
    val connection by c.flipper.connection.collectAsState()
    val ready = connection.status == FlipperStatus.READY
    val learned by c.settings.irLearned.collectAsState()
    var files by remember { mutableStateOf<List<String>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableIntStateOf(0) }
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        try {
            files = c.flipper.client.list(IR_DIR)
                .filter { !it.isDirectory && it.name.endsWith(".ir", true) && !it.name.startsWith("KomutaMerkezi") }
                .map { it.name }
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message
        }
    }
    val rows = learned.keys.sorted().mapNotNull { key ->
        IrDeviceType.parseKey(key)?.let { (type, f) -> Row2("${type.label} · ${f.label}", "çalışan sinyal") { deck.openIrCommand(type, f) } }
    } + files.orEmpty().map { name -> Row2(name.removeSuffix(".ir"), "Flipper") { deck.openIrFile("$IR_DIR/$name") } } +
        Row2("Geri") { deck.back() }
    RowScreen(
        "KAYITLI", rows, selected, { selected = it }, "OK aç · ◀ geri",
        notice = error?.let { "HATA: $it" } ?: when {
            !ready -> "Flipper'daki kumandaları görmek için Flipper'ı bağlayın."
            files == null -> "Flipper okunuyor…"
            files!!.isEmpty() && learned.isEmpty() -> "Henüz kayıt yok. 'Öğren' ile kumandanızı kaydedin."
            else -> null
        },
        noticeColor = if (error != null) Cd.Red else Cd.Amber,
    )
}

@Composable
fun IrSavedFileScreen() {
    val deck = LocalDeck.current
    val c = LocalContainer.current
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    val path = deck.irFile
    val connection by c.flipper.connection.collectAsState()
    val ready = connection.status == FlipperStatus.READY
    val sender = remember { FlipperIrSender(c.flipper.client) }
    DisposableEffect(Unit) { onDispose { sender.close() } }
    var names by remember { mutableStateOf<List<String>?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var selected by remember { mutableIntStateOf(0) }
    LaunchedEffect(ready) {
        if (!ready || path.isEmpty()) return@LaunchedEffect
        try {
            names = IrFile.parse(c.flipper.client.readFile(path).decodeToString()).map { it.name }.distinct()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            status = "HATA: ${e.message}"
        }
    }
    val rows = names.orEmpty().map { name ->
        Row2(name, null, ready) {
            if (sending) return@Row2
            sending = true
            status = "Gönderiliyor…"
            scope.launch {
                try {
                    sender.sendExisting(path, name)
                    status = "GÖNDERİLDİ: $name"
                    feedback.confirm()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    status = "HATA: ${e.message}"
                    feedback.reject()
                } finally {
                    sending = false
                }
            }
        }
    } + Row2("Geri") { deck.back() }
    RowScreen(
        path.substringAfterLast('/').removeSuffix(".ir").ifEmpty { "KUMANDA" }, rows, selected, { selected = it },
        "OK gönder · ◀ geri",
        status = status,
        notice = if (!ready) "Flipper bağlı değil." else if (names == null && status == null) "Dosya okunuyor…" else null,
        noticeColor = Cd.Amber,
    )
}
