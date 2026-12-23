package com.komuta.merkezi

import android.content.ComponentName
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.audio.Feedback
import com.komuta.merkezi.data.hardware.PermissionGroup
import com.komuta.merkezi.data.marauder.MarauderSession
import com.komuta.merkezi.data.marauder.MarauderTiming
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.domain.Phase
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.screens.CenterRouter
import com.komuta.merkezi.ui.screens.DeckViewModel
import com.komuta.merkezi.ui.theme.KomutaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Her ekranı gerçek bileşenleriyle açar; tuşlara ve dokunulabilir her öğeye basar. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h480dp-xhdpi")
class ScreenTest {
    // Test etkinliğini yalnız testte kaydeder; APK'ye ek etkinlik girmez
    @get:Rule(order = 0)
    val activity = object : TestWatcher() {
        override fun starting(description: Description) {
            val app = RuntimeEnvironment.getApplication()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, ComponentActivity::class.java.name))
        }
    }

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private lateinit var vm: DeckViewModel

    private fun settle(ms: Long = 400) {
        rule.mainClock.advanceTimeBy(ms)
        shadowOf(Looper.getMainLooper()).idle()
        rule.mainClock.advanceTimeByFrame()
    }

    @Before
    fun setUp() {
        rule.mainClock.autoAdvance = false
        val container = (RuntimeEnvironment.getApplication() as KomutaApp).container
        // Testler gerçek ağa çıkmasın: kart adresi geri döngüde kapalı bir porta bakar
        container.devboard.host = "127.0.0.1"
        container.devboard.httpPort = 1
        container.devboard.uartPort = 1
        vm = DeckViewModel(container)
        rule.setContent {
            KomutaTheme {
                val view = LocalView.current
                val feedback = Feedback(view.context, view, container.sound, container.settings)
                CompositionLocalProvider(LocalFeedback provides feedback, LocalContainer provides container, LocalDeck provides vm) {
                    val stack by vm.stack.collectAsState()
                    Box(Modifier.size(320.dp, 240.dp)) { key(stack.last()) { CenterRouter(stack.last()) } }
                }
            }
        }
        vm.finishBoot()
        if (vm.phase.value == Phase.Permissions) vm.permissionsDone(true)
        settle()
    }

    private fun press(k: DeckKey) {
        vm.press(k)
        settle(120)
    }

    private fun open(s: DeckScreen) {
        vm.home()
        if (vm.phase.value != Phase.Running) vm.finishBoot()
        if (vm.phase.value == Phase.Permissions) vm.permissionsDone(true)
        if (s != DeckScreen.Home) vm.navigate(s)
        settle()
    }

    private fun type(text: String) = text.forEach { press(DeckKey.Text(it.toString())) }

    @Test
    fun herEkranAcilirVeTuslaraBasilir() {
        val keys = listOf(
            DeckKey.Down, DeckKey.Down, DeckKey.Up, DeckKey.Right, DeckKey.Left, DeckKey.Ok, DeckKey.Enter,
            DeckKey.Text("a"), DeckKey.Text("1"), DeckKey.Text(" "), DeckKey.Backspace,
            DeckKey.Special("PGDN"), DeckKey.Special("DEL"), DeckKey.Chord("c"), DeckKey.Esc,
        )
        for (s in DeckScreen.entries) {
            open(s)
            for (k in keys) {
                press(k)
                if (vm.phase.value != Phase.Running) open(s)
            }
        }
    }

    @Test
    fun herDokunulabilirOgeCalisir() {
        var total = 0
        for (s in DeckScreen.entries) {
            open(s)
            var i = 0
            while (i < 40) {
                open(s)
                val nodes = rule.onAllNodes(hasClickAction())
                if (i >= nodes.fetchSemanticsNodes().size) break
                runCatching { nodes[i].performClick() }.onFailure { e ->
                    if (e !is AssertionError) throw AssertionError("$s öğe $i: $e", e)
                }
                settle()
                i++
                total++
            }
        }
        assertTrue("az öğe: $total", total > 60)
    }

    @Test
    fun hicbirEkrandaSikisilmaz() {
        for (s in DeckScreen.entries) {
            for (exit in listOf(DeckKey.Back, DeckKey.Esc)) {
                open(s)
                var n = 0
                while (vm.current != DeckScreen.Home && n < 4) { press(exit); n++ }
                assertEquals("$s ekranından $exit ile çıkılamıyor", DeckScreen.Home, vm.current)
            }
        }
    }

    @Test
    fun solTusKullanmayanEkranlarGeriDoner() {
        val own = setOf(
            DeckScreen.Home, DeckScreen.Games, DeckScreen.Settings, DeckScreen.Infrared, DeckScreen.Apps,
            DeckScreen.InfraredCommands, DeckScreen.InfraredFavorites, DeckScreen.InfraredSweep, // ◀ özel NEC alanında alan değiştirir
            DeckScreen.IrAc, // ◀ değer azaltır
            DeckScreen.BluetoothScan, DeckScreen.BluetoothBonded, // ◀ kayıtlı/tarama görünümü
            DeckScreen.Errors, DeckScreen.Notepad, DeckScreen.FlipperLive, DeckScreen.Bluetooth, DeckScreen.FlipperControl,
            DeckScreen.Terminal, // yazı girişi odaktayken ◀ klavyeye aittir
            DeckScreen.FlipperGpio, // ◀ pin modunu değiştirir (GİRİŞ/ÇIKIŞ), geri gitmez
            DeckScreen.Marauder, // ◀▶ sekme değiştirir; ilk sekmede ◀ geri döner
            DeckScreen.GameSnake, DeckScreen.GameCrossy, DeckScreen.GameSpace, // ◀ oyunda yön/hareket
        )
        for (s in DeckScreen.entries - own) {
            open(s)
            press(DeckKey.Left)
            assertEquals("$s ekranında ◀ tepkisiz", DeckScreen.Home, vm.current)
        }
    }

    @Test
    fun wifiSaldiriAraclariListelenirVeSavunmayaYonlendirir() {
        open(DeckScreen.WifiMenu)
        rule.onAllNodesWithText("Saldırı Araçları")[0].performClick()
        settle()
        assertEquals(DeckScreen.WifiAttacks, vm.current)
        // Orijinal AION menüsündeki her saldırı öğesi, kaydırarak, hiçbiri gizlenmeden görünür
        val names = listOf("Bağlantı Kesme", "Toplu Ağ Yayını", "Talep Spam", "Aranan Ağları Yayınla", "Sahte İkiz", "MITM Sınama")
        for ((i, name) in names.withIndex()) {
            if (i > 0) press(DeckKey.Down)
            assertTrue("$i: $name", rule.onAllNodesWithText(name, substring = true).fetchSemanticsNodes().isNotEmpty())
        }
        assertTrue(rule.onAllNodesWithText("UYGULANMADI — bilinçli karar").fetchSemanticsNodes().isNotEmpty())
        // Son öğenin (MITM) savunma karşılığı yoktur; bir önceki (Sahte İkiz) gerçek algılama ekranına yönlendirir
        press(DeckKey.Up)
        settle(300) // listState.animateScrollToItem bitsin
        rule.onAllNodesWithText("Marauder", substring = true).let { nodes ->
            nodes[nodes.fetchSemanticsNodes().size - 1].performClick()
        }
        settle()
        assertEquals(DeckScreen.Marauder, vm.current)
    }

    @Test
    fun marauderCanliVeriyiGosterir() {
        val container = (RuntimeEnvironment.getApplication() as KomutaApp).container
        val fake = FakeMarauder()
        container.marauder = MarauderSession(container.appScope, fake, MarauderTiming(idleGapMs = 10))
        open(DeckScreen.Marauder)

        fun waitText(text: String) {
            val until = System.currentTimeMillis() + 5_000
            while (rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isEmpty()) {
                if (System.currentTimeMillis() > until) throw AssertionError("ekranda yok: $text\n" + rule.onRoot().printToString())
                Thread.sleep(20)
                settle(50)
            }
        }
        fun tap(text: String) {
            waitText(text)
            rule.onAllNodesWithText(text, substring = true)[0].performClick()
            settle()
        }

        fake.denyOpen = true
        tap("USB'den karta bağlan")
        waitText("USB izni verilmedi")
        fake.denyOpen = false
        tap("İzin iste ve yeniden dene")
        waitText("Marauder v1.22.0")
        tap("ARAÇLAR")
        press(DeckKey.Down) // ilk araç satırı
        tap("Ağ yayınlarını dinle")
        tap("SONUÇ")
        waitText("Ev Agim")
        tap("KAYIT")
        waitText("sniffbeacon")
    }

    @Test
    fun devboardDokunarakBaglanirVeSekmelerCalisir() = FakeDevboard().use { fake ->
        val client = (RuntimeEnvironment.getApplication() as KomutaApp).container.devboard
        client.host = "127.0.0.1"
        client.httpPort = fake.httpPort
        client.uartPort = fake.uartPort
        open(DeckScreen.Devboard)

        fun tap(text: String) {
            rule.onAllNodesWithText(text)[0].performClick()
            settle()
        }
        // Ağ istekleri gerçek iş parçacığında döner: sonuç ekrana düşene kadar bekle
        fun waitFor(text: String) {
            val deadline = System.currentTimeMillis() + 5000
            while (rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isEmpty()) {
                check(System.currentTimeMillis() < deadline) { "'$text' görünmedi\n" + rule.onRoot().printToString() }
                Thread.sleep(30)
                settle(50)
            }
        }
        tap("BAĞLAN / YENİLE")
        waitFor("0.4.1")
        tap("AĞLAR")
        tap("AĞLARI TARA")
        waitFor("Yakin")
        tap("LED")
        tap("● Kırmızı")
        val deadline = System.currentTimeMillis() + 5000
        while (fake.posts.none { it.first == "/api/v1/gpio/led" }) {
            check(System.currentTimeMillis() < deadline) { "LED isteği gitmedi" }
            Thread.sleep(30)
            settle(50)
        }
        settle()
        tap("AYAR")
        waitFor("Kartın ağ adı")
    }

    @Test
    fun anaMenudenFlipperAracMerkeziAcilir() {
        open(DeckScreen.Home)
        vm.homeIndex = 0
        press(DeckKey.Up) // en üst satırdan yukarı: alttaki geniş düğme
        press(DeckKey.Ok)
        assertEquals(DeckScreen.FlipperControl, vm.current)
        rule.onNode(hasText("Canlı Ekran")).assertExists()
    }

    @Test
    fun tamKonumYaklasikKonumlaBirlikteIstenir() {
        val checker = (RuntimeEnvironment.getApplication() as KomutaApp).container.permissions
        for (g in PermissionGroup.entries) {
            val list = checker.permissionsFor(g)
            if (android.Manifest.permission.ACCESS_FINE_LOCATION in list) {
                assertTrue("$g: $list", android.Manifest.permission.ACCESS_COARSE_LOCATION in list)
            }
        }
    }

    @Test
    fun hesapMakinesiHesaplar() {
        open(DeckScreen.Calculator)
        type("12+3*4")
        press(DeckKey.Enter)
        rule.onAllNodesWithText("24")[0].assertExists()
    }

    @Test
    fun terminalKomutCalistirir() {
        open(DeckScreen.Terminal)
        type("yardim")
        press(DeckKey.Enter)
        rule.onNode(hasText("flipper  fener ac|kapat", substring = true)).assertExists()
    }

    @Test
    fun anaMenuKisayollariDogruEkraniAcar() {
        val map = mapOf(
            "t" to DeckScreen.Terminal, "f" to DeckScreen.Torch, "j" to DeckScreen.Calculator, "m" to DeckScreen.Notepad,
            "w" to DeckScreen.WifiMenu, "b" to DeckScreen.Bluetooth, "n" to DeckScreen.Rfid, "u" to DeckScreen.FlipperManager,
        )
        for ((k, target) in map) {
            open(DeckScreen.Home)
            press(DeckKey.Text(k))
            assertEquals(target, vm.current)
        }
    }

    // ───────────── AION menü ağacı (docs/AION_ENVANTER.md): videodaki ad/sıra/sayaç ─────────────

    private fun shows(t: String, exact: Boolean = false) =
        rule.onAllNodesWithText(t, substring = !exact).fetchSemanticsNodes().isNotEmpty()

    /** Menüyü açar; her satırın videodaki sırada olduğunu ve sayacın "n/N" (N = gerçek satır sayısı) olduğunu doğrular. */
    private fun assertMenu(screen: DeckScreen, labels: List<String>) {
        open(screen)
        for ((i, label) in labels.withIndex()) {
            if (i > 0) press(DeckKey.Down)
            settle(300)
            assertTrue("$screen: '$label' görünmüyor", shows(label))
            assertTrue("$screen: sayaç ${i + 1}/${labels.size} değil", shows("${i + 1}/${labels.size}", exact = true))
        }
    }

    @Test
    fun aionMenuleriVideodakiSiraVeGercekSayacla() {
        assertMenu(DeckScreen.Clock, listOf("Saat Ekranı", "Saati Ayarla", "Bildirim Filtreleri", "Ana Menü"))
        assertMenu(DeckScreen.Bluetooth, listOf("BT Tara", "Kayıtlı Cihazlar", "Ana Menü"))
        assertMenu(DeckScreen.Infrared, listOf("Öğren", "Kayıtlı", "Hazır Komutlar", "Klima Kontrol", "Toplu TV Kapat", "Favoriler"))
        assertMenu(DeckScreen.Rfid, listOf("Oku", "Yayınla", "Yaz", "Kayıtlı", "125 kHz", "Ayarlar"))
        assertMenu(DeckScreen.Rfid125, listOf("Oku", "Kayıtlı", "Geri"))
        assertMenu(DeckScreen.WifiDeauth, listOf("Standart Bağlantı Kesme", "Bağlantı Engelleme", "Kanal Manipülasyonu", "İleri Bağlantı Engelleme", "Geri"))
        assertMenu(DeckScreen.WifiTwin, listOf("Başlat", "Ayarlar", "Durum", "Kimlikleri Temizle", "Geri"))
        assertMenu(DeckScreen.Games, listOf("YILAN", "PING PONG", "FLAPPY", "KARŞIYA GEÇ", "UZAY ARACI", "ANA MENÜ"))
    }

    @Test
    fun anaMenuSayaciGercekOgeSayisiylaTutarli() {
        open(DeckScreen.Home)
        // 15 karo + Flipper Araç Merkezi düğmesi = 16; hiçbiri silinmedi
        assertTrue(shows("1/16"))
        assertTrue(shows("FLIPPER ARAÇ MERKEZİ"))
        press(DeckKey.Down)
        assertTrue(shows("6/16"))
    }

    @Test
    fun saatMenusuSaatEkraniniVeAnaMenuyuAcar() {
        open(DeckScreen.Clock)
        press(DeckKey.Ok)
        assertEquals(DeckScreen.ClockFace, vm.current)
        open(DeckScreen.Clock)
        repeat(3) { press(DeckKey.Down) }
        press(DeckKey.Ok)
        assertEquals(DeckScreen.Home, vm.current)
    }

    @Test
    fun dogrulanmamisSatirlarAcikcaHenuzUygulanmadiDer() {
        open(DeckScreen.Rfid)
        press(DeckKey.Down) // Yayınla
        press(DeckKey.Ok)
        assertEquals(DeckScreen.Planned, vm.current)
        assertTrue(shows("HENÜZ UYGULANMADI"))
        assertTrue(shows("klonlama bu uygulamaya eklenmeyecek"))
    }

    @Test
    fun demoEkranlariDemoOlarakIsaretliVeGonderimYapmaz() {
        open(DeckScreen.WifiDeauth)
        assertTrue(shows("DEMO · SİMÜLASYON"))
        press(DeckKey.Ok)
        assertEquals(DeckScreen.AttackDemo, vm.current)
        assertTrue(shows("DEMO · SİMÜLASYON"))
        assertTrue(shows("ÖRNEK VERİ"))
        assertTrue(shows("Tekrar oynat"))
        press(DeckKey.Esc)
        assertEquals(DeckScreen.WifiDeauth, vm.current)
        open(DeckScreen.WifiTwin)
        press(DeckKey.Ok) // Başlat → DEMO
        assertEquals(DeckScreen.AttackDemo, vm.current)
        assertTrue(shows("ZİYARETÇİLER"))
        assertTrue(shows("ÖRNEK VERİ"))
    }

    @Test
    fun saldiriMenusundenAltMenuyeGidilir() {
        open(DeckScreen.WifiAttacks)
        assertTrue(shows("1/6"))
        press(DeckKey.Ok) // Bağlantı Kesme
        assertEquals(DeckScreen.WifiDeauth, vm.current)
        open(DeckScreen.WifiAttacks)
        repeat(4) { press(DeckKey.Down) } // Sahte İkiz
        press(DeckKey.Ok)
        assertEquals(DeckScreen.WifiTwin, vm.current)
    }

    @Test
    fun tumTvKapatMenuSatiriGonderimBaslatmadanAcilir() {
        open(DeckScreen.Infrared)
        repeat(4) { press(DeckKey.Down) } // Toplu TV Kapat
        press(DeckKey.Ok)
        assertEquals(DeckScreen.InfraredSweep, vm.current)
        // Yalnız açılır; OK'a basılana kadar hiçbir şey gönderilmez
        assertTrue(!shows("GÖNDERİLİYOR"))
    }

    @Test
    fun favorilerSayfasiBosken_aciklamaGosterir() {
        open(DeckScreen.InfraredFavorites)
        assertTrue(shows("Henüz favori yok") || shows("FAVORİLER"))
    }

    @Test
    fun irCihazTuruAgaciVideodakiSirayla() {
        open(DeckScreen.Infrared)
        press(DeckKey.Down); press(DeckKey.Down) // Hazır Komutlar
        press(DeckKey.Ok)
        assertEquals(DeckScreen.IrTypes, vm.current)
        assertMenu(DeckScreen.IrTypes, listOf("TV", "Klima", "Akıllı TV", "Projeksiyon cihazı", "Uydu alıcısı", "Android TV kutusu", "Klasik liste", "Geri"))
    }

    @Test
    fun tvKomutlariListelenirAramaSuzerVeFlipperYokkenGonderimYapilmaz() {
        open(DeckScreen.IrTypes)
        press(DeckKey.Ok) // TV
        assertEquals(DeckScreen.IrCommands, vm.current)
        assertTrue(shows("Komut ara"))
        assertTrue(shows("Aç/Kapat"))
        type("ses")
        assertTrue(shows("Ses +"))
        assertTrue(shows("Sessiz"))
        assertTrue(!shows("Kanal +"))
        press(DeckKey.Down); press(DeckKey.Ok) // Ses +
        assertEquals(DeckScreen.IrCommand, vm.current)
        assertTrue(shows("Flipper bağlı değil"))
        press(DeckKey.Ok)
        assertTrue(!shows("GÖNDERİLDİ"))
    }

    @Test
    fun kutuphanesiOlmayanTurOgrenmeyeYonlendirir() {
        open(DeckScreen.IrTypes)
        repeat(4) { press(DeckKey.Down) } // Uydu alıcısı
        press(DeckKey.Ok)
        assertTrue(shows("evrensel kütüphanesinde Uydu alıcısı yok"))
        press(DeckKey.Ok) // Öğren
        assertEquals(DeckScreen.IrLearn, vm.current)
    }

    @Test
    fun klimaDegerleriYonTuslariylaDegisirVeKalici() {
        open(DeckScreen.IrAc)
        assertTrue(shows("Protokol: Coolix"))
        repeat(3) { press(DeckKey.Down) } // Sıcaklık
        press(DeckKey.Right)
        assertTrue(shows("Sıcaklık — 25 C"))
        press(DeckKey.Left); press(DeckKey.Left)
        assertTrue(shows("Sıcaklık — 23 C"))
        assertEquals(DeckScreen.IrAc, vm.current)
        open(DeckScreen.IrAc)
        assertTrue(shows("Sıcaklık — 23 C"))
        repeat(3) { press(DeckKey.Down) }
        press(DeckKey.Down); press(DeckKey.Down); press(DeckKey.Down) // Dene
        press(DeckKey.Ok)
        assertTrue(shows("Flipper bağlı değil"))
    }

    @Test
    fun kaydedilenSinyalKayitliEkranindaListelenir() {
        val c = (RuntimeEnvironment.getApplication() as KomutaApp).container
        c.settings.saveIrSignal("Tv/Power", "type: parsed\nprotocol: NEC\naddress: 04 00 00 00\ncommand: 08 00 00 00\n")
        open(DeckScreen.IrSaved)
        assertTrue(shows("TV · Aç/Kapat"))
        press(DeckKey.Ok)
        assertEquals(DeckScreen.IrCommand, vm.current)
        assertTrue(shows("kayıtlı sinyal"))
        c.settings.removeIrSignal("Tv/Power")
    }

    private fun container() = (RuntimeEnvironment.getApplication() as KomutaApp).container

    @Test
    fun ayarlarVideodakiSirayla_HareketiAzaltKalicidir() {
        open(DeckScreen.Settings)
        for ((i, label) in listOf("WiFi UNUT", "SIFIRLA", "TUŞ SESİ", "HAREKETİ AZALT").withIndex()) {
            if (i > 0) press(DeckKey.Down)
            settle(300)
            assertTrue("'$label' görünmüyor", shows(label))
            assertTrue(shows("${i + 1}/13", exact = true))
        }
        press(DeckKey.Ok) // imleç Hareketi azalt'ta
        assertTrue(container().settings.reduceMotion.value)
        // Animasyonlar durmuşken de her ekran açılabilmeli
        for (screen in listOf(DeckScreen.Home, DeckScreen.ClockFace, DeckScreen.RfidRead, DeckScreen.Torch)) open(screen)
        container().settings.setReduceMotion(false)
    }

    @Test
    fun sifirlaOnayIsterVeKorunacaklariSilmez() {
        val c = container()
        c.settings.setVolume(30)
        c.settings.toggleIrFavorite("TV Güç (LG)")
        c.labScopeStore.addNetwork("lab", "LabAg", null)
        open(DeckScreen.ResetApp)
        press(DeckKey.Ok) // Vazgeç
        assertEquals(30, c.settings.volume.value)
        open(DeckScreen.ResetApp)
        press(DeckKey.Down); press(DeckKey.Ok)
        assertEquals(80, c.settings.volume.value)
        assertTrue(c.settings.irFavorites.value.isEmpty())
        assertTrue(c.labScopeStore.networks.value.any { it.ssid == "LabAg" })
    }

    @Test
    fun wifiUnutIkiOkIleSiler() {
        val c = container()
        c.labScopeStore.networks.value.forEach { c.labScopeStore.removeNetwork(it.id) }
        c.labScopeStore.addNetwork("lab", "SilinecekAg", null)
        open(DeckScreen.WifiForget)
        press(DeckKey.Down); press(DeckKey.Ok)
        assertEquals(1, c.labScopeStore.networks.value.size)
        press(DeckKey.Ok)
        assertTrue(c.labScopeStore.networks.value.isEmpty())
    }

    @Test
    fun saatMenusuAyarVeBildirimEkranlariniAcar() {
        open(DeckScreen.Clock)
        press(DeckKey.Down); press(DeckKey.Ok)
        assertEquals(DeckScreen.ClockSet, vm.current)
        assertTrue(shows("Flipper bağlı değil"))
        open(DeckScreen.Clock)
        press(DeckKey.Down); press(DeckKey.Down); press(DeckKey.Ok)
        assertEquals(DeckScreen.NotifyFilters, vm.current)
        assertTrue(shows("Bildirim erişimi"))
        assertTrue(shows("Kısıtlanmış ayarlara izin ver"))
        open(DeckScreen.ClockFace)
        assertTrue(shows("BİLDİRİM ERİŞİMİ KAPALI"))
    }

    @Test
    fun bildirimFiltresiGizlenenVeSurenleriCikarir() {
        fun n(key: String, pkg: String, ongoing: Boolean) =
            com.komuta.merkezi.data.notify.PhoneNotification(key, pkg, pkg, "b", "m", 1L, ongoing)
        val all = listOf(n("1", "a", false), n("2", "b", false), n("3", "a", true))
        val store = com.komuta.merkezi.data.notify.NotificationStore
        assertEquals(listOf("2"), store.visible(all, setOf("a"), false).map { it.key })
        assertEquals(listOf("1", "3"), store.visible(all, setOf("b"), true).map { it.key })
    }

    @Test
    fun agGuvenligiMitmVeWifiMenusundenAcilir() {
        open(DeckScreen.WifiMenu)
        repeat(6) { press(DeckKey.Down) }
        press(DeckKey.Ok)
        assertEquals(DeckScreen.NetGuard, vm.current)
        assertTrue(shows("ARP sahteciliği buradan görülemez"))
    }

    @Test
    fun agGuvenligiSahteIkizVeDegisenGecidiBildirir() {
        fun ag(ssid: String, bssid: String, security: String) =
            com.komuta.merkezi.data.hardware.WifiNetwork(ssid, bssid, -50, 2437, 6, "2.4 GHz", security, 20, "")
        val guard = com.komuta.merkezi.data.net.NetworkGuard
        val twins = guard.evilTwin(
            listOf(
                ag("Ev", "AA:BB:CC:00:00:01", "WPA2"), ag("Ev", "11:22:33:00:00:02", "AÇIK"),
                ag("Ofis", "AA:BB:CC:00:00:03", "WPA2"), ag("Ofis", "AA:BB:CC:00:00:04", "WPA2"),
                ag("Kafe", "AA:BB:CC:00:00:05", "WPA2"), ag("Kafe", "DD:EE:FF:00:00:06", "WPA2"),
            ),
        )
        assertEquals(listOf("Sahte ikiz şüphesi: Ev" to true, "Farklı üretici: Kafe" to false), twins.map { it.title to it.warn })

        val link = com.komuta.merkezi.data.net.NetworkGuard.Link("Ev", "192.168.1.1", listOf("192.168.1.1"))
        assertTrue(guard.connection(link, link.encode()).none { it.warn })
        val changed = guard.connection(link.copy(gateway = "192.168.1.66", dns = listOf("10.0.0.9")), link.encode())
        assertEquals(listOf("Ağ geçidi değişti", "DNS sunucusu değişti"), changed.filter { it.warn }.map { it.title })
    }
}
