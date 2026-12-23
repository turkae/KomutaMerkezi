package com.komuta.merkezi.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.flipper.FlipperClient
import com.komuta.merkezi.flipper.FlipperStatus
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.Notice
import com.komuta.merkezi.ui.theme.Cd
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Flipper merkezindeki kategori menüsünün bir satırı. */
private class Tool(
    val label: String,
    val detail: String? = null,
    /** Flipper'da açılacak uygulama; null ise [screen] açılır. */
    val app: String? = null,
    val screen: DeckScreen? = null,
    val needsLink: Boolean = true,
)

/**
 * Kategori menüsü: her araç ya bir ekrana götürür ya da Flipper'ın kendi uygulamasını açıp canlı ekrana
 * geçer. Bağlı değilken Flipper isteyen satırlar bağlantı ekranını açar.
 */
@Composable
private fun FlipperToolMenu(title: String, tools: List<Tool>, about: String) {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val conn by c.flipper.connection.collectAsState()
    val ready = conn.status == FlipperStatus.READY
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var opening by remember { mutableStateOf<String?>(null) }

    fun run(tool: Tool) {
        if (tool.needsLink && !ready) { deck.navigate(DeckScreen.FlipperManager); return }
        val app = tool.app
        if (app == null) { tool.screen?.let(deck::navigate); return }
        if (opening != null) return
        opening = app
        error = null
        scope.launch {
            try {
                c.flipper.client.startApp(app)
                deck.navigate(DeckScreen.FlipperLive)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "HATA: ${e.message}"
                feedback.reject()
            } finally {
                opening = null
            }
        }
    }

    AionMenu(
        title,
        tools.map { t -> AionItem(t.label, t.detail) { run(t) } },
        hint = "▲▼ seç · OK aç · ◀ geri",
        notice = {
            val message = error
            when {
                message != null -> Notice(message, Cd.Red)
                opening != null -> Notice("$opening açılıyor…", Cd.Cyan)
                !ready && tools.all { it.needsLink } -> Notice("BAĞLI DEĞİL — OK ile bağlantı ekranı açılır", Cd.Amber)
                else -> Notice(about, Cd.Cyan)
            }
        },
    )
}

@Composable
fun FlipperNfcMenuScreen() = FlipperToolMenu(
    "NFC (13,56 MHz)",
    listOf(
        Tool("Kart Oku", "FLIPPER", app = FlipperClient.APP_NFC),
        Tool("Kayıtlı Kartlar · Taklit", ".nfc", screen = DeckScreen.FlipperNfcFiles),
    ),
    "Okuma ve kaydetme Flipper'ın NFC uygulamasında; canlı ekrandan yönetilir.",
)

@Composable
fun FlipperRfidMenuScreen() = FlipperToolMenu(
    "RFID (125 kHz)",
    listOf(
        Tool("Kart Oku", "FLIPPER", app = FlipperClient.APP_RFID),
        Tool("Kayıtlı Kartlar · Taklit", ".rfid", screen = DeckScreen.FlipperRfidFiles),
    ),
    "Telefon 125 kHz okuyamaz; okuma Flipper'ın anteniyle yapılır.",
)

@Composable
fun FlipperRadioMenuScreen() = FlipperToolMenu(
    "SUB-GHz",
    listOf(
        Tool("Kayıtlı Sinyaller · Gönder", ".sub", screen = DeckScreen.FlipperSubGhz),
        Tool("Oku · Ham Kayıt · Frekans Analizi", "FLIPPER", app = FlipperClient.APP_SUBGHZ),
    ),
    "Yayın, Flipper'ın bölge kısıtlarına tabidir; yalnız yetkili olduğunuz frekanslarda gönderin.",
)

@Composable
fun FlipperIrMenuScreen() = FlipperToolMenu(
    "KIZILÖTESİ",
    listOf(
        Tool("Kayıtlı Kumandalar", ".ir", screen = DeckScreen.Remote),
        Tool("Yeni Kumanda Öğren", screen = DeckScreen.IrLearn),
        Tool("Hazır Komut Kütüphanesi", screen = DeckScreen.Infrared, needsLink = false),
        Tool("Infrared Uygulaması", "FLIPPER", app = FlipperClient.APP_INFRARED),
    ),
    "Flipper'ın IR alıcı ve vericisi; hazır kütüphane telefonda IR varsa onunla da çalışır.",
)

@Composable
fun FlipperIButtonMenuScreen() = FlipperToolMenu(
    "iBUTTON",
    listOf(
        Tool("Anahtar Oku", "FLIPPER", app = FlipperClient.APP_IBUTTON),
        Tool("Kayıtlı Anahtarlar · Taklit", ".ibtn", screen = DeckScreen.FlipperIButton),
    ),
    "Dallas, Cyfral ve Metakom anahtarları.",
)

@Composable
fun FlipperUsbMenuScreen() = FlipperToolMenu(
    "USB (HID)",
    listOf(
        Tool("BadUSB Betikleri", ".txt", screen = DeckScreen.FlipperBadUsb),
        Tool("U2F Güvenlik Anahtarı", "FLIPPER", app = FlipperClient.APP_U2F),
    ),
    "Flipper USB ile hedefe takılıyken çalışır; telefon bağlantısı Bluetooth olmalıdır.",
)

@Composable
fun FlipperWifiMenuScreen() = FlipperToolMenu(
    "WiFi KARTI",
    listOf(
        Tool("Marauder (ESP32)", screen = DeckScreen.Marauder, needsLink = false),
        Tool("Geliştirme Kartı (ESP32-S2)", screen = DeckScreen.Devboard, needsLink = false),
        Tool("SD'deki WiFi Kayıtları", "apps_data", screen = DeckScreen.FlipperWifiFiles),
    ),
    "Kartlar Flipper'ın GPIO'suna takılır; ilk ikisi Flipper Bluetooth'u olmadan da açılır.",
)
