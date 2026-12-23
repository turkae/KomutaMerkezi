package com.komuta.merkezi.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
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
import kotlin.math.sin

/*
 * AION Z Pro menü ağacı (docs/AION_ENVANTER.md). Menü adları ve sıraları videodaki gibidir.
 * Her satırın durumu açıkça etiketlenir:
 *   (etiket yok)  gerçek, çalışan özellik
 *   DEMO          gönderim yapmayan, örnek veriyle çalışan animasyon
 *   YOK           henüz uygulanmadı ya da bilinçli olarak uygulanmayacak (ekranında nedeni yazar)
 */

/** Menü satırı: [tag] satırın sağında kısa durum etiketi olarak görünür. */
private class AionItem(
    val label: String,
    val tag: String? = null,
    val enabled: Boolean = true,
    val onOpen: () -> Unit,
)

/** Sayaçlı (n/N) ortak menü ekranı; tüm AION alt menüleri bunu kullanır. */
@Composable
private fun AionMenu(
    title: String,
    items: List<AionItem>,
    hint: String = "▲▼ seç · OK aç · ◀ geri",
    notice: (@Composable () -> Unit)? = null,
) {
    var selected by remember { mutableIntStateOf(0) }
    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, items.size)
            DeckKey.Ok, DeckKey.Enter -> items.getOrNull(selected)?.onOpen?.invoke()
            else -> {}
        }
    }
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader(title, "${selected + 1}/${items.size}")
        notice?.invoke()
        MenuList(
            items.map { MenuEntry(it.label, it.tag, it.enabled) },
            selected,
            Modifier.weight(1f),
            { selected = it },
            { i -> items[i].onOpen() },
        )
        KeyHint(hint)
    }
}

// ───────────────────────────── "Henüz uygulanmadı / bilgi" ekranı ─────────────────────────────

enum class PlannedKind(val badge: String, val color: Color) {
    /** Videoda satır var, uygulamada karşılığı henüz yazılmadı. */
    NotImplemented("HENÜZ UYGULANMADI", Cd.Amber),

    /** Bilinçli olarak uygulanmayan (kapsam dışı) işlev. */
    OutOfScope("BU UYGULAMADA YOK", Cd.Red),

    /** Gerçek bir durum bilgisi (işlev değil). */
    Info("BİLGİ", Cd.Cyan),
}

data class PlannedTopic(val title: String, val kind: PlannedKind, val lines: List<String>) {
    companion object {
        val Default = PlannedTopic("MENÜ ÖĞESİ", PlannedKind.NotImplemented, listOf("Bu öğe henüz uygulanmadı."))
    }
}

private const val UNVERIFIED = "Videoda bu satırın içi gösterilmediği için işlevi doğrulanmadı; tahmin yürütülmedi."

@Composable
fun PlannedScreen() {
    val deck = LocalDeck.current
    val t = deck.plannedTopic
    OnDeckKey { key -> if (key == DeckKey.Ok || key == DeckKey.Enter) deck.back() }
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ScreenHeader(t.title)
        Row(
            Modifier.fillMaxWidth().background(t.kind.color.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
                .border(1.dp, t.kind.color, RoundedCornerShape(4.dp)).padding(8.dp),
        ) {
            Text(t.kind.badge, style = hudText(13, t.kind.color, FontWeight.Bold, glow = 0.6f))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            t.lines.forEach { Text(it, style = hudText(11, Cd.Text)) }
        }
        KeyHint("OK / ◀ geri")
    }
}

// ───────────────────────────────────────────── SAAT ─────────────────────────────────────────────

@Composable
fun ClockMenuScreen() {
    val deck = LocalDeck.current
    AionMenu(
        "SAAT",
        listOf(
            AionItem("Saat Ekranı") { deck.navigate(DeckScreen.ClockFace) },
            AionItem("Saati Ayarla", "YOK") {
                deck.openPlanned(
                    PlannedTopic(
                        "SAATİ AYARLA", PlannedKind.NotImplemented,
                        listOf("Saat, Android sistem saatinden okunur; bu uygulama içinde saat ayarlama ekranı henüz yazılmadı.", UNVERIFIED),
                    ),
                )
            },
            AionItem("Bildirim Filtreleri", "YOK") {
                deck.openPlanned(
                    PlannedTopic(
                        "BİLDİRİM FİLTRELERİ", PlannedKind.NotImplemented,
                        listOf(
                            "Bildirim filtreleme henüz uygulanmadı. Telefon bildirimlerini okumak ayrı bir Android izni gerektirir ve bu uygulama o izni istemiyor.",
                            UNVERIFIED,
                        ),
                    ),
                )
            },
            AionItem("Ana Menü") { deck.home() },
        ),
    )
}

// ─────────────────────────────────────────── BLUETOOTH ───────────────────────────────────────────

@Composable
fun BluetoothMenuScreen() {
    val deck = LocalDeck.current
    AionMenu(
        "BLUETOOTH",
        listOf(
            AionItem("BT Tara") { deck.navigate(DeckScreen.BluetoothScan) },
            AionItem("Kayıtlı Cihazlar") { deck.navigate(DeckScreen.BluetoothBonded) },
            AionItem("Ana Menü") { deck.home() },
        ),
        notice = { Notice("BT Tara ve Kayıtlı Cihazlar gerçek Android Bluetooth verisini gösterir (örnek cihaz yok).", Cd.Cyan) },
    )
}

// ─────────────────────────────────────────── KIZILÖTESİ ───────────────────────────────────────────

@Composable
fun InfraredMenuScreen() {
    val deck = LocalDeck.current
    val c = LocalContainer.current
    val favorites by c.settings.irFavorites.collectAsState()
    AionMenu(
        "KIZILÖTESİ",
        listOf(
            AionItem("Öğren", "YOK") {
                deck.openPlanned(
                    PlannedTopic(
                        "ÖĞREN", PlannedKind.NotImplemented,
                        listOf(
                            "Uygulama içinde kızılötesi kod öğrenme henüz uygulanmadı.",
                            "Videodaki ekran örnek ('DEMO') veriyle çalışıyordu; burada örnek veri gösterilmez.",
                            UNVERIFIED,
                        ),
                    ),
                )
            },
            AionItem("Kayıtlı", "YOK") {
                deck.openPlanned(
                    PlannedTopic(
                        "KAYITLI", PlannedKind.NotImplemented,
                        listOf(
                            "Uygulama içinde kaydedilmiş IR komutları henüz uygulanmadı.",
                            "Flipper'daki .ir dosyaları ayrı bir ekranda, Kumanda (Flipper) altında açılır.",
                            UNVERIFIED,
                        ),
                    ),
                )
            },
            AionItem("Hazır Komutlar") { deck.navigate(DeckScreen.InfraredCommands) },
            AionItem("Klima Kontrol", "YOK") {
                deck.openPlanned(
                    PlannedTopic(
                        "KLİMA KONTROL", PlannedKind.NotImplemented,
                        listOf(
                            "Klima kontrol henüz uygulanmadı: markaya özgü klima protokolleri (Güç, Mod, Sıcaklık, Fan hızı…) bu uygulamada yok.",
                            "Videodaki klima ekranı 'DEMO' idi; burada sahte klima paneli gösterilmez.",
                        ),
                    ),
                )
            },
            AionItem("Toplu TV Kapat") { deck.navigate(DeckScreen.InfraredSweep) },
            AionItem("Favoriler", "${favorites.size}") { deck.navigate(DeckScreen.InfraredFavorites) },
        ),
        hint = "▲▼ seç · OK aç · ◀ geri · YOK = henüz uygulanmadı",
    )
}

// ───────────────────────────────────────────── RFID ─────────────────────────────────────────────

private fun rfidPlanned(title: String, extra: String) = PlannedTopic(
    title, PlannedKind.NotImplemented,
    listOf(
        "$title: işlevi henüz uygulanmadı.",
        extra,
        "Kart yazma, kart yayınlama (emülasyon) ve klonlama bu uygulamaya eklenmeyecek.",
        UNVERIFIED,
    ),
)

@Composable
fun RfidMenuScreen() {
    val deck = LocalDeck.current
    AionMenu(
        "RFID",
        listOf(
            AionItem("Oku") { deck.navigate(DeckScreen.RfidRead) },
            AionItem("Yayınla", "YOK") { deck.openPlanned(rfidPlanned("YAYINLA", "Kartı taklit ederek yayınlama (emülasyon) uygulanmadı.")) },
            AionItem("Yaz", "YOK") { deck.openPlanned(rfidPlanned("YAZ", "Karta yazma uygulanmadı.")) },
            AionItem("Kayıtlı", "YOK") { deck.openPlanned(rfidPlanned("KAYITLI", "Kayıtlı kart listesi uygulanmadı; Flipper NFC/RFID dosyaları Oku ekranından SAĞ ▶ ile açılır.")) },
            AionItem("125 kHz") { deck.navigate(DeckScreen.Rfid125) },
            AionItem("Ayarlar", "YOK") { deck.openPlanned(rfidPlanned("AYARLAR", "RFID ayar ekranı uygulanmadı.")) },
        ),
        hint = "▲▼ seç · OK aç · YOK = henüz uygulanmadı / uygulanmayacak",
        notice = { Notice("Oku: gerçek Android NFC okuma (13,56 MHz). Telefon 125 kHz okuyamaz.", Cd.Cyan) },
    )
}

@Composable
fun Rfid125MenuScreen() {
    val deck = LocalDeck.current
    AionMenu(
        "125 kHz",
        listOf(
            AionItem("Oku", "YOK") {
                deck.openPlanned(
                    PlannedTopic(
                        "125 kHz · OKU", PlannedKind.NotImplemented,
                        listOf(
                            "Telefon 125 kHz kartları okuyamaz; bu menüde okuma henüz uygulanmadı.",
                            "Flipper Zero bağlıysa Flipper Araç Merkezi'ndeki 'RFID Oku' (125 kHz) Flipper'ın kendi uygulamasını başlatır.",
                            "Bu bağlantı gerçek donanımda denenmedi.",
                        ),
                    ),
                )
            },
            AionItem("Kayıtlı", "YOK") {
                deck.openPlanned(rfidPlanned("125 kHz · KAYITLI", "125 kHz kayıtlı kart listesi uygulanmadı."))
            },
            AionItem("Geri") { deck.back() },
        ),
        hint = "▲▼ seç · OK aç · ◀ geri",
    )
}

// ─────────────────────────────────────── WiFi saldırı alt menüleri ───────────────────────────────────────

/** DEMO ekranının türü: ikisi de örnek veriyle çalışan, hiçbir kablosuz çerçeve göndermeyen animasyon. */
sealed interface DemoKind {
    data class Deauth(val modeName: String) : DemoKind
    data object Twin : DemoKind
}

@Composable
private fun DemoNotice() {
    Notice("DEMO · SİMÜLASYON — gerçek gönderim yok. Hiçbir ağa veya cihaza dokunulmaz.", Cd.Cyan)
}

@Composable
fun WifiDeauthMenuScreen() {
    val deck = LocalDeck.current
    val modes = listOf("Standart Bağlantı Kesme", "Bağlantı Engelleme", "Kanal Manipülasyonu", "İleri Bağlantı Engelleme")
    AionMenu(
        "BAĞ. KESME",
        modes.map { m -> AionItem(m, "DEMO") { deck.openDemo(DemoKind.Deauth(m)) } } + AionItem("Geri") { deck.back() },
        hint = "▲▼ seç · OK demo aç · gerçek bağlantı kesme yok",
        notice = { DemoNotice() },
    )
}

@Composable
fun WifiTwinMenuScreen() {
    val deck = LocalDeck.current
    AionMenu(
        "SAHTE İKİZ",
        listOf(
            AionItem("Başlat", "WiFi (Basit) · DEMO") { deck.openDemo(DemoKind.Twin) },
            AionItem("Ayarlar", "YOK") {
                deck.openPlanned(
                    PlannedTopic(
                        "SAHTE İKİZ · AYARLAR", PlannedKind.NotImplemented,
                        listOf("Ayar ekranı henüz uygulanmadı; sahte erişim noktası olmadığı için ayarlanacak bir şey de yok.", UNVERIFIED),
                    ),
                )
            },
            AionItem("Durum", "Özet") {
                deck.openPlanned(
                    PlannedTopic(
                        "SAHTE İKİZ · DURUM (ÖZET)", PlannedKind.Info,
                        listOf(
                            "Sahte erişim noktası: ÇALIŞMIYOR.",
                            "Bu uygulama sahte erişim noktası oluşturmaz; telefon WiFi vericisi bu amaçla kullanılmaz.",
                            "Başlat ekranındaki görüntü yalnızca örnek veridir (DEMO).",
                        ),
                    ),
                )
            },
            AionItem("Kimlikleri Temizle") {
                deck.openPlanned(
                    PlannedTopic(
                        "KİMLİKLERİ TEMİZLE", PlannedKind.Info,
                        listOf(
                            "Temizlenecek kayıt yok: bu uygulama başkalarına ait kimlik bilgisi veya parola yakalamaz, saklamaz.",
                            "Hiçbir veri silinmedi.",
                        ),
                    ),
                )
            },
            AionItem("Geri") { deck.back() },
        ),
        hint = "▲▼ seç · OK aç · gerçek sahte AP yok",
        notice = { DemoNotice() },
    )
}

/** Örnek veriyle çalışan, gönderim yapmayan animasyon. Gerçek işlevden belirgin biçimde ayrılır (turkuaz çerçeve + DEMO etiketi). */
@Composable
fun AttackDemoScreen() {
    val deck = LocalDeck.current
    val kind = deck.demoKind
    var run by remember { mutableIntStateOf(0) }
    var finished by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    var selected by remember { mutableIntStateOf(0) }

    LaunchedEffect(run) {
        finished = false
        progress.snapTo(0f)
        progress.animateTo(1f, tween(3400, easing = LinearEasing))
        finished = true
    }
    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, 2)
            DeckKey.Ok, DeckKey.Enter -> if (selected == 0) run++ else deck.back()
            else -> {}
        }
    }

    val title: String
    val rowLabel: String
    val countText: String
    val footLabel: String
    val footValue: String
    when (kind) {
        is DemoKind.Deauth -> {
            title = "Bağlantı durumu"; rowLabel = "Bağlı cihazlar"; countText = "4 cihaz"
            footLabel = if (finished) "Bağlantı geri geldi" else "Örnek bağlantı kesintisi"; footValue = "1,6 sn"
        }
        DemoKind.Twin -> {
            title = "ZİYARETÇİLER"; rowLabel = "Mola / Ziyaretçi"; countText = "4 kişi"
            footLabel = "Güncel görünüm"; footValue = "1,6 sn"
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        ScreenHeader("$title — DEMO", if (kind is DemoKind.Deauth) kind.modeName else null, Cd.Cyan)
        DemoNotice()
        Column(
            Modifier.fillMaxWidth().border(1.2.dp, Cd.Cyan, RoundedCornerShape(4.dp)).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(rowLabel, style = hudText(11, Cd.Text))
                Text(countText, style = hudText(12, Cd.Cyan, FontWeight.Bold))
            }
            DemoBars(progress.value, dip = kind is DemoKind.Deauth, Modifier.fillMaxWidth().height(60.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(footLabel, style = hudText(10, Cd.Cyan))
                Text(footValue, style = hudText(10, Cd.TextDim, mono = true))
            }
        }
        MonoLine("ÖRNEK VERİ — gerçek ağ ölçümü değil", Cd.TextDim, 9)
        MenuList(
            listOf(MenuEntry("Tekrar oynat", if (finished) "Bitti" else "Oynatılıyor"), MenuEntry("Geri")),
            selected,
            Modifier.weight(1f),
            { selected = it },
            { i -> if (i == 0) run++ else deck.back() },
        )
        KeyHint("▲▼ seç · OK · ◀ geri")
    }
}

/** Örnek çubuk grafik. [dip] açıkken ortada kısa bir düşüş ve toparlanma çizilir. Tamamen sentetik. */
@Composable
private fun DemoBars(progress: Float, dip: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val n = 14
        val gap = size.width / n
        val bw = gap * 0.62f
        val shown = (n * progress).toInt().coerceIn(1, n)
        for (i in 0 until shown) {
            val x = i.toFloat() / n
            val base = 0.55f + 0.25f * sin(i * 0.9f)
            val dropped = if (dip) (1f - 0.85f * bump(x, 0.45f, 0.14f)) else 1f
            val h = (base * dropped).coerceIn(0.06f, 1f) * size.height
            val last = i == shown - 1
            drawRoundRect(
                color = if (last) Cd.Cyan else Cd.Cyan.copy(alpha = 0.55f),
                topLeft = Offset(i * gap + (gap - bw) / 2, size.height - h),
                size = Size(bw, h),
                cornerRadius = CornerRadius(2f, 2f),
            )
        }
    }
}

private fun bump(x: Float, center: Float, width: Float): Float = (1f - abs(x - center) / width).coerceIn(0f, 1f)
