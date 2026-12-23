package com.komuta.merkezi.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.data.flipper.FlipperScreenReader
import com.komuta.merkezi.data.flipper.NavStep
import com.komuta.merkezi.data.flipper.ScreenText
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.flipper.FlipperFile
import com.komuta.merkezi.flipper.FlipperRpc
import com.komuta.merkezi.flipper.FlipperScreenFrame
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
import com.komuta.merkezi.ui.theme.hudText
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private fun fmtSize(bytes: Long): String = when {
    bytes < 1024 -> "${bytes}B"
    bytes < 1024 * 1024 -> "${bytes / 1024}KB"
    else -> "${bytes / (1024 * 1024)}MB"
}

/** Flipper Zero BLE eşleştirme / bağlantı yöneticisi. Bağlı değilken sahte başarı göstermez. */
@Composable
fun FlipperManagerScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val conn by c.flipper.connection.collectAsState()
    val info by c.flipper.info.collectAsState()
    val scan by c.flipper.scan.collectAsState()
    val trail by c.flipper.events.collectAsState()
    val infoErr by c.flipper.infoError.collectAsState()
    val counts by c.flipper.byteCounts.collectAsState()
    val granted = rememberPermission { c.permissions.bluetoothGranted }
    var selected by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }
    var noteBad by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    DisposableEffect(Unit) { onDispose { c.flipper.stopScan() } }

    val ready = conn.status == FlipperStatus.READY
    val busy = conn.status == FlipperStatus.BONDING || conn.status == FlipperStatus.CONNECTING || conn.status == FlipperStatus.DISCOVERING
    val btOn = c.flipper.bluetoothEnabled

    /** Flipper'a bir komut gönderip sonucu alt satırda gösterir. */
    fun task(label: String, block: suspend () -> String) {
        note = "$label…"; noteBad = false
        scope.launch {
            try {
                note = block(); noteBad = false
                feedback.confirm()
            } catch (e: Exception) {
                note = "HATA: ${e.message}"; noteBad = true
                feedback.reject()
            }
        }
    }

    // (etiket, ayrıntı, eylem)
    val actions: List<Triple<String, String?, () -> Unit>> = buildList {
        if (ready) {
            add(Triple("Kontrol Merkezi (Araçlar)", "TÜRKÇE", { deck.navigate(DeckScreen.FlipperControl) }))
            add(Triple("Flipper Ekranı (Canlı Kumanda)", "EKRAN", { deck.navigate(DeckScreen.FlipperLive) }))
            add(Triple("Dosya Gezgini (SD Kart)", null, { deck.navigate(DeckScreen.FlipperFiles) }))
            add(Triple("Yüklü Uygulamalar (.fap)", null, { deck.navigate(DeckScreen.FlipperApps) }))
            for ((label, app) in listOf("Kızılötesi uygulamasını aç" to "Infrared", "iButton uygulamasını aç" to "iButton", "GPIO uygulamasını aç" to "GPIO")) {
                add(Triple(label, "EKRAN", {
                    task("$app açılıyor") { c.flipper.client.startApp(app); deck.navigate(DeckScreen.FlipperLive); "$app açıldı" }
                }))
            }
            add(Triple("Kayıtlı IR Kumandalar", null, { deck.navigate(DeckScreen.Remote) }))
            add(Triple("Flipper'ı Bul (uyarı çaldır)", null, {
                task("Uyarı gönderiliyor") { c.flipper.client.findDevice(); "Flipper uyarı verdi: ses, ışık, titreşim" }
            }))
            add(Triple("Saati Eşitle", null, {
                task("Saat eşitleniyor") { c.flipper.client.syncClock(); "Flipper saati telefonla eşitlendi" }
            }))
            add(Triple("Bağlantıyı Test Et", null, {
                task("Ping") {
                    val ms = c.flipper.client.ping() ?: throw IllegalStateException("yanıt yok")
                    "Flipper yanıt verdi: $ms ms"
                }
            }))
            add(Triple("Bilgileri Yenile", null, {
                task("Bilgiler okunuyor") {
                    c.flipper.client.refreshInfo() ?: throw IllegalStateException("bilgi okunamadı")
                    "Bilgiler güncellendi"
                }
            }))
            add(Triple("Bağlantıyı Kes", null, { c.flipper.disconnect() }))
        } else if (busy) {
            add(Triple("İptal Et", conn.status.name, { c.flipper.disconnect() }))
        } else {
            if (conn.status == FlipperStatus.ERROR && conn.address != null) {
                add(Triple("Tekrar Dene", conn.deviceName, { c.flipper.retry() }))
                if (conn.canForget) {
                    add(Triple("Eşleşmeyi Unut ve Yeniden Eşleştir", null, {
                        if (!c.flipper.forgetAndRepair()) {
                            note = "Otomatik silinemedi: Android Bluetooth ayarlarından Flipper'ı unutun"; noteBad = true
                        }
                    }))
                }
            }
            if (!btOn && granted) add(Triple("Bluetooth Ayarlarını Aç", null, { c.flipper.openBluetoothSettings() }))
            add(Triple(if (scan.scanning) "Taramayı Durdur" else "Flipper Zero Tara (BLE + USB)", null, {
                if (!granted) deck.permissionRequester?.invoke()
                if (scan.scanning) c.flipper.stopScan() else c.flipper.startScan()
            }))
            scan.devices.forEach { d ->
                val detail = when {
                    d.usb -> "USB KABLO"
                    else -> (d.rssi?.let { "${it}dBm" } ?: "") + (if (d.bonded) " EŞLİ" else "") + (if (!d.likelyFlipper) " ?" else "")
                }
                add(Triple(d.name, detail, { c.flipper.connect(d) }))
            }
            add(Triple(if (scan.showAll) "Liste: tüm BLE cihazları" else "Liste: yalnız Flipper", "DEĞİŞTİR", { c.flipper.toggleShowAll() }))
        }
        add(Triple("Yerel Android donanımını kullan", null, { deck.home() }))
    }

    LaunchedEffect(granted) { if (conn.status == FlipperStatus.DISCONNECTED) c.flipper.startScan() }
    LaunchedEffect(actions.size) { if (selected >= actions.size) selected = 0 }
    LaunchedEffect(ready) { if (!ready) note = null }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, actions.size)
            DeckKey.Ok, DeckKey.Enter -> actions.getOrNull(selected)?.third?.invoke()
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("FLIPPER ZERO", if (ready) "BAĞLI" else "BAĞLI DEĞİL")
        // Ekran küçük (320x208): üstteki bilgi kısa tutulur ki düğmeler ve cihaz listesi hep görünsün
        when {
            ready -> {
                val i = info
                MonoLine("● ${conn.deviceName ?: "Flipper"}  ·  ${i?.hardwareModel ?: ""} v${i?.hardwareVersion ?: "—"}", Cd.Green, 10)
                MonoLine(
                    "YAZILIM ${i?.firmwareVersion ?: "—"} ${i?.firmwareOrigin ?: ""}  ·  PİL ${i?.batteryPercent?.let { "%$it" } ?: "—"}${i?.batteryState?.let { " ($it)" } ?: ""}",
                    Cd.Text, 9,
                )
                MonoLine(
                    (if (i?.sdPresent == true) "SD ${(i.sdFree ?: 0) / 1_048_576}/${(i.sdTotal ?: 0) / 1_048_576} MB boş" else "SD yok / okunamadı") +
                        "  ·  RADYO ${i?.radioStack ?: "—"}",
                    Cd.Amber, 9,
                )
                if (i == null) MonoLine("BİLGİ OKUNAMADI: ${infoErr ?: "okunuyor…"}", Cd.Red, 8)
            }
            conn.status == FlipperStatus.BONDING -> Notice("EŞLEŞME: ${conn.message}\n(Flipper'daki 6 haneli kodu telefon penceresine girin)", Cd.Cyan)
            busy -> Notice("${conn.status.name}: ${conn.message ?: "Bağlanıyor…"}", Cd.Cyan)
            conn.status == FlipperStatus.ERROR -> Notice("HATA: ${conn.message}", Cd.Red)
            !granted -> PermissionNotice("Bluetooth taraması ve bağlantısı")
            scan.devices.isEmpty() -> Notice("Flipper'ı USB-C ile takın veya Flipper'da Ayarlar > Bluetooth'u açın.", Cd.Amber)
            else -> MonoLine("Listeden Flipper'ınızı seçin", Cd.Amber, 10)
        }
        if (!ready && !busy) {
            if (!btOn && granted) MonoLine("Telefonun Bluetooth'u kapalı", Cd.Red, 9)
            else if (scan.scanning) MonoLine("Aranıyor… BLE: ${scan.bleSeen} cihaz · USB yoklanıyor", Cd.TextDim, 9)
            scan.message?.let { MonoLine(it, Cd.Red, 9) }
        }
        MenuList(
            actions.map { MenuEntry(it.first, it.second) },
            selected, Modifier.weight(1f), { selected = it }, { i -> selected = i; actions[i].third() },
        )
        if (!ready && note == null) trail.takeLast(1).forEach { MonoLine(it, Cd.TextDim, 8) }
        note?.let { MonoLine(it, if (noteBad) Cd.Red else Cd.Green, 9) }
        KeyHint(if (ready) "↑↓ seç · OK uygula · TX ${counts.first}B / RX ${counts.second}B" else "↑↓ seç · OK uygula · PIN çıkarsa telefona girin")
    }
}

private sealed interface Viewer {
    data class TextView(val name: String, val lines: List<String>) : Viewer
    data class IrView(val path: String, val buttons: List<String>) : Viewer
    /** Tek sinyalli Sub-GHz kaydı: dosya yüklendi, OK/dokun ile bir kez gönderilir. */
    data class SubGhzView(val name: String) : Viewer
    /** iButton kaydı: dosya yüklenince taklit otomatik başlar; durdurmak için kapatılır. */
    data class IButtonView(val name: String) : Viewer
}

private sealed interface Listing {
    data object Loading : Listing
    data class Ok(val files: List<FlipperFile>) : Listing
    data class Failed(val message: String) : Listing
}

/** Metin değilse (kontrol karakterleri çoksa) hex dökümü olarak gösterilir. */
private fun looksBinary(b: ByteArray): Boolean {
    if (b.isEmpty()) return false
    val sample = b.take(512)
    val bad = sample.count { val v = it.toInt() and 0xFF; v < 9 || (v in 14..31) || v == 127 }
    return bad * 20 > sample.size
}

private fun hexLines(b: ByteArray): List<String> = b.toList().chunked(8).mapIndexed { i, row ->
    "%04X ".format(i * 8) + row.joinToString(" ") { "%02X".format(it) }
}

/**
 * Flipper Zero dosya gezgini (storage RPC). [irMode] açıkken .ir dosyaları düğme listesi olarak açılır ve
 * seçilen düğme Flipper'ın Infrared uygulaması üzerinden (uzaktan kumanda modunda) tetiklenir.
 */
@Composable
fun FlipperBrowserScreen(
    title: String,
    rootPath: String,
    irMode: Boolean,
    appMode: Boolean = false,
    subGhzMode: Boolean = false,
    iButtonMode: Boolean = false,
) {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val conn by c.flipper.connection.collectAsState()
    val ready = conn.status == FlipperStatus.READY
    var path by remember { mutableStateOf(rootPath) }
    var listing by remember { mutableStateOf<Listing>(Listing.Loading) }
    var reload by remember { mutableIntStateOf(0) }
    var selected by remember { mutableIntStateOf(0) }
    var viewer by remember { mutableStateOf<Viewer?>(null) }
    var scroll by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf<String?>(null) }
    // Flipper'da RPC ile açık bıraktığımız uygulama (Infrared/Sub-GHz/iButton); ekrandan çıkarken kapatılır
    var remoteAppOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    DisposableEffect(Unit) { onDispose { if (remoteAppOpen) c.flipper.client.exitAppAsync() } }

    LaunchedEffect(path, ready, reload) {
        if (!ready) return@LaunchedEffect
        listing = Listing.Loading
        selected = 0
        listing = try {
            Listing.Ok(c.flipper.client.list(path))
        } catch (e: Exception) {
            Listing.Failed(e.message ?: "Dizin okunamadı")
        }
    }

    fun closeViewer() {
        if (remoteAppOpen) {
            remoteAppOpen = false
            c.flipper.client.exitAppAsync()
        }
        viewer = null
        selected = 0
        status = null
    }

    fun openFile(f: FlipperFile) {
        val full = "$path/${f.name}"
        if (appMode) {
            if (!f.name.endsWith(".fap", true)) { status = "Yalnızca .fap uygulamaları açılır"; return }
            scope.launch {
                status = "Flipper'da açılıyor: ${f.name}"
                try {
                    c.flipper.client.startApp(full)
                    deck.navigate(DeckScreen.FlipperLive)
                } catch (e: Exception) {
                    status = "HATA: ${e.message}"
                    feedback.reject()
                }
            }
            return
        }
        if (subGhzMode && f.name.endsWith(".sub", true)) {
            scope.launch {
                status = "Flipper'da yükleniyor…"
                try {
                    c.flipper.client.openSubGhzRemote(full)
                    remoteAppOpen = true
                    viewer = Viewer.SubGhzView(f.name)
                    status = "Hazır: OK/dokun ile gönder"
                    selected = 0
                } catch (e: Exception) {
                    status = "HATA: ${e.message}"
                    feedback.reject()
                }
            }
            return
        }
        if (iButtonMode && f.name.endsWith(".ibtn", true)) {
            scope.launch {
                status = "Flipper'da yükleniyor, taklit başlatılıyor…"
                try {
                    c.flipper.client.openIButtonEmulate(full)
                    remoteAppOpen = true
                    viewer = Viewer.IButtonView(f.name)
                    status = "YAYINLANIYOR — durdurmak için OK/◀"
                    selected = 0
                } catch (e: Exception) {
                    status = "HATA: ${e.message}"
                    feedback.reject()
                }
            }
            return
        }
        scope.launch {
            status = "Okunuyor: ${f.name}"
            try {
                val data = c.flipper.client.readFile(full)
                scroll = 0
                if (irMode && f.name.endsWith(".ir", true)) {
                    val text = String(data, Charsets.UTF_8)
                    val names = text.lines().filter { it.startsWith("name:") }.map { it.removePrefix("name:").trim() }.distinct()
                    status = "Flipper'da kumanda açılıyor…"
                    c.flipper.client.openInfraredRemote(full)
                    remoteAppOpen = true
                    viewer = Viewer.IrView(full, names)
                    status = "Kumanda hazır: düğmeye OK"
                } else {
                    viewer = if (looksBinary(data)) Viewer.TextView("${f.name} (hex)", hexLines(data)) else Viewer.TextView(f.name, String(data, Charsets.UTF_8).lines())
                    status = null
                }
                selected = 0
            } catch (e: Exception) {
                status = "HATA: ${e.message}"
                feedback.reject()
            }
        }
    }

    /** Yüklü Sub-GHz sinyalini gönderir (verici kısa süre açılır). */
    fun sendSubGhz() {
        scope.launch {
            status = "Gönderiliyor…"
            try {
                c.flipper.client.sendSubGhz()
                status = "GÖNDERİLDİ"
                feedback.confirm()
            } catch (e: Exception) {
                status = "HATA: ${e.message}"
                feedback.reject()
            }
        }
    }

    fun pressButton(v: Viewer.IrView, idx: Int) {
        val name = v.buttons.getOrNull(idx) ?: return
        scope.launch {
            status = "Gönderiliyor: $name"
            try {
                c.flipper.client.pressInfraredButton(name)
                status = "TETİKLENDİ: $name"
                feedback.confirm()
            } catch (e: Exception) {
                status = "HATA: ${e.message}"
                feedback.reject()
            }
        }
    }

    val files = (listing as? Listing.Ok)?.files.orEmpty().filter {
        it.isDirectory ||
            (!irMode && !subGhzMode && !iButtonMode) ||
            (irMode && it.name.endsWith(".ir", true)) ||
            (subGhzMode && it.name.endsWith(".sub", true)) ||
            (iButtonMode && it.name.endsWith(".ibtn", true))
    }

    OnDeckKey { key ->
        val v = viewer
        if (v != null) {
            when (key) {
                DeckKey.Left, DeckKey.Esc -> closeViewer()
                DeckKey.Up, DeckKey.Down -> when (v) {
                    is Viewer.TextView -> scroll = (scroll + if (key == DeckKey.Down) 1 else -1).coerceIn(0, (v.lines.size - 1).coerceAtLeast(0))
                    is Viewer.IrView -> selected = moveSelection(key, selected, v.buttons.size)
                    is Viewer.SubGhzView, is Viewer.IButtonView -> {}
                }
                DeckKey.Ok, DeckKey.Enter -> when (v) {
                    is Viewer.IrView -> pressButton(v, selected)
                    is Viewer.SubGhzView -> sendSubGhz()
                    is Viewer.IButtonView -> closeViewer()
                    is Viewer.TextView -> {}
                }
                else -> {}
            }
            return@OnDeckKey
        }
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, files.size)
            DeckKey.Ok, DeckKey.Enter -> {
                if (!ready) deck.navigate(DeckScreen.FlipperManager)
                else if (listing is Listing.Failed) reload++
                else files.getOrNull(selected)?.let { if (it.isDirectory) path = "$path/${it.name}" else openFile(it) }
            }
            DeckKey.Left, DeckKey.Esc ->
                if (path != rootPath && path.contains('/')) path = path.substringBeforeLast('/') else deck.back()
            DeckKey.Right -> if (irMode) deck.navigate(DeckScreen.InfraredCommands)
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader(title, if (ready) "BAĞLI" else "BAĞLI DEĞİL")
        MonoLine(path, Cd.Cyan, 9)
        if (!ready) {
            Notice(
                "BAĞLI DEĞİL - Flipper Zero Bekleniyor\nOK ile Flipper yöneticisini aç" +
                    when {
                        irMode -> "\nSAĞ ▶ ile Android IR vericisini kullan"
                        subGhzMode -> "\nFlipper'daki kayıtlı Sub-GHz (radyo) sinyallerini gönderir"
                        iButtonMode -> "\nFlipper'daki kayıtlı iButton anahtarlarını taklit eder"
                        else -> ""
                    },
                Cd.Amber,
            )
        } else {
            val v = viewer
            when {
                v is Viewer.TextView -> {
                    MonoLine(v.name, Cd.Amber, 10)
                    for (line in v.lines.drop(scroll).take(14)) MonoLine(line, Cd.Text, 9)
                }
                v is Viewer.IrView -> {
                    if (v.buttons.isEmpty()) MonoLine("Bu dosyada düğme bulunamadı", Cd.TextDim, 10)
                    MenuList(v.buttons.map { MenuEntry(it) }, selected, Modifier.weight(1f), { selected = it }, { i ->
                        selected = i
                        pressButton(v, i)
                    })
                }
                v is Viewer.SubGhzView -> Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MonoLine(v.name, Cd.Amber, 10)
                    BigActionButton("📡 GÖNDER", Cd.Cyan) { sendSubGhz() }
                }
                v is Viewer.IButtonView -> Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MonoLine(v.name, Cd.Amber, 10)
                    MonoLine("● YAYINLANIYOR — anahtarı okuyucuya yaklaştırın", Cd.Green, 10)
                    BigActionButton("■ DURDUR", Cd.Red) { closeViewer() }
                }
                listing is Listing.Loading -> MonoLine("Yükleniyor…", Cd.TextDim, 10)
                listing is Listing.Failed -> Notice("${(listing as Listing.Failed).message}\nOK ile yeniden dene · ◀ geri", Cd.Red)
                files.isEmpty() -> MonoLine("(boş dizin)", Cd.TextDim, 10)
                else -> MenuList(
                    files.map { MenuEntry(if (it.isDirectory) "▸ ${it.name}" else it.name, if (it.isDirectory) null else fmtSize(it.size)) },
                    selected, Modifier.weight(1f), { selected = it },
                    { i -> selected = i; files.getOrNull(i)?.let { f -> if (f.isDirectory) path = "$path/${f.name}" else openFile(f) } },
                )
            }
        }
        status?.let { MonoLine(it, if (it.startsWith("HATA")) Cd.Red else Cd.Green, 9) }
        KeyHint(
            when (viewer) {
                is Viewer.IrView -> "↑↓ düğme · OK gönder · ◀ kumandayı kapat"
                is Viewer.SubGhzView -> "OK/dokun: gönder · ◀ kapat"
                is Viewer.IButtonView -> "OK/◀: taklidi durdur"
                else -> "↑↓ seç · OK aç · ◀ üst dizin/geri"
            },
        )
    }
}

/** Sub-GHz/iButton görüntüleyicisinde tek büyük dokunmatik eylem düğmesi. */
@Composable
private fun BigActionButton(label: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(64.dp)
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
            .border(1.4.dp, color, RoundedCornerShape(8.dp))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = hudText(16, color, FontWeight.Bold, mono = true))
    }
}

@Composable
fun FlipperRemoteScreen() = FlipperBrowserScreen("KUMANDA (FLIPPER .ir)", "/ext/infrared", true)

@Composable
fun FlipperSubGhzScreen() = FlipperBrowserScreen("RADYO (FLIPPER .sub)", "/ext/subghz", irMode = false, subGhzMode = true)

@Composable
fun FlipperIButtonScreen() = FlipperBrowserScreen("İBUTTON (FLIPPER .ibtn)", "/ext/ibutton", irMode = false, iButtonMode = true)

@Composable
fun FlipperWifiFilesScreen() = FlipperBrowserScreen("FLIPPER WiFi KAYITLARI", "/ext/apps_data", false)

@Composable
fun FlipperNfcFilesScreen() = FlipperBrowserScreen("FLIPPER NFC / RFID", "/ext/nfc", false)

@Composable
fun FlipperFilesScreen() = FlipperBrowserScreen("FLIPPER DOSYALARI", "/ext", false)

/** Flipper'a kurulu .fap uygulamalarını gezip uzaktan başlatır; ardından canlı ekran açılır. */
@Composable
fun FlipperAppsScreen() = FlipperBrowserScreen("FLIPPER UYGULAMALARI", "/ext/apps", false, appMode = true)

// ---- Canlı ekran -----------------------------------------------------------------------------------

/** Bir akış karesi: büyütülecek görüntü, ham pikseller ve tanınan yazılar. */
private class Shot(val image: ImageBitmap, val pixels: BooleanArray, val texts: List<ScreenText>)

private fun decodeFlipperFrame(f: FlipperScreenFrame, translate: Boolean): Shot? {
    if (f.data.size < 1024) return null
    val pixels = FlipperScreenReader.pixels(f.data, f.orientation)
    val colors = IntArray(128 * 64) { if (pixels[it]) FLIPPER_LCD_FG else FLIPPER_LCD_BG }
    // Dikey yönelimde yazılar döndüğü için çeviri yapılmaz
    val texts = if (translate && f.orientation <= 1) FlipperScreenReader.read(pixels) else emptyList()
    return Shot(Bitmap.createBitmap(colors, 128, 64, Bitmap.Config.ARGB_8888).asImageBitmap(), pixels, texts)
}

/** Flipper'ın ekranını canlı yansıtır; yön tuşları/OK/GERİ Flipper'a iletilir (gerçek uzaktan kontrol). */
@Composable
fun FlipperLiveScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val conn by c.flipper.connection.collectAsState()
    val ready = conn.status == FlipperStatus.READY
    var shot by remember { mutableStateOf<Shot?>(null) }
    var turkish by rememberSaveable { mutableStateOf(true) }
    var navigation by remember { mutableStateOf<Job?>(null) }
    var longArmed by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var streamNote by remember { mutableStateOf<String?>(null) }
    var pressed by remember { mutableIntStateOf(-1) }
    val queue = remember { Channel<Pair<Int, Boolean>>(8, BufferOverflow.DROP_OLDEST) }
    val scope = rememberCoroutineScope()

    // Ekran akışı: bağlantı hazır olunca başlat, ekrandan çıkınca kapat.
    // İlk kare birkaç saniyede gelmezse (Flipper kilitliyse ya da istek kaybolduysa) yeniden denenir;
    // sonsuza dek "Görüntü bekleniyor" yazısında kalınmaz.
    LaunchedEffect(ready) {
        shot = null
        status = null
        if (!ready) { streamNote = null; return@LaunchedEffect }
        var attempt = 0
        while (isActive && shot == null) {
            streamNote = if (attempt == 0) "Ekran akışı başlatılıyor…" else "Görüntü gelmiyor, yeniden deneniyor ($attempt/3)…"
            var error: String? = null
            try {
                c.flipper.client.startScreenStream()
            } catch (e: Exception) {
                error = e.message
            }
            withTimeoutOrNull(5000) { while (shot == null) delay(120) }
            if (shot != null) break
            attempt++
            if (attempt > 3) {
                streamNote = "Görüntü gelmiyor" + (error?.let { ": $it" } ?: "") +
                    ". Yönetici'den Bağlantıyı Kes deyip yeniden bağlanın"
                return@LaunchedEffect
            }
        }
        streamNote = null
    }
    // Çeviri arka planda yapılır; yetişilemeyen kareler atlanır. Dil değişince son kare yeniden işlenir.
    LaunchedEffect(turkish) {
        c.flipper.client.screenFrames.conflate().collect { f ->
            withContext(Dispatchers.Default) { decodeFlipperFrame(f, turkish) }?.let { shot = it; streamNote = null }
        }
    }
    DisposableEffect(Unit) { onDispose { c.flipper.client.stopScreenStreamAsync() } }

    // Tuş kuyruğu: sırayla gönderilir, taşarsa en eski düşer
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        for ((key, long) in queue) {
            try {
                c.flipper.client.pressKey(key, long)
            } catch (e: Exception) {
                status = "HATA: ${e.message}"
            }
        }
    }

    fun send(key: Int, forceLong: Boolean = false) {
        if (!ready) { feedback.reject(); return }
        navigation?.cancel()
        pressed = key
        val long = longArmed || forceLong
        longArmed = false
        queue.trySend(key to long)
        scope.launch { kotlinx.coroutines.delay(140); if (pressed == key) pressed = -1 }
    }

    /** Dokunulan satıra Flipper tuşlarıyla adım adım gider, seçim ona gelince OK basar. */
    fun goTo(target: ScreenText) {
        navigation?.cancel()
        status = "${target.turkish} açılıyor…"
        navigation = scope.launch {
            var failure = "${target.turkish} satırına gidilemedi"
            try {
                for (attempt in 0 until 20) {
                    val texts = shot?.texts.orEmpty()
                    when (val step = FlipperScreenReader.nextStep(texts, target.source)) {
                        NavStep.Confirm -> {
                            c.flipper.client.pressKey(FlipperRpc.InputKey.OK)
                            status = null
                            return@launch
                        }
                        NavStep.Lost -> break
                        is NavStep.Press -> {
                            c.flipper.client.pressKey(step.key)
                            // Ekran değişmeden sıradaki tuşa basılmaz
                            withTimeoutOrNull(1500) { snapshotFlow { shot?.texts.orEmpty() }.first { it != texts } } ?: break
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e.message ?: failure
            }
            status = "HATA: $failure"
        }
    }

    fun choose(t: ScreenText) {
        val texts = shot?.texts.orEmpty()
        val button = t.buttonKey
        when {
            button != null -> send(button)
            FlipperScreenReader.isHeader(t) || FlipperScreenReader.selected(texts) == null -> send(FlipperRpc.InputKey.OK)
            else -> goTo(t)
        }
    }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up -> send(FlipperRpc.InputKey.UP)
            DeckKey.Down -> send(FlipperRpc.InputKey.DOWN)
            DeckKey.Left -> send(FlipperRpc.InputKey.LEFT)
            DeckKey.Right -> send(FlipperRpc.InputKey.RIGHT)
            DeckKey.Ok, DeckKey.Enter -> send(FlipperRpc.InputKey.OK)
            DeckKey.Backspace -> send(FlipperRpc.InputKey.BACK)
            DeckKey.Esc -> if (ready) send(FlipperRpc.InputKey.BACK) else deck.back()
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        ScreenHeader("FLIPPER EKRANI", if (ready) "CANLI" else "BAĞLI DEĞİL")
        if (!ready) {
            Notice("BAĞLI DEĞİL - Flipper Zero Bekleniyor\nFlipper yöneticisinden bağlanın", Cd.Amber)
        } else {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.aspectRatio(2f, matchHeightConstraintsFirst = true)
                    .background(Color(0xFF0A0600), RoundedCornerShape(4.dp))
                    .border(1.dp, Cd.Amber.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                    .padding(2.dp)
                    // Dokunmatik ekran: satıra dokun = o satırı aç, boş yere = OK, basılı tut = uzun OK, kaydır = yön
                    .pointerInput(ready) {
                        detectTapGestures(
                            onTap = { at ->
                                val hit = textAt(shot?.texts.orEmpty(), at.x * 128f / size.width, at.y * 64f / size.height)
                                if (hit != null) choose(hit) else send(FlipperRpc.InputKey.OK)
                            },
                            onLongPress = { send(FlipperRpc.InputKey.OK, forceLong = true) },
                        )
                    }
                    .pointerInput(ready) {
                        var total = Offset.Zero
                        detectDragGestures(
                            onDragStart = { total = Offset.Zero },
                            onDragEnd = { swipeKey(total.x, total.y, 24.dp.toPx())?.let { send(it) } },
                        ) { change, amount ->
                            change.consume()
                            total += amount
                        }
                    },
            ) {
                val current = shot
                if (current != null) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawIntoCanvas {
                            drawImage(
                                current.image, IntOffset.Zero, IntSize(128, 64),
                                IntOffset.Zero, IntSize(size.width.toInt(), size.height.toInt()),
                                filterQuality = FilterQuality.None,
                            )
                            drawTurkishOverlay(it.nativeCanvas, size.width, current.pixels, current.texts)
                        }
                    }
                } else {
                    Text(
                        streamNote ?: "Görüntü bekleniyor…",
                        style = hudText(10, Cd.Amber, mono = true),
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = 12.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            }
            }
            // Ekrandaki satırların büyük Türkçe düğmeleri
            val items = shot?.texts.orEmpty().filter { !FlipperScreenReader.isHeader(it) }
            if (turkish) {
                val chosen = FlipperScreenReader.selected(items)
                // Yükseklik sabit: düğme yokken de ekran zıplamaz, dokunma noktaları kaymaz
                Row(Modifier.fillMaxWidth().height(32.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (t in items) {
                        val mark = when (t.buttonKey) {
                            FlipperRpc.InputKey.LEFT -> "◀ "
                            FlipperRpc.InputKey.RIGHT -> "▶ "
                            FlipperRpc.InputKey.OK -> "● "
                            else -> ""
                        }
                        ScreenChip(mark + t.turkish, t == chosen) { choose(t) }
                    }
                }
            }
            // Ekran üstü tuşlar (dokunmayla ve D-pad ile aynı işi yapar)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                PadKey("◀", pressed == FlipperRpc.InputKey.LEFT, Modifier.weight(1f)) { send(FlipperRpc.InputKey.LEFT) }
                PadKey("▲", pressed == FlipperRpc.InputKey.UP, Modifier.weight(1f)) { send(FlipperRpc.InputKey.UP) }
                PadKey("▼", pressed == FlipperRpc.InputKey.DOWN, Modifier.weight(1f)) { send(FlipperRpc.InputKey.DOWN) }
                PadKey("▶", pressed == FlipperRpc.InputKey.RIGHT, Modifier.weight(1f)) { send(FlipperRpc.InputKey.RIGHT) }
                PadKey("OK", pressed == FlipperRpc.InputKey.OK, Modifier.weight(1f)) { send(FlipperRpc.InputKey.OK) }
                PadKey("GERİ", pressed == FlipperRpc.InputKey.BACK, Modifier.weight(1f)) { send(FlipperRpc.InputKey.BACK) }
                PadKey("UZUN", longArmed, Modifier.weight(1f)) { longArmed = !longArmed }
                PadKey(if (turkish) "TR" else "EN", turkish, Modifier.weight(1f)) { turkish = !turkish }
            }
        }
        status?.let { MonoLine(it, if (it.startsWith("HATA")) Cd.Red else Cd.Cyan, 9) }
        KeyHint("Satıra dokun=aç · kaydır=yön · basılı tut=uzun OK · ESC=GERİ")
    }
}

/** Kaydırma miktarını Flipper yön tuşuna çevirir; eşikten kısa hareket yok sayılır. */
internal fun swipeKey(dx: Float, dy: Float, threshold: Float): Int? = when {
    maxOf(abs(dx), abs(dy)) < threshold -> null
    abs(dx) > abs(dy) -> if (dx > 0) FlipperRpc.InputKey.RIGHT else FlipperRpc.InputKey.LEFT
    else -> if (dy > 0) FlipperRpc.InputKey.DOWN else FlipperRpc.InputKey.UP
}

@Composable
private fun ScreenChip(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.height(32.dp)
            .background(if (active) Cd.Amber.copy(alpha = 0.35f) else Color(0xFF10161E), RoundedCornerShape(16.dp))
            .border(1.dp, if (active) Cd.Amber else Cd.Cyan.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = hudText(11, if (active) Cd.Amber else Cd.Text, FontWeight.Bold), maxLines = 1)
    }
}

@Composable
private fun PadKey(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Box(
        modifier
            .height(30.dp)
            .background(if (active) Cd.Amber.copy(alpha = 0.35f) else Color(0xFF10161E), RoundedCornerShape(4.dp))
            .border(1.dp, if (active) Cd.Amber else Cd.Cyan.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
            .clickable(src, null) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = hudText(11, if (active) Cd.Amber else Cd.Cyan, FontWeight.Bold, mono = true))
    }
}
