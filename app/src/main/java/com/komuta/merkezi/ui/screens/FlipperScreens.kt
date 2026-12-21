package com.komuta.merkezi.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.flipper.FlipperFile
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
import kotlinx.coroutines.launch

/** Flipper Zero BLE eşleştirme / bağlantı yöneticisi. Bağlı değilken sahte başarı göstermez. */
@Composable
fun FlipperManagerScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val conn by c.flipper.connection.collectAsState()
    val info by c.flipper.info.collectAsState()
    val scan by c.flipper.scan.collectAsState()
    val granted = rememberPermission { c.permissions.bluetoothGranted }
    var selected by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    DisposableEffect(Unit) { onDispose { c.flipper.stopScan() } }

    val ready = conn.status == FlipperStatus.READY
    val busy = conn.status == FlipperStatus.BONDING || conn.status == FlipperStatus.CONNECTING || conn.status == FlipperStatus.DISCOVERING

    // (etiket, ayrıntı, eylem)
    val actions: List<Triple<String, String?, () -> Unit>> = buildList {
        if (ready) {
            add(Triple("Bilgileri Yenile", null) { scope.launch { c.flipper.client.refreshInfo() } })
            add(Triple("Dosya Gezgini (WiFi / Kayıtlar)", null) { deck.navigate(DeckScreen.FlipperWifiFiles) })
            add(Triple("Kayıtlı IR Kumandalar", null) { deck.navigate(DeckScreen.Remote) })
            add(Triple("Bağlantıyı Kes", null) { c.flipper.disconnect() })
        } else if (busy) {
            add(Triple("İptal Et", conn.status.name) { c.flipper.disconnect() })
        } else {
            add(Triple(if (scan.scanning) "Taramayı Durdur" else "Flipper Zero Tara", null) {
                if (!granted) deck.permissionRequester?.invoke()
                else if (scan.scanning) c.flipper.stopScan() else c.flipper.startScan()
            })
            scan.devices.forEach { d ->
                add(Triple(d.name, (d.rssi?.let { "${it}dBm" } ?: "") + if (d.bonded) " EŞLİ" else "") { c.flipper.connect(d) })
            }
        }
        add(Triple("Yerel Android donanımını kullan", null) { deck.home() })
    }

    LaunchedEffect(Unit) { if (granted && conn.status == FlipperStatus.DISCONNECTED) c.flipper.startScan() }
    LaunchedEffect(actions.size) { if (selected >= actions.size) selected = 0 }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, actions.size)
            DeckKey.Ok, DeckKey.Enter -> actions.getOrNull(selected)?.third?.invoke()
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("FLIPPER ZERO", if (ready) "BAĞLI" else "BAĞLI DEĞİL")
        when {
            ready -> {
                Text("● ${conn.deviceName ?: "Flipper"}", style = hudText(12, Cd.Green, mono = true))
                val i = info
                MonoLine("DONANIM  ${i?.hardwareName ?: "—"} ${i?.hardwareModel ?: ""} v${i?.hardwareVersion ?: "—"}", Cd.Text, 9)
                MonoLine("YAZILIM  ${i?.firmwareVersion ?: "—"} ${i?.firmwareOrigin ?: ""}", Cd.Text, 9)
                MonoLine("PİL      ${i?.batteryPercent?.let { "%$it" } ?: "—"}   RADYO ${i?.radioStack ?: "—"}", Cd.Cyan, 9)
                MonoLine(
                    if (i?.sdPresent == true) "SD KART  ${(i.sdFree ?: 0) / 1_048_576}/${(i.sdTotal ?: 0) / 1_048_576} MB boş" else "SD KART  yok / okunamadı",
                    Cd.Amber, 9,
                )
            }
            busy -> Notice(conn.message ?: "Bağlanıyor…", Cd.Cyan)
            conn.status == FlipperStatus.ERROR -> Notice("HATA: ${conn.message}", Cd.Red)
            else -> Notice("BAĞLI DEĞİL - Flipper Zero Bekleniyor", Cd.Amber)
        }
        if (!granted) PermissionNotice("Bluetooth taraması ve bağlantısı")
        scan.message?.let { MonoLine(it, Cd.Red, 9) }
        MenuList(
            actions.map { MenuEntry(it.first, it.second) },
            selected, Modifier.weight(1f), { selected = it }, { i -> selected = i; actions[i].third() },
        )
        KeyHint("↑↓ seç · OK uygula · Flipper'da PIN çıkarsa telefona girin")
    }
}

private sealed interface Viewer {
    data class TextView(val name: String, val lines: List<String>) : Viewer
    data class IrView(val path: String, val buttons: List<String>) : Viewer
}

private sealed interface Listing {
    data object Loading : Listing
    data class Ok(val files: List<FlipperFile>) : Listing
    data class Failed(val message: String) : Listing
}

/**
 * Flipper Zero dosya gezgini (storage RPC). [irMode] açıkken .ir dosyaları düğme listesi olarak açılır ve
 * seçilen düğme Flipper'ın Infrared uygulaması üzerinden tetiklenir.
 */
@Composable
fun FlipperBrowserScreen(title: String, rootPath: String, irMode: Boolean) {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val conn by c.flipper.connection.collectAsState()
    val ready = conn.status == FlipperStatus.READY
    var path by remember { mutableStateOf(rootPath) }
    var listing by remember { mutableStateOf<Listing>(Listing.Loading) }
    var selected by remember { mutableIntStateOf(0) }
    var viewer by remember { mutableStateOf<Viewer?>(null) }
    var scroll by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(path, ready) {
        if (!ready) return@LaunchedEffect
        listing = Listing.Loading
        selected = 0
        listing = try {
            Listing.Ok(c.flipper.client.list(path))
        } catch (e: Exception) {
            Listing.Failed(e.message ?: "Dizin okunamadı")
        }
    }

    fun openFile(f: FlipperFile) {
        val full = "$path/${f.name}"
        scope.launch {
            status = "Okunuyor: ${f.name}"
            try {
                val text = String(c.flipper.client.readFile(full), Charsets.UTF_8)
                scroll = 0
                viewer = if (irMode && f.name.endsWith(".ir", true)) {
                    val names = text.lines().filter { it.startsWith("name:") }.map { it.removePrefix("name:").trim() }.distinct()
                    Viewer.IrView(full, names)
                } else {
                    Viewer.TextView(f.name, text.lines())
                }
                selected = 0
                status = null
            } catch (e: Exception) {
                status = "HATA: ${e.message}"
                feedback.reject()
            }
        }
    }

    val files = (listing as? Listing.Ok)?.files.orEmpty().filter { !irMode || it.isDirectory || it.name.endsWith(".ir", true) }

    OnDeckKey { key ->
        val v = viewer
        if (v != null) {
            when (key) {
                DeckKey.Left -> viewer = null
                DeckKey.Up, DeckKey.Down -> when (v) {
                    is Viewer.TextView -> scroll = (scroll + if (key == DeckKey.Down) 1 else -1).coerceIn(0, (v.lines.size - 1).coerceAtLeast(0))
                    is Viewer.IrView -> selected = moveSelection(key, selected, v.buttons.size)
                }
                DeckKey.Ok -> if (v is Viewer.IrView && v.buttons.isNotEmpty()) {
                    val idx = selected
                    scope.launch {
                        status = "Flipper'da tetikleniyor: ${v.buttons[idx]}"
                        try {
                            c.flipper.client.triggerInfraredButton(v.path, idx)
                            status = "TETİKLENDİ: ${v.buttons[idx]}"
                            feedback.confirm()
                        } catch (e: Exception) {
                            status = "HATA: ${e.message}"
                            feedback.reject()
                        }
                    }
                }
                else -> {}
            }
            return@OnDeckKey
        }
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, files.size)
            DeckKey.Ok, DeckKey.Enter -> {
                if (!ready) deck.navigate(DeckScreen.FlipperManager)
                else files.getOrNull(selected)?.let { if (it.isDirectory) path = "$path/${it.name}" else openFile(it) }
            }
            DeckKey.Left ->
                if (path != rootPath && path.contains('/')) path = path.substringBeforeLast('/') else deck.back()
            DeckKey.Right -> if (irMode) deck.navigate(DeckScreen.Infrared)
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader(title, if (ready) "BAĞLI" else "BAĞLI DEĞİL")
        MonoLine(path, Cd.Cyan, 9)
        if (!ready) {
            Notice("BAĞLI DEĞİL - Flipper Zero Bekleniyor\nOK ile Flipper yöneticisini aç" + if (irMode) "\nSAĞ ▶ ile Android IR vericisini kullan" else "", Cd.Amber)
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
                        scope.launch {
                            try {
                                c.flipper.client.triggerInfraredButton(v.path, i)
                                status = "TETİKLENDİ: ${v.buttons[i]}"
                            } catch (e: Exception) {
                                status = "HATA: ${e.message}"
                            }
                        }
                    })
                }
                listing is Listing.Loading -> MonoLine("Yükleniyor…", Cd.TextDim, 10)
                listing is Listing.Failed -> Notice((listing as Listing.Failed).message, Cd.Red)
                files.isEmpty() -> MonoLine("(boş dizin)", Cd.TextDim, 10)
                else -> MenuList(
                    files.map { MenuEntry(if (it.isDirectory) "▸ ${it.name}" else it.name, if (it.isDirectory) null else "${it.size}B") },
                    selected, Modifier.weight(1f), { selected = it },
                    { i -> selected = i; files.getOrNull(i)?.let { f -> if (f.isDirectory) path = "$path/${f.name}" else openFile(f) } },
                )
            }
        }
        status?.let { MonoLine(it, if (it.startsWith("HATA")) Cd.Red else Cd.Green, 9) }
        KeyHint("↑↓ seç · OK aç · ◀ üst dizin/geri")
    }
}

@Composable
fun FlipperRemoteScreen() = FlipperBrowserScreen("KUMANDA (FLIPPER .ir)", "/ext/infrared", true)

@Composable
fun FlipperWifiFilesScreen() = FlipperBrowserScreen("FLIPPER WiFi KAYITLARI", "/ext/apps_data", false)

@Composable
fun FlipperNfcFilesScreen() = FlipperBrowserScreen("FLIPPER NFC / RFID", "/ext/nfc", false)

@Suppress("unused")
private val keepFill = Modifier.fillMaxWidth()
