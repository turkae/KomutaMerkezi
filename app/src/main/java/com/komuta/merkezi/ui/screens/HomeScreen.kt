package com.komuta.merkezi.ui.screens

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Wifi
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.flipper.FlipperStatus
import com.komuta.merkezi.ui.components.cyberdeck.BarMeter
import com.komuta.merkezi.ui.components.cyberdeck.FlipperMark
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.MonoLine
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.components.cyberdeck.moveSelection
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class HomeItem(val label: String, val icon: ImageVector, val target: DeckScreen?)

private val homeItems = listOf(
    HomeItem("Saat", Icons.Filled.AccessTime, DeckScreen.Clock),
    HomeItem("WiFi", Icons.Filled.Wifi, DeckScreen.WifiMenu),
    HomeItem("Bluetooth", Icons.Filled.Bluetooth, DeckScreen.Bluetooth),
    HomeItem("Flipper", FlipperMark, DeckScreen.FlipperHub),
    HomeItem("Kızılötesi", Icons.Filled.Sensors, DeckScreen.Infrared),
    HomeItem("RFID", Icons.Filled.Nfc, DeckScreen.Rfid),
    HomeItem("Oyunlar", Icons.Filled.SportsEsports, DeckScreen.Games),
    HomeItem("Fener", Icons.Filled.FlashlightOn, DeckScreen.Torch),
    HomeItem("Not", Icons.Filled.EditNote, DeckScreen.Notepad),
    HomeItem("Hesap", Icons.Filled.Calculate, DeckScreen.Calculator),
    HomeItem("Uygulama", Icons.Filled.Apps, DeckScreen.Apps),
    HomeItem("Terminal", Icons.Filled.Terminal, DeckScreen.Terminal),
    HomeItem("Hata", Icons.Filled.BugReport, DeckScreen.Errors),
    HomeItem("Sistem", Icons.Filled.Settings, DeckScreen.SystemMenu),
    HomeItem("Y. Başlat", Icons.Filled.PowerSettingsNew, null),
)

/** Ana menü ızgarası (5x3): yalnız genel araçlar; Flipper'a dair her şey Flipper karosunun içindedir. */
@Composable
fun HomeScreen() {
    val deck = LocalDeck.current
    val c = LocalContainer.current
    val feedback = LocalFeedback.current
    val stats by deck.stats.collectAsState()
    val flipper by c.flipper.connection.collectAsState()
    val src = remember { MutableInteractionSource() }

    fun activate(i: Int) {
        deck.homeIndex = i
        val item = homeItems[i]
        if (item.target == null) deck.reboot() else deck.navigate(item.target)
    }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up -> deck.homeIndex = (deck.homeIndex - 5 + homeItems.size) % homeItems.size
            DeckKey.Down -> deck.homeIndex = (deck.homeIndex + 5) % homeItems.size
            DeckKey.Left, DeckKey.Right -> deck.homeIndex = moveSelection(key, deck.homeIndex, homeItems.size)
            DeckKey.Ok, DeckKey.Enter -> activate(deck.homeIndex)
            else -> {}
        }
    }

    val themeIdx by c.settings.deckTheme.collectAsState()
    val th = DeckTheme.of(themeIdx)
    val now by produceState(Date()) { while (true) { value = Date(); delay(1000) } }
    val trLoc = Locale("tr", "TR")
    val clock = SimpleDateFormat("HH:mm", trLoc).format(now)
    val dateTxt = SimpleDateFormat("d MMM EEE", trLoc).format(now).uppercase(trLoc)
    Box(Modifier.fillMaxSize()) {
    ThemeWallpaper(th, Modifier.fillMaxSize())
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth().background(if (th.plain) Color(0xFF0E2A33) else Color(0xCC050B10)).let { m -> if (th.plain) m else m.border(0.8.dp, th.accent.copy(alpha = 0.5f)) }.padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(clock, style = hudText(15, th.accent, FontWeight.Black, glow = 1f, mono = true))
            Text(dateTxt, style = hudText(9, th.accent2, FontWeight.SemiBold, mono = true), maxLines = 1)
            val ssid = stats?.wifiSsid
            val wifiText = when {
                stats?.wifiRssi != null -> "WiFi: ${ssid ?: "BAĞLI"} ${stats?.wifiRssi}dBm"
                else -> "WiFi: BAĞLI DEĞİL"
            }
            Text(wifiText, style = hudText(9, Cd.Text, FontWeight.SemiBold), maxLines = 1)
            Text("PİL ${stats?.let { "%${it.batteryPercent}" } ?: "—"}", style = hudText(10, Cd.Cyan, mono = true))
        }
        for (row in 0 until 3) {
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for (col in 0 until 5) {
                    val i = row * 5 + col
                    val item = homeItems[i]
                    val sel = deck.homeIndex == i
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .background(if (sel) th.accent2.copy(alpha = 0.18f) else if (th.plain) Color(0xFF07131B) else Color(0xCC050B10))
                            .border(if (sel) 1.6.dp else 1.dp, if (sel) th.accent2 else th.accent.copy(alpha = 0.75f))
                            .clickable(src, null) { feedback.dial(); activate(i) }
                            .padding(2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(item.icon, null, tint = Cd.Amber, modifier = Modifier.size(if (item.target == DeckScreen.FlipperHub) 26.dp else 22.dp))
                        // Flipper karosunda bağlantı durumu: yeşil nokta = bağlı
                        val linked = item.target == DeckScreen.FlipperHub && flipper.status == FlipperStatus.READY
                        Text(if (linked) "Flipper ●" else item.label, style = hudText(9, if (linked) Cd.Green else Cd.Text), textAlign = TextAlign.Center, maxLines = 1)
                    }
                }
            }
        }
        KeyHint("${deck.homeIndex + 1}/${homeItems.size}  ·  ▲▼◀▶ seç  ·  OK aç  ·  TEMA: ${th.label}")
    }
    }
}

/** Saat / Sistem: canlı tarih-saat, işlemci/RAM/pil ve bildirimler. */
@Composable
fun ClockScreen() {
    val deck = LocalDeck.current
    val c = LocalContainer.current
    val stats by deck.stats.collectAsState()
    val now by produceState(Date()) { while (true) { value = Date(); delay(250) } }
    val tr = Locale("tr", "TR")
    val hm = SimpleDateFormat("HH:mm", tr).format(now)
    val ss = SimpleDateFormat("ss", tr).format(now)
    val date = SimpleDateFormat("d MMMM EEEE", tr).format(now).uppercase(tr)

    val th = DeckTheme.of(c.settings.deckTheme.collectAsState().value)
    Box(Modifier.fillMaxSize()) {
    ThemeWallpaper(th, Modifier.fillMaxSize(), dim = 0.45f)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("SAAT / SİSTEM  ·  ${th.label}", stats?.let { "%${it.batteryPercent}" })
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.Center) {
            Text(hm, style = hudText(44, if (th.plain) Cd.Amber else th.accent, FontWeight.Black, glow = 1f, mono = true))
            Text(":$ss", style = hudText(18, Cd.Amber2dim, FontWeight.Bold, mono = true), modifier = Modifier.padding(bottom = 8.dp))
        }
        Text(date, style = hudText(12, if (th.plain) Cd.Cyan else th.accent2, FontWeight.SemiBold), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        val s = stats
        Column(
            Modifier.fillMaxWidth().border(0.8.dp, Cd.Cyan.copy(alpha = 0.4f)).padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            MonoLine("ANDROID  ${android.os.Build.MODEL}  (SDK ${android.os.Build.VERSION.SDK_INT})", Cd.Text, 9)
            MonoLine("UYG. CPU %${"%.0f".format(s?.appCpuPercent ?: 0f)}  ·  ${s?.cores ?: 0} ÇEKİRDEK", Cd.Cyan, 9)
            BarMeter((s?.appCpuPercent ?: 0f) / 100f, Cd.Cyan, Modifier.fillMaxWidth())
            MonoLine("RAM ${s?.ramUsedMb ?: 0}/${s?.ramTotalMb ?: 0} MB (%${s?.ramUsedPercent ?: 0})", Cd.Amber, 9)
            BarMeter((s?.ramUsedPercent ?: 0) / 100f, Cd.Amber, Modifier.fillMaxWidth())
            MonoLine("PİL %${s?.batteryPercent ?: 0} ${if (s?.charging == true) "ŞARJ" else ""}  ${"%.1f".format(s?.batteryTempC ?: 0f)}°C  ${"%.2f".format(s?.batteryVoltageV ?: 0f)}V", Cd.Text, 9)
        }
        NotificationBox()
    }
    }
}

/** Videodaki "Bildirim yok" kutusu: telefonun gerçek bildirimleri (izin verildiyse). Dokununca filtreler. */
@Composable
private fun NotificationBox() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val items by com.komuta.merkezi.data.notify.NotificationStore.items.collectAsState()
    val hidden by c.settings.notifyHidden.collectAsState()
    val ongoing by c.settings.notifyOngoing.collectAsState()
    val content by c.settings.notifyContent.collectAsState()
    val granted by produceState(com.komuta.merkezi.data.notify.NotificationStore.accessGranted(context)) {
        while (true) { delay(1500); value = com.komuta.merkezi.data.notify.NotificationStore.accessGranted(context) }
    }
    val shown = com.komuta.merkezi.data.notify.NotificationStore.visible(items, hidden, ongoing)
    Column(
        Modifier.fillMaxWidth().border(0.8.dp, Cd.Cyan.copy(alpha = 0.4f))
            .clickable { deck.navigate(DeckScreen.NotifyFilters) }.padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        when {
            !granted -> MonoLine("BİLDİRİM ERİŞİMİ KAPALI · dokun: aç", Cd.TextDim, 9)
            shown.isEmpty() -> MonoLine("Bildirim yok", Cd.TextDim, 9)
            else -> {
                shown.take(3).forEach { n ->
                    MonoLine(if (content) "${n.appName}: ${n.title} ${n.text}".take(60) else "${n.appName} · yeni bildirim", Cd.Text, 9)
                }
                if (shown.size > 3) MonoLine("+${shown.size - 3} bildirim daha", Cd.TextDim, 9)
            }
        }
    }
}

private val Cd.Amber2dim: Color get() = Color(0xFFB36B00)
