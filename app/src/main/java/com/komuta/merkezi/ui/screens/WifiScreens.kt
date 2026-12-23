package com.komuta.merkezi.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.data.hardware.WifiNetwork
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
import java.util.Locale

private val TR = Locale("tr", "TR")

@Composable
fun rememberPermission(check: () -> Boolean): Boolean {
    val deck = LocalDeck.current
    val tick by deck.permissionTick.collectAsState()
    return remember(tick) { check() }
}

@Composable
fun PermissionNotice(text: String) {
    val deck = LocalDeck.current
    Notice(
        "İZİN GEREKLİ: $text\nOK tuşuna basarak izin ver",
        Cd.Red,
        Modifier.clickable(remember { MutableInteractionSource() }, null) { deck.permissionRequester?.invoke() },
    )
}

@Composable
fun WifiMenuScreen() {
    val deck = LocalDeck.current
    var selected by remember { mutableIntStateOf(0) }
    val items = listOf(
        MenuEntry("Keşif Araçları"),
        MenuEntry("Saldırı Araçları"),
        MenuEntry("Kanal Analizi"),
        MenuEntry("Flipper WiFi Kayıtları"),
        MenuEntry("WiFi Geliştirme Kartı"),
        MenuEntry("Marauder (Devboard)"),
        MenuEntry("Ağ Güvenlik Kontrolü"),
        MenuEntry("Ana Menü"),
    )
    fun activate(i: Int) = when (i) {
        0 -> deck.navigate(DeckScreen.WifiScan)
        1 -> deck.navigate(DeckScreen.WifiAttacks)
        2 -> deck.navigate(DeckScreen.WifiChannels)
        3 -> deck.navigate(DeckScreen.FlipperWifiFiles)
        4 -> deck.navigate(DeckScreen.Devboard)
        5 -> deck.navigate(DeckScreen.Marauder)
        6 -> deck.navigate(DeckScreen.NetGuard)
        else -> deck.home()
    }
    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, items.size)
            DeckKey.Ok, DeckKey.Enter -> activate(selected)
            else -> {}
        }
    }
    Column(Modifier.fillMaxSize().padding(8.dp)) {
        ScreenHeader("WiFi", "${selected + 1}/${items.size}")
        MenuList(items, selected, Modifier.weight(1f), { selected = it }, ::activate)
        KeyHint("Keşif çalışır; saldırı araçları ayrı menüde, durumuyla listelenir")
    }
}

private fun signalFraction(rssi: Int) = ((rssi + 100) / 60f).coerceIn(0.05f, 1f)

private fun signalColor(rssi: Int) = when {
    rssi >= -60 -> Cd.Green
    rssi >= -75 -> Cd.Amber
    else -> Cd.Red
}

@Composable
fun WifiScanScreen() {
    val deck = LocalDeck.current
    val c = LocalContainer.current
    val state by c.wifi.state.collectAsState()
    val granted = rememberPermission { c.permissions.wifiGranted }
    val focus by deck.keyboardFocus.collectAsState()
    var selected by remember { mutableIntStateOf(0) }
    var filter by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    DisposableEffect(granted) {
        if (granted) {
            c.wifi.start()
            c.wifi.scan()
        }
        onDispose { c.wifi.stop(); deck.setKeyboardFocus(false) }
    }

    val shown = remember(state.networks, filter) {
        state.networks.filter { filter.isBlank() || it.ssid.lowercase(TR).contains(filter.lowercase(TR)) }
    }
    LaunchedEffect(selected, shown.size) { if (shown.isNotEmpty()) listState.animateScrollToItem(selected.coerceIn(0, shown.size - 1)) }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, shown.size)
            DeckKey.Ok -> if (granted) c.wifi.scan() else deck.permissionRequester?.invoke()
            DeckKey.Enter -> deck.setKeyboardFocus(false)
            DeckKey.Backspace -> if (filter.isNotEmpty()) filter = filter.dropLast(1)
            is DeckKey.Text -> {
                deck.setKeyboardFocus(true)
                filter += key.value
                selected = 0
            }
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("WiFi TARAMA", if (state.scanning) "TARANIYOR…" else "${shown.size} AĞ")
        Row(
            Modifier.fillMaxWidth().border(0.8.dp, if (focus) Cd.Amber else Cd.Cyan.copy(alpha = 0.4f)).padding(horizontal = 6.dp, vertical = 3.dp)
                .clickable(remember { MutableInteractionSource() }, null) { deck.setKeyboardFocus(true) },
        ) {
            Text("FİLTRE: ", style = hudText(10, Cd.TextDim, mono = true))
            Text(filter + if (focus) "▌" else "", style = hudText(11, Cd.Amber, mono = true))
            if (filter.isEmpty() && !focus) Text("(yazmak için dokun)", style = hudText(9, Cd.TextDim, mono = true))
        }
        if (!granted) PermissionNotice("WiFi taraması için TAM konum / yakındaki cihazlar")
        state.message?.let { Notice(it, Cd.Amber) }
        if (granted && shown.isEmpty() && !state.scanning && state.message == null) {
            Text("Ağ bulunamadı. OK ile yeniden tara.", style = hudText(11, Cd.TextDim))
        }
        LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            itemsIndexed(shown) { i, n ->
                NetworkRow(n, i == selected) { selected = i }
            }
        }
        shown.getOrNull(selected)?.let { n ->
            MonoLine("BSSID ${n.bssid}", Cd.Cyan, 8)
            MonoLine("${n.frequencyMhz}MHz  GENİŞLİK ${n.widthMhz?.let { "${it}MHz" } ?: "—"}  ${n.capabilities.take(26)}", Cd.TextDim, 8)
        }
        KeyHint("↑↓ seç · OK yeniden tara · yazarak filtrele")
    }
}

@Composable
private fun NetworkRow(n: WifiNetwork, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (selected) Cd.Amber.copy(alpha = 0.14f) else Color(0xFF0B1A24), RoundedCornerShape(3.dp))
            .border(if (selected) 1.dp else 0.5.dp, if (selected) Cd.Amber else Cd.Cyan.copy(alpha = 0.25f), RoundedCornerShape(3.dp))
            .clickable(remember { MutableInteractionSource() }, null) { onClick() }
            .padding(horizontal = 6.dp, vertical = 3.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(n.ssid, style = hudText(12, Cd.Text, FontWeight.SemiBold), maxLines = 1, modifier = Modifier.weight(1f))
            Text("${n.rssi} dBm", style = hudText(10, signalColor(n.rssi), mono = true))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MonoLine("CH${n.channel} ${n.band} ${n.security}", if (n.security == "AÇIK" || n.security == "WEP") Cd.Red else Cd.TextDim, 8)
            Row(Modifier.weight(1f).height(4.dp).background(Color(0xFF0F1A22))) {
                Row(Modifier.fillMaxWidth(signalFraction(n.rssi)).height(4.dp).background(signalColor(n.rssi))) {}
            }
        }
    }
}

@Composable
fun WifiChannelsScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val state by c.wifi.state.collectAsState()
    val granted = rememberPermission { c.permissions.wifiGranted }

    DisposableEffect(granted) {
        if (granted) { c.wifi.start(); c.wifi.scan() }
        onDispose { c.wifi.stop() }
    }
    OnDeckKey { key -> if (key == DeckKey.Ok) { if (granted) c.wifi.scan() else deck.permissionRequester?.invoke() } }

    val nets = state.networks
    val ch24 = (1..13).map { ch -> nets.filter { it.channel == ch && it.band == "2.4 GHz" } }
    val load = (1..13).map { ch ->
        nets.filter { it.band == "2.4 GHz" && kotlin.math.abs(it.channel - ch) <= 2 }.sumOf { (it.rssi + 100).coerceAtLeast(0) }
    }
    val best = listOf(1, 6, 11).minByOrNull { load[it - 1] }
    val n5 = nets.count { it.band == "5 GHz" }
    val n6 = nets.count { it.band == "6 GHz" }
    val open = nets.count { it.security == "AÇIK" || it.security == "WEP" }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("KANAL ANALİZİ", if (state.scanning) "TARANIYOR…" else "${nets.size} AĞ")
        if (!granted) PermissionNotice("WiFi taraması için TAM konum / yakındaki cihazlar")
        if (nets.isEmpty()) {
            Text("Veri yok — OK ile tara", style = hudText(11, Cd.TextDim))
        } else {
            Canvas(Modifier.fillMaxWidth().height(86.dp).border(0.8.dp, Cd.Cyan.copy(alpha = 0.3f))) {
                val maxCount = (ch24.maxOf { it.size }).coerceAtLeast(1)
                val bw = size.width / 13f
                for (i in 0 until 13) {
                    val h = size.height * 0.9f * ch24[i].size / maxCount
                    val color = if (best == i + 1) Cd.Green else Cd.Amber
                    drawRect(Brush.verticalGradient(listOf(color, color.copy(alpha = 0.2f))), Offset(i * bw + 3f, size.height - h), Size(bw - 6f, h))
                }
            }
            Row(Modifier.fillMaxWidth()) {
                for (i in 1..13) Text("$i", style = hudText(8, if (best == i) Cd.Green else Cd.TextDim, mono = true), modifier = Modifier.weight(1f))
            }
            MonoLine("2.4 GHz: ${ch24.sumOf { it.size }} ağ  ·  5 GHz: $n5  ·  6 GHz: $n6", Cd.Cyan, 9)
            MonoLine("ÖNERİLEN KANAL (2.4 GHz): ${best ?: "—"}", Cd.Green, 10)
            MonoLine("Korumasız / WEP ağ: $open", if (open > 0) Cd.Red else Cd.Green, 9)
            val busiest = ch24.indices.maxByOrNull { ch24[it].size }
            if (busiest != null && ch24[busiest].isNotEmpty()) MonoLine("EN KALABALIK: KANAL ${busiest + 1} (${ch24[busiest].size} ağ)", Cd.Amber, 9)
        }
        KeyHint("OK yeniden tara · < geri", Modifier.width(300.dp))
    }
}

/** AION Z Pro'daki "WiFi Saldırı Araçları" menüsünün her öğesi. */
private data class AttackTool(
    val title: String,
    val location: String,
    val about: String,
    val defense: String?,
    val defenseScreen: DeckScreen?,
    /** Videodaki alt menü (yalnız açıklayıcı ekran + DEMO; gerçek işlev yok). */
    val submenu: DeckScreen? = null,
)

private val attackTools = listOf(
    AttackTool(
        "Bağlantı Kesme",
        "WiFi ▸ Saldırı Araçları ▸ Bağlantı Kesme",
        "Orijinalde 4 alt mod vardı: Standart Bağlantı Kesme, Bağlantı Engelleme, Kanal Manipülasyonu, " +
            "İleri Bağlantı Engelleme. Hepsi seçilen ağdaki cihazları deauth/disassociation çerçeveleriyle ağdan düşürür.",
        "Marauder ▸ ARAÇLAR ▸ \"Bağlantı kesme sinyali algıla\" — kendi ağınızdaki deauth çerçevelerini sayar ve uyarır.",
        DeckScreen.Marauder,
        submenu = DeckScreen.WifiDeauth,
    ),
    AttackTool(
        "Toplu Ağ Yayını",
        "WiFi ▸ Saldırı Araçları ▸ Toplu Ağ Yayını",
        "Sahte isimlerle çok sayıda erişim noktası yayını (beacon flood) üreterek tarayıcıları doldururdu.",
        "Marauder ▸ ARAÇLAR ▸ \"Ağ yayınlarını dinle\" — beacon sayısındaki anormal artışı SONUÇ sekmesinde gösterir.",
        DeckScreen.Marauder,
    ),
    AttackTool(
        "Talep Spam",
        "WiFi ▸ Saldırı Araçları ▸ Talep Spam",
        "Sahte probe request çerçeveleri göndererek karşı tarafın günlüklerini ve listelerini doldururdu.",
        "Marauder ▸ ARAÇLAR ▸ \"Aranan ağları dinle\" — probe trafiğini pasif olarak kaydeder, saldırı üretmez.",
        DeckScreen.Marauder,
    ),
    AttackTool(
        "Aranan Ağları Yayınla",
        "WiFi ▸ Saldırı Araçları ▸ Aranan Ağları Yayınla",
        "Cihazların aradığı kayıtlı ağ adlarını (karma/Pineapple tekniği) geri yayınlayarak kandırırdı.",
        "Marauder ▸ ARAÇLAR ▸ \"Pineapple cihazı algıla\" — bu tekniğin belirtilerini tarar.",
        DeckScreen.Marauder,
    ),
    AttackTool(
        "Sahte İkiz",
        "WiFi ▸ Saldırı Araçları ▸ Sahte İkiz (Başlat / Ayarlar / Durum / Kimlikleri Temizle)",
        "Hedef ağın birebir aynı adıyla sahte bir erişim noktası açıp kullanıcıların şifresini yakalardı.",
        "Marauder ▸ ARAÇLAR ▸ \"Sahte ikiz belirtisi algıla\" — tek cihazdan çok ağ adı yayınını tespit eder.",
        DeckScreen.Marauder,
        submenu = DeckScreen.WifiTwin,
    ),
    AttackTool(
        "MITM Sınama",
        "WiFi ▸ Saldırı Araçları ▸ MITM Sınama",
        "ARP sahteciliğiyle araya girip trafiği dinler ya da değiştirirdi.",
        "Ağ Güvenlik Kontrolü — ağ geçidi/DNS değişimini ve aynı adlı açık ağları denetler (ARP'ı göremez).",
        DeckScreen.NetGuard,
    ),
)

/**
 * Orijinal AION Z Pro'daki WiFi saldırı menüsü: hiçbir öğe gizlenmedi, kaldırılmadı.
 * Üçüncü taraf cihazlara zarar veren/yetkisiz müdahale eden kod bilinçli olarak yazılmadı;
 * bunun yerine karşılığındaki gerçek algılama aracına yönlendirilir. Tek kaydırılabilir kart
 * listesi: küçük ekranda da hiçbir öğe (özellikle algılama düğmesi) görünür alanın dışında kalmaz.
 */
@Composable
fun WifiAttackToolsScreen() {
    val deck = LocalDeck.current
    var selected by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, attackTools.size)
            DeckKey.Ok, DeckKey.Enter -> attackTools[selected].let { t -> (t.submenu ?: t.defenseScreen)?.let(deck::navigate) }
            else -> {}
        }
    }
    LaunchedEffect(selected) { listState.animateScrollToItem(selected) }
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ScreenHeader("SALDIRI", "${selected + 1}/${attackTools.size}")
        Notice("Saldırı menüsü kaldırılmadı: her öğe adıyla, durumuyla ve algılama karşılığıyla aşağıda.", Cd.Red)
        LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(attackTools) { i, tool ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0B1A24), RoundedCornerShape(4.dp))
                        .border(if (i == selected) 1.2.dp else 0.8.dp, if (i == selected) Cd.Amber else Cd.Cyan.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                        .clickable(remember { MutableInteractionSource() }, null) { selected = i }
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(tool.title, style = hudText(13, Cd.Amber, FontWeight.Bold))
                    MonoLine(tool.location, Cd.TextDim, 9)
                    Text(tool.about, style = hudText(11, Cd.Text))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(8.dp).background(Cd.Red, androidx.compose.foundation.shape.CircleShape))
                        Text("UYGULANMADI — bilinçli karar", style = hudText(10, Cd.Red, FontWeight.SemiBold), modifier = Modifier.weight(1f))
                        if (tool.submenu != null) {
                            Text(
                                "ALT MENÜ ▸ DEMO",
                                style = hudText(10, Cd.Cyan, FontWeight.SemiBold),
                                modifier = Modifier
                                    .border(0.8.dp, Cd.Cyan.copy(alpha = 0.6f), RoundedCornerShape(3.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                    .clickable(remember { MutableInteractionSource() }, null) {
                                        selected = i
                                        deck.navigate(tool.submenu)
                                    },
                            )
                        }
                    }
                    if (tool.defense != null) {
                        Text(
                            tool.defense,
                            style = hudText(11, Cd.Green),
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Cd.Green.copy(alpha = 0.10f), RoundedCornerShape(3.dp))
                                .border(0.8.dp, Cd.Green.copy(alpha = 0.5f), RoundedCornerShape(3.dp))
                                .padding(6.dp)
                                .clickable(remember { MutableInteractionSource() }, null) {
                                    selected = i
                                    tool.defenseScreen?.let(deck::navigate)
                                },
                        )
                    } else {
                        MonoLine("Savunma karşılığı henüz uygulanmadı", Cd.TextDim, 10)
                    }
                }
            }
        }
        KeyHint("↑↓ seç · OK: alt menü (DEMO) / algılama aracı · < geri")
    }
}
