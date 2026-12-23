package com.komuta.merkezi.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.data.flipper.FlipperKeyFile
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.flipper.FlipperClient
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Tarayıcının açıldığı yer: başlık, kök klasör ve listede gösterilecek uzantı (null = hepsi). */
enum class BrowseMode(val title: String, val root: String, val extension: String?, val offline: String) {
    Files("FLIPPER DOSYALARI", "/ext", null, "SD kartın tamamı"),
    Apps("FLIPPER UYGULAMALARI", "/ext/apps", ".fap", "Kurulu .fap uygulamalarını başlatır"),
    Remotes("KAYITLI KUMANDALAR", "/ext/infrared", ".ir", "SAĞ ▶ ile Android IR vericisini kullan"),
    SubGhz("SUB-GHz KAYITLARI", "/ext/subghz", ".sub", "Kayıtlı radyo sinyallerini gönderir"),
    Nfc("NFC KARTLARI", "/ext/nfc", ".nfc", "Kayıtlı NFC kartlarını gösterir ve taklit eder"),
    Rfid("125 kHz KARTLARI", "/ext/lfrfid", ".rfid", "Kayıtlı 125 kHz kartlarını gösterir ve taklit eder"),
    IButton("iBUTTON ANAHTARLARI", "/ext/ibutton", ".ibtn", "Kayıtlı anahtarları gösterir ve taklit eder"),
    BadUsb("BADUSB BETİKLERİ", "/ext/badusb", ".txt", "Betikleri gösterir ve Flipper'da açar"),
    Wifi("FLIPPER WiFi KAYITLARI", "/ext/apps_data", null, "WiFi kartı uygulamalarının kayıtları"),
}

/** Uzantısından tanınan kayıt türü: ayrıntı gösterilir, eylem ayrı bir onayla yapılır. */
private enum class KeyKind(val extension: String, val app: String, val action: String, val active: String, val emulates: Boolean) {
    SubGhz(".sub", FlipperClient.APP_SUBGHZ, "📡 GÖNDER", "GÖNDERİLDİ", false),
    Nfc(".nfc", FlipperClient.APP_NFC, "▶ TAKLİT ET", "● TAKLİT EDİLİYOR — okuyucuya yaklaştırın", true),
    Rfid(".rfid", FlipperClient.APP_RFID, "▶ TAKLİT ET", "● TAKLİT EDİLİYOR — okuyucuya yaklaştırın", true),
    IButton(".ibtn", FlipperClient.APP_IBUTTON, "▶ TAKLİT ET", "● TAKLİT EDİLİYOR — okuyucuya dokundurun", true),
}

private sealed interface Viewer {
    val path: String

    data class TextView(override val path: String, val lines: List<String>) : Viewer
    data class IrView(override val path: String, val buttons: List<String>) : Viewer
    data class KeyView(override val path: String, val kind: KeyKind, val fields: List<Pair<String, String>>) : Viewer
    data class ScriptView(override val path: String, val lines: List<String>) : Viewer
}

private sealed interface Listing {
    data object Loading : Listing
    data class Ok(val files: List<FlipperFile>) : Listing
    data class Failed(val message: String) : Listing
}

private fun fmtSize(bytes: Long): String = when {
    bytes < 1024 -> "${bytes}B"
    bytes < 1024 * 1024 -> "${bytes / 1024}KB"
    else -> "${bytes / (1024 * 1024)}MB"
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

private val FlipperFile.isScriptCandidate get() = name.endsWith(".txt", true)

/** Flipper Zero dosya tarayıcısı (storage RPC). Gönderim ve taklit Flipper'ın kendi uygulamalarıyla yapılır. */
@Composable
fun FlipperBrowserScreen(mode: BrowseMode) {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val conn by c.flipper.connection.collectAsState()
    val ready = conn.status == FlipperStatus.READY
    var path by remember { mutableStateOf(mode.root) }
    var listing by remember { mutableStateOf<Listing>(Listing.Loading) }
    var reload by remember { mutableIntStateOf(0) }
    var selected by remember { mutableIntStateOf(0) }
    var listPosition by remember { mutableIntStateOf(0) }
    var viewer by remember { mutableStateOf<Viewer?>(null) }
    var scroll by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var emulating by remember { mutableStateOf(false) }
    var deleteArmed by remember { mutableStateOf<String?>(null) }
    // Flipper'da RPC ile açık bıraktığımız uygulama; ekrandan çıkarken kapatılır
    var remoteAppOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    DisposableEffect(Unit) { onDispose { if (remoteAppOpen) c.flipper.client.exitAppAsync() } }

    LaunchedEffect(path, ready, reload) {
        if (!ready) {
            viewer = null
            remoteAppOpen = false
            emulating = false
            return@LaunchedEffect
        }
        listing = Listing.Loading
        listing = try {
            Listing.Ok(c.flipper.client.list(path))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Listing.Failed(e.message ?: "Dizin okunamadı")
        }
    }

    /** Tek seferde tek Flipper işlemi: hata alt satıra yazılır. */
    fun flipper(label: String, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        status = "$label…"
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = "HATA: ${e.message}"
                feedback.reject()
            } finally {
                busy = false
            }
        }
    }

    fun stopApp() {
        if (remoteAppOpen) {
            remoteAppOpen = false
            c.flipper.client.exitAppAsync()
        }
        emulating = false
    }

    fun closeViewer() {
        stopApp()
        viewer = null
        deleteArmed = null
        selected = listPosition
        status = null
    }

    fun openFolder(name: String) {
        path = "$path/$name"
        selected = 0
        deleteArmed = null
    }

    fun openFile(f: FlipperFile) {
        val full = "$path/${f.name}"
        listPosition = selected
        deleteArmed = null
        if (f.name.endsWith(".fap", true)) {
            flipper("Flipper'da açılıyor: ${f.name}") {
                c.flipper.client.startApp(full)
                deck.navigate(DeckScreen.FlipperLive)
            }
            return
        }
        if (mode == BrowseMode.Apps) { status = "Yalnızca .fap uygulamaları açılır"; return }
        val kind = KeyKind.entries.firstOrNull { f.name.endsWith(it.extension, true) }
        flipper("Okunuyor: ${f.name}") {
            scroll = 0
            selected = 0
            if (kind != null) {
                // Çok büyük ham kayıtlar okunamayabilir: ayrıntı olmadan yine gönderilebilir
                val fields = runCatching { FlipperKeyFile.describe(String(c.flipper.client.readFile(full), Charsets.UTF_8)) }
                viewer = Viewer.KeyView(full, kind, fields.getOrDefault(emptyList()))
                status = fields.exceptionOrNull()?.let { "Ayrıntı okunamadı: ${it.message}" }
                return@flipper
            }
            val data = c.flipper.client.readFile(full)
            if (f.name.endsWith(".ir", true)) {
                val names = String(data, Charsets.UTF_8).lines()
                    .filter { it.startsWith("name:") }.map { it.removePrefix("name:").trim() }.distinct()
                status = "Flipper'da kumanda açılıyor…"
                c.flipper.client.openInfraredRemote(full)
                remoteAppOpen = true
                viewer = Viewer.IrView(full, names)
                status = "Kumanda hazır: düğmeye OK"
                return@flipper
            }
            val lines = if (looksBinary(data)) hexLines(data) else String(data, Charsets.UTF_8).lines()
            viewer = if (f.isScriptCandidate && full.startsWith("${BrowseMode.BadUsb.root}/")) Viewer.ScriptView(full, lines) else Viewer.TextView(full, lines)
            status = null
        }
    }

    /** Kayıt görünümünün birincil eylemi: Sub-GHz bir kez gönderir, kart/anahtar taklidi başlatır ya da durdurur. */
    fun primary(v: Viewer.KeyView) {
        if (emulating) {
            stopApp()
            status = "Taklit durduruldu"
            return
        }
        flipper(if (v.kind.emulates) "Taklit başlatılıyor" else "Gönderiliyor") {
            val client = c.flipper.client
            when (v.kind) {
                KeyKind.SubGhz -> {
                    if (!remoteAppOpen) client.openSubGhzRemote(v.path)
                    remoteAppOpen = true
                    client.sendSubGhz()
                }
                KeyKind.Nfc -> client.openNfcEmulate(v.path)
                KeyKind.Rfid -> client.openRfidEmulate(v.path)
                KeyKind.IButton -> client.openIButtonEmulate(v.path)
            }
            remoteAppOpen = true
            emulating = v.kind.emulates
            status = v.kind.active
            feedback.confirm()
        }
    }

    fun runScript(v: Viewer.ScriptView) {
        flipper("BadUSB açılıyor") {
            c.flipper.client.startApp(FlipperClient.APP_BADUSB, v.path)
            deck.navigate(DeckScreen.FlipperLive)
        }
    }

    fun pressButton(v: Viewer.IrView, idx: Int) {
        val name = v.buttons.getOrNull(idx) ?: return
        flipper("Gönderiliyor: $name") {
            c.flipper.client.pressInfraredButton(name)
            status = "TETİKLENDİ: $name"
            feedback.confirm()
        }
    }

    /** İlk çağrı onay ister, aynı dosya için ikinci çağrı siler. Yalnız dosya gezgininde. */
    fun delete(target: String) {
        if (mode != BrowseMode.Files) return
        if (deleteArmed != target) {
            deleteArmed = target
            status = "SİLİNECEK: ${target.substringAfterLast('/')} — onaylamak için tekrar"
            return
        }
        stopApp()
        flipper("Siliniyor") {
            c.flipper.client.delete(target)
            deleteArmed = null
            viewer = null
            selected = 0
            status = "Silindi: ${target.substringAfterLast('/')}"
            feedback.confirm()
            reload++
        }
    }

    val files = (listing as? Listing.Ok)?.files.orEmpty().filter {
        it.isDirectory || mode.extension == null || it.name.endsWith(mode.extension, true)
    }

    OnDeckKey { key ->
        val v = viewer
        if (v != null) {
            when (key) {
                DeckKey.Left, DeckKey.Esc -> closeViewer()
                DeckKey.Up, DeckKey.Down -> {
                    val step = if (key == DeckKey.Down) 1 else -1
                    when (v) {
                        is Viewer.TextView -> scroll = (scroll + step).coerceIn(0, (v.lines.size - 1).coerceAtLeast(0))
                        is Viewer.ScriptView -> scroll = (scroll + step).coerceIn(0, (v.lines.size - 1).coerceAtLeast(0))
                        is Viewer.IrView -> selected = moveSelection(key, selected, v.buttons.size)
                        is Viewer.KeyView -> {}
                    }
                }
                DeckKey.Ok, DeckKey.Enter -> when (v) {
                    is Viewer.IrView -> pressButton(v, selected)
                    is Viewer.KeyView -> primary(v)
                    is Viewer.ScriptView -> runScript(v)
                    is Viewer.TextView -> {}
                }
                is DeckKey.Special -> if (key.name == "DEL") delete(v.path)
                else -> {}
            }
            return@OnDeckKey
        }
        when (key) {
            DeckKey.Up, DeckKey.Down -> { selected = moveSelection(key, selected, files.size); deleteArmed = null }
            DeckKey.Ok, DeckKey.Enter -> {
                if (!ready) deck.navigate(DeckScreen.FlipperManager)
                else if (listing is Listing.Failed) reload++
                else files.getOrNull(selected)?.let { if (it.isDirectory) openFolder(it.name) else openFile(it) }
            }
            DeckKey.Left, DeckKey.Esc ->
                if (path != mode.root && path.contains('/')) { path = path.substringBeforeLast('/'); selected = 0 } else deck.back()
            DeckKey.Right -> if (mode == BrowseMode.Remotes) deck.navigate(DeckScreen.InfraredCommands)
            is DeckKey.Special -> if (key.name == "DEL") files.getOrNull(selected)?.takeIf { !it.isDirectory }?.let { delete("$path/${it.name}") }
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        ScreenHeader(mode.title, if (ready) "BAĞLI" else "BAĞLI DEĞİL")
        val v = viewer
        MonoLine(v?.path?.substringAfterLast('/') ?: path, if (v != null) Cd.Amber else Cd.Cyan, 9)
        if (!ready) {
            Notice("BAĞLI DEĞİL — OK ile bağlantı ekranını aç\n${mode.offline}", Cd.Amber)
        } else {
            when {
                v is Viewer.TextView -> Column(Modifier.weight(1f)) {
                    for (line in v.lines.drop(scroll).take(if (mode == BrowseMode.Files) 9 else 13)) MonoLine(line, Cd.Text, 9)
                }
                v is Viewer.ScriptView -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (line in v.lines.drop(scroll).take(7)) MonoLine(line, Cd.Text, 9)
                }
                v is Viewer.IrView -> {
                    if (v.buttons.isEmpty()) MonoLine("Bu dosyada düğme bulunamadı", Cd.TextDim, 10)
                    MenuList(v.buttons.map { MenuEntry(it) }, selected, Modifier.weight(1f), { selected = it }, { i ->
                        selected = i
                        pressButton(v, i)
                    })
                }
                v is Viewer.KeyView -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (v.fields.isEmpty()) MonoLine("(ayrıntı yok)", Cd.TextDim, 9)
                    for ((k, value) in v.fields.take(5)) MonoLine("$k: $value", Cd.Text, 9)
                }
                listing is Listing.Loading -> MonoLine("Yükleniyor…", Cd.TextDim, 10)
                listing is Listing.Failed -> Notice("${(listing as Listing.Failed).message}\nOK ile yeniden dene · ◀ geri", Cd.Red)
                files.isEmpty() -> MonoLine("(boş: ${mode.extension ?: "dosya"} yok)", Cd.TextDim, 10)
                else -> MenuList(
                    files.map { MenuEntry(if (it.isDirectory) "▸ ${it.name}" else it.name, if (it.isDirectory) null else fmtSize(it.size)) },
                    selected, Modifier.weight(1f), { selected = it },
                    { i -> selected = i; files.getOrNull(i)?.let { f -> if (f.isDirectory) openFolder(f.name) else openFile(f) } },
                )
            }
            when (v) {
                is Viewer.KeyView -> ActionButton(
                    if (emulating) "■ DURDUR" else v.kind.action,
                    if (emulating) Cd.Red else Cd.Cyan,
                ) { primary(v) }
                is Viewer.ScriptView -> ActionButton("▶ FLIPPER'DA AÇ (çalıştırmak için OK)", Cd.Cyan) { runScript(v) }
                else -> {}
            }
            if (v != null && mode == BrowseMode.Files) {
                ActionButton(if (deleteArmed == v.path) "ONAYLA: DOSYAYI SİL" else "DOSYAYI SİL", Cd.Red, small = true) { delete(v.path) }
            }
        }
        status?.let { MonoLine(it, if (it.startsWith("HATA") || it.startsWith("SİLİNECEK")) Cd.Red else Cd.Green, 9) }
        KeyHint(
            when (v) {
                is Viewer.IrView -> "▲▼ düğme · OK gönder · ◀ kumandayı kapat"
                is Viewer.KeyView -> "OK/dokun: ${if (emulating) "durdur" else "uygula"} · ◀ kapat"
                is Viewer.ScriptView -> "▲▼ kaydır · OK Flipper'da aç · ◀ kapat"
                is Viewer.TextView -> "▲▼ kaydır · ◀ kapat"
                null -> if (mode == BrowseMode.Files) "▲▼ seç · OK aç · DEL sil · ◀ üst/geri" else "▲▼ seç · OK aç · ◀ üst dizin/geri"
            },
        )
    }
}

@Composable
private fun ActionButton(label: String, color: Color, small: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(if (small) 24.dp else 40.dp)
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
            .border(1.2.dp, color, RoundedCornerShape(6.dp))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = hudText(if (small) 10 else 13, color, FontWeight.Bold, mono = true), maxLines = 1)
    }
}

/** Kumanda dosyasında SAĞ ▶ telefonun kendi IR vericisine geçer. */
@Composable
fun FlipperRemoteScreen() = FlipperBrowserScreen(BrowseMode.Remotes)

@Composable
fun FlipperSubGhzScreen() = FlipperBrowserScreen(BrowseMode.SubGhz)

@Composable
fun FlipperIButtonScreen() = FlipperBrowserScreen(BrowseMode.IButton)

@Composable
fun FlipperNfcFilesScreen() = FlipperBrowserScreen(BrowseMode.Nfc)

@Composable
fun FlipperRfidFilesScreen() = FlipperBrowserScreen(BrowseMode.Rfid)

@Composable
fun FlipperBadUsbScreen() = FlipperBrowserScreen(BrowseMode.BadUsb)

@Composable
fun FlipperWifiFilesScreen() = FlipperBrowserScreen(BrowseMode.Wifi)

@Composable
fun FlipperFilesScreen() = FlipperBrowserScreen(BrowseMode.Files)

/** Flipper'a kurulu .fap uygulamalarını gezip uzaktan başlatır; ardından canlı ekran açılır. */
@Composable
fun FlipperAppsScreen() = FlipperBrowserScreen(BrowseMode.Apps)
