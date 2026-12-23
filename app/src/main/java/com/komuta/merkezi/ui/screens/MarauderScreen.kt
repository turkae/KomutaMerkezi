package com.komuta.merkezi.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.data.labscope.LabScopeGateway
import com.komuta.merkezi.data.marauder.MarauderData
import com.komuta.merkezi.data.marauder.MarauderExplain
import com.komuta.merkezi.data.marauder.MarauderGroup
import com.komuta.merkezi.data.marauder.MarauderRequest
import com.komuta.merkezi.data.marauder.MarauderRequests
import com.komuta.merkezi.data.marauder.MarauderState
import com.komuta.merkezi.data.marauder.MarauderStatus
import com.komuta.merkezi.data.marauder.MarauderTool
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.flipper.FlipperRpc
import com.komuta.merkezi.flipper.FlipperStatus
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.MenuEntry
import com.komuta.merkezi.ui.components.cyberdeck.MenuList
import com.komuta.merkezi.ui.components.cyberdeck.MonoLine
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val tabs = listOf("KURULUM", "ARAÇLAR", "SONUÇ", "KAYIT", "KAPSAM")
const val TAB_SETUP = 0
/** Saldırı/keşif araçları sekmesi; Flipper merkezindeki "Saldırı Araçları" karosu doğrudan buraya açılır. */
const val TAB_TOOLS = 1
const val TAB_RESULTS = 2
const val TAB_LOG = 3
const val TAB_SCOPE = 4

/** Listedeki satır; [run] yoksa yalnız bilgi gösterir. [color] önem derecesini gösterir (ör. şüpheli bulgu = kırmızı). */
private class Line(val label: String, val detail: String? = null, val color: androidx.compose.ui.graphics.Color? = null, val run: (() -> Unit)? = null)

/** KAPSAM sekmesindeki "+ ekle" akışı: tek metin alanı, adım adım ilerler (parola girişiyle aynı desen). */
private sealed interface ScopeForm {
    val step: Int
    data class Device(override val step: Int, val label: String = "", val mac: String = "") : ScopeForm
    data class Network(override val step: Int, val label: String = "", val ssid: String = "", val cidr: String = "") : ScopeForm
}

private fun scopeFormPrompt(f: ScopeForm): String = when (f) {
    is ScopeForm.Device -> if (f.step == 0) "CİHAZ ETİKETİ" else "MAC ADRESİ"
    is ScopeForm.Network -> when (f.step) {
        0 -> "AĞ ETİKETİ"
        1 -> "AĞ ADI (SSID)"
        else -> "IP ARALIĞI, ÖR. 192.168.1.0/24 (boş: yalnız JOIN)"
    }
}

/** Donanım bağlantısı. Kaynak: Flipper furi_hal pin tablosu, devboard UART0 (GPIO43/44), Marauder Flipper derlemesi. */
internal val marauderWiring = listOf(
    "Flipper 13 (TX) → kart GPIO44 (RX)",
    "Flipper 14 (RX) ← kart GPIO43 (TX)",
    "GND: başlık pinleri 8 / 11 / 18 (ortak)",
    "Besleme: başlıktan 3,3 V (pin 9)",
    "Mantık seviyesi: iki taraf da 3,3 V",
    "Seri hız: 115200 8N1",
    "Telefon: USB host (OTG) + veri kablosu",
)

/**
 * ESP32 Marauder (WiFi Devboard) kontrol ekranı. Komutlar Flipper'ın USB-UART köprüsü üzerinden gider;
 * sonuçlar yalnız karttan gelen satırlardan dolar. [initialTab]: Flipper merkezindeki "Saldırı Araçları"
 * karosu [TAB_TOOLS] ile açar, "Marauder" karosu ve WiFi Kartı menüsü [TAB_SETUP] ile.
 */
@Composable
fun MarauderScreen(initialTab: Int = TAB_SETUP) {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session = c.marauder
    val state by session.state.collectAsState()
    val flipper by c.flipper.connection.collectAsState()
    val scopeStore = c.labScopeStore
    val scopeNetworks by scopeStore.networks.collectAsState()
    val scopeDevices by scopeStore.devices.collectAsState()
    val scopeAudit by scopeStore.audit.collectAsState()

    var tab by remember { mutableIntStateOf(initialTab) }
    var selected by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }
    var apMenu by remember { mutableStateOf<Int?>(null) }
    /** SONUÇ sekmesi: yalnız şüpheli bulguları göster. */
    var onlySuspicious by remember { mutableStateOf(false) }
    /** Parola girilen ağın `list -a` numarası. */
    var passwordFor by remember { mutableStateOf<Int?>(null) }
    var password by remember { mutableStateOf("") }
    var scopeForm by remember { mutableStateOf<ScopeForm?>(null) }
    var scopeText by remember { mutableStateOf("") }

    DisposableEffect(Unit) { onDispose { deck.setKeyboardFocus(false) } }

    // Karttan bağlantı koparsa yarım kalmış kapsam formu ya da parola girişi güvenle iptal edilir
    LaunchedEffect(state.linked) {
        if (!state.linked) {
            if (passwordFor != null) { passwordFor = null; password = ""; note = "Bağlantı kesildi: parola girişi iptal edildi" }
            if (scopeForm != null) { scopeForm = null; scopeText = ""; note = "Bağlantı kesildi: kapsam girişi iptal edildi" }
        }
    }

    fun openTab(i: Int) {
        tab = i
        selected = 0
        apMenu = null
        onlySuspicious = false
        passwordFor = null
        scopeForm = null
        scopeText = ""
        deck.setKeyboardFocus(false)
    }

    /** Dinleme/algılama/liste/kart komutları için: JOIN ve PORT_SCAN buradan gönderilmez, onlar
     * kapsam kontrollü [commitPassword] ve `portscan` satırından (c.labScope ile) gider. */
    fun send(request: MarauderRequest) {
        note = null
        if (!state.linked) {
            note = "Önce KURULUM sekmesinden karta bağlanın"
            feedback.reject()
            return
        }
        c.labScope.sendPassive(request)
    }

    fun openBridge() {
        note = null
        when {
            flipper.address?.startsWith("usb:") == true -> {
                c.flipper.disconnect()
                note = "Flipper USB bağlantısı kapatıldı (köprü USB'yi kullanacak). Bluetooth'tan bağlanıp tekrar dokunun"
            }
            flipper.status != FlipperStatus.READY ->
                note = "Flipper'a Bluetooth ile bağlanın ya da Flipper'da GPIO > USB-UART Bridge'i elle açın"
            else -> scope.launch {
                note = "Flipper'da köprü açılıyor…"
                try {
                    c.flipper.client.startApp("GPIO")
                    delay(700)
                    c.flipper.client.pressKey(FlipperRpc.InputKey.OK)
                    note = "Köprü komutu gönderildi. Flipper ekranında 'USB-UART' görünmeli; sonra kabloyu takıp bağlanın"
                } catch (e: Exception) {
                    note = "HATA: ${e.message}"
                    feedback.reject()
                }
            }
        }
    }

    fun connectBoard() {
        note = null
        // Uygulamanın kendi USB RPC bağlantısı hattı tutuyorsa bırakılır
        if (flipper.address?.startsWith("usb:") == true) c.flipper.disconnect()
        session.connect()
    }

    fun commitPassword() {
        val index = passwordFor ?: return
        if (!state.linked) {
            note = "Önce KURULUM sekmesinden karta bağlanın"
            feedback.reject()
            return
        }
        val ssid = state.data.apList.firstOrNull { it.index == index }?.ssid.orEmpty()
        when (val result = c.labScope.joinNetwork(index, ssid, password)) {
            is LabScopeGateway.Result.Sent -> {
                passwordFor = null
                password = ""
                deck.setKeyboardFocus(false)
            }
            is LabScopeGateway.Result.Blocked -> {
                note = result.reason
                feedback.reject()
            }
        }
    }

    fun commitScopeForm() {
        when (val f = scopeForm) {
            is ScopeForm.Device -> when (f.step) {
                0 -> { scopeForm = f.copy(step = 1, label = scopeText); scopeText = "" }
                else -> {
                    scopeStore.addDevice(f.label, scopeText)
                    scopeForm = null
                    scopeText = ""
                    note = "Laboratuvar cihazı eklendi: ${f.label}"
                    deck.setKeyboardFocus(false)
                }
            }
            is ScopeForm.Network -> when (f.step) {
                0 -> { scopeForm = f.copy(step = 1, label = scopeText); scopeText = "" }
                1 -> {
                    if (scopeText.isBlank()) {
                        note = "Ağ adı (SSID) boş olamaz"
                        feedback.reject()
                    } else {
                        scopeForm = f.copy(step = 2, ssid = scopeText); scopeText = ""
                    }
                }
                else -> {
                    scopeStore.addNetwork(f.label, f.ssid, scopeText.ifBlank { null })
                    scopeForm = null
                    scopeText = ""
                    note = "Yetkilendirilmiş ağ eklendi: ${f.ssid}"
                    deck.setKeyboardFocus(false)
                }
            }
            null -> {}
        }
    }

    fun share() {
        val text = state.log.joinToString("\n") { (if (it.outgoing) "> " else "  ") + it.text }
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        runCatching { context.startActivity(Intent.createChooser(intent, "Seri kaydı paylaş").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { note = "Paylaşılamadı: ${it.message}" }
    }

    val connected = state.linked
    val lines: List<Line> = when (tab) {
        TAB_SETUP -> buildList {
            add(Line("1 · Flipper'da köprüyü aç", "GPIO") { openBridge() })
            when {
                connected -> add(Line("Kartla bağlantıyı kes", "■") { session.disconnect() })
                state.status == MarauderStatus.DENIED -> {
                    add(Line("İzin iste ve yeniden dene", "USB") { connectBoard() })
                    add(Line("USB izni olmadan karta erişilemez"))
                }
                state.connecting -> {
                    add(Line("Vazgeç", "■") { session.disconnect() })
                    if (state.status == MarauderStatus.WAITING_DEVICE) add(Line("Şimdi yeniden dene", "USB") { connectBoard() })
                }
                else -> add(Line("2 · USB'den karta bağlan", "115200") { connectBoard() })
            }
            add(Line("Flipper ekranını göster", "▶") { deck.navigate(DeckScreen.FlipperLive) })
            if (connected) add(Line("Kart bilgisini iste", "info") { send(MarauderRequests.simple(MarauderTool.INFO)) })
            marauderWiring.forEach { add(Line(it)) }
            add(Line("Kartta ESP32 Marauder yüklü olmalı"))
            add(Line("Marauder yüklenince Blackmagic kalkar"))
        }
        TAB_TOOLS -> buildList {
            if (state.running != null) add(Line("■ DURDUR: ${state.running!!.title}", "stopscan") { session.stop() })
            MarauderGroup.entries.forEach { group ->
                add(Line("— ${group.title} —"))
                MarauderTool.buttons.filter { it.group == group }.forEach { tool ->
                    val mark = if (state.running == tool) "● " else ""
                    val missing = !tool.availableOn(state.data.info["Version"])
                    add(Line(mark + tool.title, if (missing) "kartta yok" else tool.command.substringBefore(' ')) { send(MarauderRequests.simple(tool)) })
                }
                if (group == MarauderGroup.ANALYSIS) {
                    listOf(1, 6, 11).forEach { ch -> add(Line("Kanal $ch'e geç", "channel") { send(MarauderRequests.setChannel(ch)) }) }
                }
            }
            add(Line("Yayın yapan saldırı komutları uygulamada yoktur"))
        }
        TAB_RESULTS -> resultLines(
            state = state,
            apMenu = apMenu,
            onlySuspicious = onlySuspicious,
            onToggleFilter = { onlySuspicious = !onlySuspicious; selected = 0 },
            onAp = { apMenu = it; selected = 0 },
            onJoin = { index ->
                passwordFor = index
                password = ""
                deck.setKeyboardFocus(true)
            },
            send = ::send,
            onPortScan = { ipIndex, ip ->
                note = null
                if (!state.linked) {
                    note = "Önce KURULUM sekmesinden karta bağlanın"
                    feedback.reject()
                } else when (val result = c.labScope.portScan(ipIndex, ip)) {
                    is LabScopeGateway.Result.Sent -> {}
                    is LabScopeGateway.Result.Blocked -> { note = result.reason; feedback.reject() }
                }
            },
            onClear = { session.clearResults() },
        )
        TAB_SCOPE -> scopeLines(
            networks = scopeNetworks,
            devices = scopeDevices,
            audit = scopeAudit,
            onRemoveNetwork = { scopeStore.removeNetwork(it) },
            onRemoveDevice = { scopeStore.removeDevice(it) },
            onAddNetwork = { scopeForm = ScopeForm.Network(0); scopeText = ""; deck.setKeyboardFocus(true) },
            onAddDevice = { scopeForm = ScopeForm.Device(0); scopeText = ""; deck.setKeyboardFocus(true) },
            onClearAudit = { scopeStore.clearAudit() },
        )
        else -> buildList {
            add(Line("Kaydı paylaş", "${state.log.size} satır") { share() })
            add(Line("Sonuçları ve kaydı temizle", "") { session.clearResults() })
        }
    }

    OnDeckKey { key ->
        if (passwordFor != null) {
            when (key) {
                is DeckKey.Text -> password = (password + key.value).take(63)
                DeckKey.Backspace -> password = password.dropLast(1)
                DeckKey.Ok, DeckKey.Enter -> commitPassword()
                DeckKey.Esc -> {
                    passwordFor = null
                    deck.setKeyboardFocus(false)
                }
                else -> {}
            }
            return@OnDeckKey
        }
        if (scopeForm != null) {
            when (key) {
                is DeckKey.Text -> scopeText = (scopeText + key.value).take(64)
                DeckKey.Backspace -> scopeText = scopeText.dropLast(1)
                DeckKey.Ok, DeckKey.Enter -> commitScopeForm()
                DeckKey.Esc -> {
                    scopeForm = null
                    scopeText = ""
                    deck.setKeyboardFocus(false)
                }
                else -> {}
            }
            return@OnDeckKey
        }
        when (key) {
            DeckKey.Left -> if (tab == TAB_SETUP) deck.back() else openTab(tab - 1)
            DeckKey.Right -> openTab((tab + 1) % tabs.size)
            DeckKey.Up, DeckKey.Down -> {
                // Başlık / bilgi satırları atlanır ki OK hep bir işe denk gelsin
                val step = if (key == DeckKey.Up) -1 else 1
                var i = selected
                for (n in lines.indices) {
                    i = Math.floorMod(i + step, lines.size.coerceAtLeast(1))
                    if (lines.getOrNull(i)?.run != null) break
                }
                selected = i
            }
            DeckKey.Ok, DeckKey.Enter -> lines.getOrNull(selected)?.run?.invoke()
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader(
            "MARAUDER",
            state.status.label.uppercase(),
            accent = when (state.status) {
                MarauderStatus.CONNECTED -> Cd.Green
                MarauderStatus.ERROR, MarauderStatus.NO_RESPONSE, MarauderStatus.DENIED -> Cd.Red
                else -> Cd.Amber
            },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            tabs.forEachIndexed { i, name ->
                Box(
                    Modifier
                        .weight(1f)
                        .background(if (i == tab) Cd.Amber.copy(alpha = 0.18f) else Cd.Cyan.copy(alpha = 0.06f), RoundedCornerShape(3.dp))
                        .border(0.8.dp, if (i == tab) Cd.Amber else Cd.Cyan.copy(alpha = 0.3f), RoundedCornerShape(3.dp))
                        .clickable { openTab(i) }
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(name, style = hudText(9, if (i == tab) Cd.Amber else Cd.Text, FontWeight.SemiBold)) }
            }
        }
        val message = note
            ?: state.pendingTool?.let { "⏳ ${it.title} gönderiliyor…" }
            ?: state.message
            ?: state.running?.let { "● Çalışıyor: ${it.title}" }
            ?: if (state.busy) "⏳ İşlem sürüyor…" else null
        if (message != null) Text(message, style = hudText(9, if (state.status == MarauderStatus.CONNECTED) Cd.Green else Cd.Amber), maxLines = 3)
        if (passwordFor != null) MonoLine("PAROLA: ${"•".repeat(password.length)}▌ (Enter: bağlan, Esc: vazgeç)", Cd.Amber, 9)
        scopeForm?.let { f -> MonoLine("${scopeFormPrompt(f)}: $scopeText▌ (Enter: ileri, Esc: vazgeç)", Cd.Amber, 9) }

        MenuList(
            lines.map { MenuEntry(it.label, it.detail, enabled = it.run != null, accent = it.color ?: if (it.label.startsWith("— ")) Cd.Cyan else null) },
            selected.coerceIn(0, (lines.size - 1).coerceAtLeast(0)),
            Modifier.weight(if (tab == TAB_LOG) 0.4f else 1f).fillMaxWidth(),
            { selected = it },
            { i -> selected = i; lines.getOrNull(i)?.run?.invoke() },
        )
        if (tab == TAB_LOG) LogView(state, Modifier.weight(0.6f).fillMaxWidth())
        KeyHint("◀▶ sekme · ▲▼ seç · OK · RX ${state.rxLines} satır" + if (state.corruptLines > 0) " · bozuk ${state.corruptLines}" else "")
    }
}

/** Ham seri kayıt: ">" giden komut, "!" bozuk satır. Yeni satır geldikçe sona kayar. */
@Composable
private fun LogView(state: MarauderState, modifier: Modifier) {
    val list = rememberLazyListState()
    LaunchedEffect(state.log.size) { if (state.log.isNotEmpty()) list.scrollToItem(state.log.size - 1) }
    LazyColumn(modifier, state = list) {
        items(state.log) { line ->
            val prefix = when {
                line.outgoing -> "> "
                line.corrupt -> "! "
                else -> "  "
            }
            MonoLine(prefix + line.text, if (line.outgoing) Cd.Cyan else if (line.corrupt) Cd.Red else Cd.Text, 9)
        }
    }
}

private fun resultLines(
    state: MarauderState,
    apMenu: Int?,
    onlySuspicious: Boolean,
    onToggleFilter: () -> Unit,
    onAp: (Int?) -> Unit,
    onJoin: (Int) -> Unit,
    send: (MarauderRequest) -> Unit,
    onPortScan: (Int, String) -> Unit,
    onClear: () -> Unit,
): List<Line> {
    val d: MarauderData = state.data
    val ap = apMenu?.let { index -> d.apList.firstOrNull { it.index == index } }
    if (ap != null) {
        return listOf(
            Line("Ağ: ${ap.ssid}", "CH${ap.channel} ${ap.rssi}"),
            Line("Bu ağa bağlan (kendi ağınız)", "join") { onJoin(ap.index) },
            Line("Hareket algılamayı başlat", if (MarauderTool.CSI_START.availableOn(d.info["Version"])) "csi" else "kartta yok") {
                send(MarauderRequests.csiStart(ap.index))
            },
            Line("‹ Sonuçlara dön") { onAp(null) },
        )
    }
    // Şüpheli bulgu türü sayısı: deauth ve SAE bir "olay kategorisi" sayılır, diğerleri kendi başlarına.
    val suspiciousCount = d.pineapples.size + d.multiSsid.size + d.pwnagotchis.size + d.duplicateNames.size +
        (if (d.deauthCount > 0) 1 else 0) + (if (d.saeCount > 0) 1 else 0)
    val hasAnyData = d.networks.isNotEmpty() || d.apList.isNotEmpty() || d.clients.isNotEmpty() ||
        d.clientList.isNotEmpty() || d.probes.isNotEmpty() || d.listEntries.isNotEmpty() || d.hosts.isNotEmpty() ||
        d.hostList.isNotEmpty() || d.openPorts.isNotEmpty() || d.csi != null || d.info.isNotEmpty() ||
        d.counters.isNotEmpty() || d.join != null || suspiciousCount > 0
    return buildList {
        state.running?.let { add(Line("● Çalışıyor: ${it.title}")) }
        d.boardError?.let { add(Line("⚠ $it")) }

        // Tek satırlık özet + filtre anahtarı: listeyi ekstra satırlarla şişirmeden tek dokunuşluk kontrol.
        add(
            Line(
                "ÖZET: Ağ ${d.networks.size + d.apList.size} · Cihaz ${d.clients.size} · Arama ${d.probes.size}",
                if (onlySuspicious) "‹ tümünü göster" else "şüpheli $suspiciousCount (dokun: filtrele)",
                color = if (suspiciousCount > 0 && !onlySuspicious) Cd.Red else Cd.Amber,
            ) { onToggleFilter() },
        )

        if (d.deauthCount > 0) {
            add(Line("⚠ Bağlantı kesme çerçevesi görüldü", "${d.deauthCount}", color = Cd.Red))
            d.recentDeauth.firstOrNull()?.let { add(Line("  ${it.source} → ${it.destination}", "CH${it.channel}", color = Cd.TextDim)) }
            MarauderExplain.deauth.forEach { add(Line("  $it", color = Cd.TextDim)) }
        }
        d.pineapples.values.forEach {
            add(Line("⚠ Pineapple şüphesi: ${it.ssid}", "CH${it.channel} ${it.rssi}", color = Cd.Red))
            add(Line("  ${it.mac}", color = Cd.TextDim))
            MarauderExplain.pineapple(it.detection, it.mac).forEach { text -> add(Line("  $text", color = Cd.TextDim)) }
        }
        d.multiSsid.values.forEach {
            // Firmware 3 farklı addan sonrasını saymaz: "3" en az 3 demektir
            add(Line("⚠ Çok ağ adlı cihaz: ${it.mac}", "${it.count}+ ad", color = Cd.Red))
            add(Line("  son ad: ${it.ssid}", "CH${it.channel} ${it.rssi}", color = Cd.TextDim))
            MarauderExplain.multiSsid.forEach { text -> add(Line("  $text", color = Cd.TextDim)) }
        }
        d.pwnagotchis.forEach { (name, pwned) -> add(Line("⚠ Pwnagotchi: $name", pwned?.let { "pwnd $it" }, color = Cd.Red)) }
        d.duplicateNames.forEach { (ssid, list) -> add(Line("Aynı adlı erişim noktası: $ssid", "${list.size} adet", color = Cd.Amber)) }
        if (d.duplicateNames.isNotEmpty()) add(Line("  Tek başına kanıt değil: mesh/tekrarlayıcı da böyle görünür", color = Cd.TextDim))
        if (d.saeCount > 0) add(Line("WPA3 SAE commit çerçevesi", "${d.saeCount}", color = Cd.Amber))
        if (onlySuspicious && suspiciousCount == 0) add(Line("  Şüpheli bulgu yok (şimdilik)", color = Cd.Green))

        if (!onlySuspicious) {
            if (d.counters.isNotEmpty()) {
                add(Line("— PAKET SAYAÇLARI —"))
                d.counters.forEach { (k, v) -> add(Line(k, v)) }
                val completeEapol = d.counters["Complete EAPOL"]?.toIntOrNull() ?: 0
                if (completeEapol > 0) MarauderExplain.pmkid.forEach { add(Line("  $it")) }
            }
            if (d.apList.isNotEmpty()) {
                add(Line("— AĞ LİSTESİ (dokun: işlemler) —"))
                d.apList.forEach { e -> add(Line("[${e.index}] ${e.ssid}", "CH${e.channel} ${e.rssi}") { onAp(e.index) }) }
            }
            if (d.networks.isNotEmpty()) {
                add(Line("— DUYULAN AĞLAR: ${d.networks.size} —"))
                d.networks.values.sortedByDescending { it.rssi }.forEach {
                    add(Line(if (it.hidden) "(gizli) ${it.bssid}" else it.ssid, "CH${it.channel} ${it.rssi}"))
                }
                if (d.apList.isEmpty()) add(Line("Ağ listesi'ni getir (bağlanmak için)", "list -a") { send(MarauderRequests.simple(MarauderTool.LIST_AP)) })
            }
            if (d.channelUse.isNotEmpty()) {
                add(Line("— KANAL KULLANIMI —"))
                d.channelUse.forEach { (ch, n) -> add(Line("Kanal $ch", "${"▮".repeat(n.coerceAtMost(12))} $n")) }
            }
            d.channel?.let { add(Line("Kartın dinlediği kanal", "$it")) }
            if (d.clients.isNotEmpty()) {
                add(Line("— BAĞLI CİHAZLAR: ${d.clients.size} —"))
                d.clients.forEach { (station, bssid) ->
                    add(Line(station, d.networks[bssid]?.ssid?.ifEmpty { null } ?: bssid))
                }
            }
            if (d.clientList.isNotEmpty()) {
                add(Line("— CİHAZ LİSTESİ —"))
                d.clientList.forEach { (ap2, stations) ->
                    add(Line(ap2, "${stations.size}"))
                    stations.forEach { add(Line("  $it")) }
                }
            }
            if (d.probes.isNotEmpty()) {
                add(Line("— ARANAN AĞLAR —"))
                d.probes.values.sortedByDescending { it.count }.forEach {
                    add(Line(it.ssid.ifEmpty { "(adsız arama)" }, "${it.count}× · ${it.clients.size} cihaz"))
                }
            }
            if (d.listEntries.isNotEmpty()) {
                add(Line("— KARTTAKİ LİSTE —"))
                d.listEntries.forEach { add(Line("[${it.index}] ${it.text}")) }
            }
            d.join?.let { add(Line(it)) }
            if (d.hosts.isNotEmpty()) {
                add(Line("— AĞDA BULUNAN: ${d.hosts.size} —"))
                d.hosts.forEach { add(Line(it)) }
                if (d.hostList.isEmpty()) add(Line("IP listesini getir (port taraması için)", "list -i") { send(MarauderRequests.simple(MarauderTool.LIST_IP)) })
            }
            if (d.hostList.isNotEmpty()) {
                add(Line("— IP LİSTESİ (dokun: port tara) —"))
                d.hostList.sortedBy { it.index }.forEach { h -> add(Line("[${h.index}] ${h.ip}", "portscan") { onPortScan(h.index, h.ip) }) }
            }
            d.openPorts.forEach { add(Line("Açık port: ${it.ip}", "${it.port}")) }
            d.portProgress?.let { add(Line("Taranıyor: ${it.ip}", "port ${it.port}")) }
            d.csi?.let {
                add(Line("— HAREKET ALGILAMA (${it.ap}) —"))
                add(Line("Durum: ${it.state}", "ayar %${it.calibration}"))
                add(Line("Hareket skoru", "${it.motion} · güven ${it.reliability}"))
            }
            if (d.info.isNotEmpty()) {
                add(Line("— KART —"))
                d.info.forEach { (k, v) -> add(Line(k, v)) }
            }
        }
        if (!hasAnyData) add(Line("Henüz veri yok: ARAÇLAR'dan bir tarama başlatın", color = Cd.TextDim))
        else add(Line("Sonuçları temizle", "", color = Cd.Cyan) { onClear() })
    }
}

/**
 * Laboratuvar kapsamı: yetkilendirilmiş ağlar, kayıtlı cihazlar, denetim kaydı. Buradaki kayıt
 * bir sahiplik kanıtı değildir — yalnız JOIN/PORT_SCAN'in hangi hedeflere gönderildiğini sınırlar
 * ve izlenebilir kılar. Deauth/Evil Twin/MITM gönderimi burada da yoktur.
 */
private fun scopeLines(
    networks: List<com.komuta.merkezi.data.labscope.ScopeNetwork>,
    devices: List<com.komuta.merkezi.data.labscope.LabDevice>,
    audit: List<com.komuta.merkezi.data.labscope.AuditEntry>,
    onRemoveNetwork: (String) -> Unit,
    onRemoveDevice: (String) -> Unit,
    onAddNetwork: () -> Unit,
    onAddDevice: () -> Unit,
    onClearAudit: () -> Unit,
): List<Line> = buildList {
    add(Line("— YETKİLENDİRİLMİŞ AĞLAR (dokun: sil) —"))
    if (networks.isEmpty()) add(Line("Henüz ağ yok: JOIN ve PORT_SCAN hiçbir hedefe gönderilmez"))
    networks.forEach { n ->
        add(Line(n.label.ifBlank { n.ssid } + " · " + n.ssid, n.cidr ?: "yalnız JOIN") { onRemoveNetwork(n.id) })
    }
    add(Line("+ Yeni yetkilendirilmiş ağ ekle", "") { onAddNetwork() })

    add(Line("— LABORATUVAR CİHAZLARI (dokun: sil) —"))
    if (devices.isEmpty()) add(Line("Henüz cihaz yok (yalnız kayıt/iz amaçlı, kapsamı etkilemez)"))
    devices.forEach { d -> add(Line(d.label.ifBlank { d.mac }, d.mac) { onRemoveDevice(d.id) }) }
    add(Line("+ Yeni laboratuvar cihazı ekle", "") { onAddDevice() })

    add(Line("— DENETİM KAYDI: ${audit.size} —"))
    if (audit.isEmpty()) add(Line("Henüz komut gönderilmedi"))
    audit.take(40).forEach { a ->
        add(Line("[#${a.sessionId}] ${a.tool}" + (a.target?.let { " → $it" } ?: ""), a.result.label))
    }
    if (audit.isNotEmpty()) add(Line("Denetim kaydını temizle", "") { onClearAudit() })
}
