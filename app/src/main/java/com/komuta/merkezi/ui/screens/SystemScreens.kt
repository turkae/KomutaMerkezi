package com.komuta.merkezi.ui.screens

import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.clickable
import com.komuta.merkezi.ui.components.cyberdeck.motionFloat
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.data.hardware.hexDumpLines
import com.komuta.merkezi.data.log.LogLevel
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.flipper.FlipperStatus
import com.komuta.merkezi.ui.components.cyberdeck.BarMeter
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.MenuEntry
import com.komuta.merkezi.ui.components.cyberdeck.MenuList
import com.komuta.merkezi.ui.components.cyberdeck.MonoLine
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.components.cyberdeck.moveSelection
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText

@Composable
fun SystemMenuScreen() {
    val deck = LocalDeck.current
    var selected by remember { mutableIntStateOf(0) }
    val items = listOf(
        MenuEntry("Ayarlar"),
        MenuEntry("Terminal"),
        MenuEntry("Cihaz İnceleme"),
        MenuEntry("Parmak İzi · Şifre"),
        MenuEntry("İzin Yöneticisi"),
        MenuEntry("Hata Raporu"),
        MenuEntry("Yeniden Başlat"),
        MenuEntry("Güç Kapat"),
        MenuEntry("Kasayı Kilitle / Kapat"),
        MenuEntry("Ana Menü"),
    )
    fun activate(i: Int) = when (i) {
        0 -> deck.navigate(DeckScreen.Settings)
        1 -> deck.navigate(DeckScreen.Terminal)
        2 -> deck.navigate(DeckScreen.Inspect)
        3 -> deck.navigate(DeckScreen.Security)
        4 -> deck.showPermissions()
        5 -> deck.navigate(DeckScreen.Errors)
        6 -> deck.reboot()
        7 -> deck.shutdown()
        8 -> deck.lockCase()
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
        ScreenHeader("SİSTEM", "${selected + 1}/${items.size}")
        MenuList(items, selected, Modifier.weight(1f), { selected = it }, ::activate)
        KeyHint("↑↓ seç · OK aç")
    }
}

@Composable
fun SettingsScreen() {
    val c = LocalContainer.current
    val feedback = LocalFeedback.current
    val deck = LocalDeck.current
    val soundOn by c.settings.soundOn.collectAsState()
    val volume by c.settings.volume.collectAsState()
    val hapticOn by c.settings.hapticOn.collectAsState()
    val brightness by c.settings.brightness.collectAsState()
    val glow by c.settings.ledGlow.collectAsState()
    val lightMode by c.settings.lightMode.collectAsState()
    val scan by c.settings.scanlines.collectAsState()
    val reduceMotion by c.settings.reduceMotion.collectAsState()
    var selected by remember { mutableIntStateOf(0) }

    // İlk dört satır ve "Geri" videodaki AYARLAR menüsüyle aynı sırada; aradakiler uygulamanın ek ayarları.
    fun open(screen: DeckScreen): (DeckKey) -> Unit = { k -> if (k == DeckKey.Ok || k == DeckKey.Enter) deck.navigate(screen) }
    fun toggle(action: () -> Unit): (DeckKey) -> Unit = { _ -> action(); feedback.toggle() }
    fun dial(action: (Int) -> Unit): (DeckKey) -> Unit = { k -> action(if (k == DeckKey.Left) -10 else 10); feedback.dial() }
    val rows = listOf(
        SettingItem("WiFi UNUT", ">", null, open(DeckScreen.WifiForget)),
        SettingItem("SIFIRLA", ">", null, open(DeckScreen.ResetApp)),
        SettingItem("TUŞ SESİ", if (soundOn) "AÇIK" else "KAPALI", null, toggle { c.settings.setSoundOn(!soundOn) }),
        SettingItem("HAREKETİ AZALT", if (reduceMotion) "AÇIK" else "KAPALI", null, toggle { c.settings.setReduceMotion(!reduceMotion) }),
        SettingItem("SES SEVİYESİ", "%$volume", volume / 100f, dial { c.settings.setVolume(volume + it) }),
        SettingItem("TİTREŞİM", if (hapticOn) "AÇIK" else "KAPALI", null, toggle { c.settings.setHapticOn(!hapticOn) }),
        SettingItem("EKRAN PARLAKLIĞI", "%$brightness", brightness / 100f, dial { c.settings.setBrightness(brightness + it) }),
        SettingItem("KLAVYE / CİHAZ IŞIK PARLAKLIĞI", "%$glow", glow / 100f, dial { c.settings.setLedGlow(glow + it) }),
        SettingItem("IŞIK MODU", lightMode.label, null) { k -> c.settings.setLightMode(lightMode.next(if (k == DeckKey.Left) -1 else 1)); feedback.toggle() },
        SettingItem("TARAMA ÇİZGİLERİ", if (scan) "AÇIK" else "KAPALI", null, toggle { c.settings.setScanlines(!scan) }),
        SettingItem("PARMAK İZİ · ŞİFRE", "AÇ ▶", null, open(DeckScreen.Security)),
        SettingItem("İZİN YÖNETİCİSİ", "AÇ ▶", null) { k -> if (k == DeckKey.Ok || k == DeckKey.Enter) deck.showPermissions() },
        SettingItem("GERİ", "", null) { k -> if (k == DeckKey.Ok || k == DeckKey.Enter) deck.back() },
    )

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, rows.size)
            DeckKey.Left, DeckKey.Right, DeckKey.Ok, DeckKey.Enter -> rows[selected].action(key)
            else -> {}
        }
    }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    androidx.compose.runtime.LaunchedEffect(selected) { listState.animateScrollToItem((selected - 2).coerceAtLeast(0)) }
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        ScreenHeader("AYARLAR", "${selected + 1}/${rows.size}")
        androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            items(rows.size) { i ->
                val row = rows[i]
                val sel = i == selected
                Column(
                    Modifier.fillMaxWidth()
                        .border(if (sel) 1.2.dp else 0.6.dp, if (sel) Cd.Amber else Cd.Cyan.copy(alpha = 0.3f))
                        .clickable { selected = i; row.action(DeckKey.Ok) }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(row.label, style = hudText(11, if (sel) Cd.Amber else Cd.Text, FontWeight.SemiBold))
                        Text(row.value, style = hudText(11, Cd.Cyan, mono = true))
                    }
                    row.fraction?.let { BarMeter(it, Cd.Amber, Modifier.fillMaxWidth().padding(top = 3.dp)) }
                }
            }
        }
        KeyHint("↑↓ seç · ◀▶ ayarla · OK değiştir")
    }
}

private class SettingItem(val label: String, val value: String, val fraction: Float?, val action: (DeckKey) -> Unit)

/** Gerçek komutlar çalıştıran terminal: giriş sırasında klavyeye otomatik yakınlaşır. */
@Composable
fun TerminalScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val focus by deck.keyboardFocus.collectAsState()
    val lines = remember { mutableStateListOf("KOMUTA TERMİNALİ — komutlar için 'yardim' yazın") }
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    DisposableEffect(Unit) {
        deck.setKeyboardFocus(true)
        onDispose { deck.setKeyboardFocus(false) }
    }
    LaunchedEffect(lines.size) { listState.animateScrollToItem((lines.size - 1).coerceAtLeast(0)) }

    fun run(raw: String) {
        val cmd = raw.trim().lowercase()
        lines += "> $raw"
        val stats = deck.stats.value
        val caps = c.capabilities.snapshot()
        val flipper = c.flipper.connection.value
        when {
            cmd.isEmpty() -> {}
            cmd == "yardim" -> lines += listOf(
                "durum  pil  ram  saat  bt  wifi  nfc  ir", "flipper  fener ac|kapat  temizle", "log  ana  kapat  yenidenbaslat",
            )
            cmd == "durum" -> lines += listOf(
                "${caps.model} · Android ${caps.androidVersion} (API ${caps.sdk})",
                "BLE:${caps.hasBle} NFC:${caps.hasNfc} IR:${caps.hasIr} FLAŞ:${caps.hasFlash}",
                "FLIPPER: ${flipper.status}",
            )
            cmd == "pil" -> lines += stats?.let { "pil ${it.batteryText} ${it.batteryTempC}°C ${it.batteryVoltageV}V ${if (it.charging) "şarjda" else ""}" } ?: "pil bilgisi henüz okunmadı"
            cmd == "ram" -> lines += stats?.let { "ram ${it.ramUsedMb}/${it.ramTotalMb} MB · uyg. cpu %${"%.0f".format(it.appCpuPercent)}" } ?: "bellek bilgisi henüz okunmadı"
            cmd == "saat" -> lines += java.text.SimpleDateFormat("d MMMM yyyy EEEE HH:mm:ss", java.util.Locale("tr")).format(java.util.Date())
            cmd == "bt" -> {
                val d = c.bleRadar.state.value.devices
                lines.addAll(if (d.isEmpty()) listOf("BLE radar boş (Bluetooth ekranında tarama başlatın)") else d.take(6).map { "${it.address} ${it.rssi}dBm ${it.name}" })
            }
            cmd == "wifi" -> {
                val n = c.wifi.state.value.networks
                lines.addAll(if (n.isEmpty()) listOf("WiFi sonucu yok (WiFi ekranında tarama yapın)") else n.take(6).map { "${it.rssi}dBm CH${it.channel} ${it.security} ${it.ssid}" })
            }
            cmd == "nfc" -> lines += c.nfc.state.value.tag?.let { "UID ${it.uid} (${it.type})" } ?: "Okunmuş kart yok"
            cmd == "ir" -> lines += if (c.infrared.available) "IR vericisi hazır" else "IR vericisi yok"
            cmd == "flipper" -> lines += c.flipper.info.value?.let { "${it.hardwareName} FW ${it.firmwareVersion} pil ${it.batteryPercent ?: "—"}" }
                ?: "BAĞLI DEĞİL - Flipper Zero Bekleniyor"
            cmd == "fener ac" -> { c.torch.apply(com.komuta.merkezi.data.hardware.TorchMode.ON); lines += "fener açıldı" }
            cmd == "fener kapat" -> { c.torch.off(); lines += "fener kapatıldı" }
            cmd == "log" -> lines += c.log.lines.value.takeLast(5).map { "${it.time} ${it.source} ${it.message}" }
            cmd == "temizle" -> lines.clear()
            cmd == "ana" -> deck.home()
            cmd == "kapat" -> deck.shutdown()
            cmd == "yenidenbaslat" -> deck.reboot()
            else -> { lines += "bilinmeyen komut: $cmd"; feedback.reject() }
        }
        while (lines.size > 120) lines.removeAt(0)
    }

    OnDeckKey { key ->
        when (key) {
            is DeckKey.Text -> { deck.setKeyboardFocus(true); input += key.value }
            DeckKey.Backspace -> input = input.dropLast(1)
            DeckKey.Enter -> { run(input); input = "" }
            DeckKey.Ok -> deck.setKeyboardFocus(true)
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        ScreenHeader("TERMİNAL", if (focus) "KLAVYE ODAKTA" else "ESC ile çıkıldı")
        LazyColumn(Modifier.weight(1f), state = listState) {
            items(lines) { MonoLine(it, if (it.startsWith(">")) Cd.Amber else Cd.Green, 9) }
        }
        Row(Modifier.fillMaxWidth().border(1.dp, if (focus) Cd.Amber else Cd.Cyan.copy(alpha = 0.4f)).padding(5.dp)) {
            Text("komuta@deck:~$ ", style = hudText(10, Cd.Cyan, mono = true))
            Text(input + if (focus) "▌" else "", style = hudText(10, Cd.Text, mono = true))
        }
    }
}

@Composable
fun InspectScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val flipper by c.flipper.connection.collectAsState()
    val ble by c.bleRadar.state.collectAsState()
    val wifiState by c.wifi.state.collectAsState()
    val nfcState by c.nfc.state.collectAsState()
    val tick by deck.permissionTick.collectAsState()
    var caps by remember { mutableStateOf(c.capabilities.snapshot()) }
    LaunchedEffect(tick) { while (true) { caps = c.capabilities.snapshot(); delay(1500) } }
    val stats by deck.stats.collectAsState()
    val torch by c.torch.state.collectAsState()

    val tr = android.os.Build.VERSION.RELEASE
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("CİHAZ İNCELEME", "ANDROID $tr · API ${caps.sdk}")
        MonoLine(caps.model.uppercase(), Cd.Amber, 10)
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                InspectRow("BLUETOOTH LE", if (!caps.hasBle) "YOK" else if (ble.scanning) "TARIYOR" else if (caps.bluetoothOn) "AÇIK" else "KAPALI",
                    if (!caps.hasBle) InspectLevel.Missing else if (ble.scanning) InspectLevel.Active else if (caps.bluetoothOn) InspectLevel.Ok else InspectLevel.Warn)
                InspectRow("NFC", if (!caps.hasNfc) "YOK" else if (nfcState.reading) "OKUYOR" else if (caps.nfcOn) "AÇIK" else "KAPALI",
                    if (!caps.hasNfc) InspectLevel.Missing else if (nfcState.reading) InspectLevel.Active else if (caps.nfcOn) InspectLevel.Ok else InspectLevel.Warn)
                InspectRow("WiFi", if (!caps.hasWifi) "YOK" else if (wifiState.scanning) "TARIYOR" else if (stats?.wifiRssi != null) "${stats?.wifiRssi} dBm" else if (caps.wifiOn) "BAĞLI DEĞİL" else "KAPALI",
                    if (!caps.hasWifi) InspectLevel.Missing else if (wifiState.scanning) InspectLevel.Active else if (stats?.wifiRssi != null) InspectLevel.Ok else InspectLevel.Warn)
                InspectRow("KIZILÖTESİ", if (caps.hasIr) "VERİCİ HAZIR" else "VERİCİ YOK", if (caps.hasIr) InspectLevel.Ok else InspectLevel.Missing)
                InspectRow("KAMERA FLAŞI", if (!caps.hasFlash) "YOK" else if (torch.lit) "YANIYOR" else "HAZIR",
                    if (!caps.hasFlash) InspectLevel.Missing else if (torch.lit) InspectLevel.Active else InspectLevel.Ok)
                InspectRow("KONUM SERVİSİ", if (caps.locationOn) "AÇIK" else "KAPALI", if (caps.locationOn) InspectLevel.Ok else InspectLevel.Warn)
                InspectRow("FLIPPER ZERO", when {
                    flipper.status == FlipperStatus.READY -> "BAĞLI"
                    flipper.status == FlipperStatus.ERROR -> "HATA"
                    flipper.status == FlipperStatus.BONDING || flipper.status == FlipperStatus.CONNECTING || flipper.status == FlipperStatus.DISCOVERING -> "BAĞLANIYOR"
                    else -> "BAĞLI DEĞİL"
                }, when (flipper.status) {
                    FlipperStatus.READY -> InspectLevel.Ok
                    FlipperStatus.ERROR -> InspectLevel.Missing
                    FlipperStatus.BONDING, FlipperStatus.CONNECTING, FlipperStatus.DISCOVERING -> InspectLevel.Active
                    else -> InspectLevel.Warn
                })
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                InspectRow("İZİN BLUETOOTH", if (c.permissions.bluetoothGranted) "VERİLDİ" else "EKSİK", if (c.permissions.bluetoothGranted) InspectLevel.Ok else InspectLevel.Missing)
                InspectRow("İZİN WiFi/KONUM", if (c.permissions.wifiGranted) "VERİLDİ" else "EKSİK", if (c.permissions.wifiGranted) InspectLevel.Ok else InspectLevel.Missing)
                val cpu = stats?.appCpuPercent ?: 0f
                val ram = stats?.ramUsedPercent ?: 0
                val bat = stats?.batteryPercent?.coerceAtLeast(0) ?: 0
                Meter("UYG. CPU", "%${"%.0f".format(cpu)}", cpu / 100f, Cd.Cyan)
                Meter("RAM", "${stats?.ramUsedMb ?: 0}/${stats?.ramTotalMb ?: 0} MB", ram / 100f, Cd.Amber)
                Meter(if (stats?.charging == true) "PİL ⚡" else "PİL", "${stats?.batteryText ?: "—"} · ${"%.1f".format(stats?.batteryTempC ?: 0f)}°C", bat / 100f, if (bat < 20) Cd.Red else Cd.Green)
            }
        }
        KeyHint("CİHAZI İNCELE: kapat · gerçek zamanlı donanım durumu")
    }
}

private enum class InspectLevel { Ok, Active, Warn, Missing }

@Composable
private fun InspectRow(label: String, value: String, level: InspectLevel) {
    val color = when (level) { InspectLevel.Ok -> Cd.Green; InspectLevel.Active -> Cd.Cyan; InspectLevel.Warn -> Cd.Amber; InspectLevel.Missing -> Cd.Red }
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "inspect")
    val blink by t.motionFloat(0.2f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(450), androidx.compose.animation.core.RepeatMode.Reverse), label = "b")
    val alpha = if (level == InspectLevel.Active) blink else 1f
    Row(
        Modifier.fillMaxWidth().background(color.copy(alpha = 0.07f), RoundedCornerShape(2.dp)).padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.layout.Box(Modifier.size(7.dp).background(color.copy(alpha = alpha), CircleShape))
        Text(label, style = hudText(8, Cd.Text, mono = true), modifier = Modifier.padding(start = 5.dp).weight(1f), maxLines = 1)
        Text(value, style = hudText(8, color, FontWeight.Bold, mono = true), maxLines = 1)
    }
}

@Composable
private fun Meter(label: String, value: String, fraction: Float, color: androidx.compose.ui.graphics.Color) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = hudText(8, Cd.Text, mono = true), maxLines = 1)
            Text(value, style = hudText(8, color, FontWeight.Bold, mono = true), maxLines = 1)
        }
        BarMeter(fraction.coerceIn(0f, 1f), color, Modifier.fillMaxWidth())
    }
}

@Composable
fun LogsScreen() {
    val c = LocalContainer.current
    val logs by c.log.lines.collectAsState()
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val newestFirst = logs.asReversed()
    OnDeckKey { key ->
        val target = when (key) {
            DeckKey.Up -> state.firstVisibleItemIndex + 3
            DeckKey.Down -> state.firstVisibleItemIndex - 3
            DeckKey.Ok -> 0
            else -> return@OnDeckKey
        }
        scope.launch { state.scrollToItem(target.coerceIn(0, (logs.size - 1).coerceAtLeast(0))) }
    }
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        ScreenHeader("SİSTEM GÜNLÜĞÜ", "${logs.size} KAYIT")
        // Ters yerleşim: ilk öğe (en yeni) altta durur
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state, reverseLayout = true) {
            items(newestFirst) { l ->
                val col = when (l.level) { LogLevel.ERROR -> Cd.Red; LogLevel.WARN -> Cd.Amber; LogLevel.OK -> Cd.Green; LogLevel.INFO -> Cd.Cyan }
                Text("${l.time} [${l.level.tag}] ${l.source}: ${l.message}", style = hudText(8, col, mono = true))
            }
        }
        if (logs.isEmpty()) MonoLine("Kayıt yok", Cd.TextDim, 10)
        KeyHint("↑↓ / sürükle: kaydır · OK en yeni")
    }
}

@Composable
fun HexScreen() {
    val c = LocalContainer.current
    val nfc by c.nfc.state.collectAsState()
    val feed by c.hexFeed.collectAsState()
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val tag = nfc.tag
    val data = tag?.dump?.takeIf { it.isNotEmpty() } ?: feed
    val source = when {
        tag != null && tag.dump.isNotEmpty() -> "NFC UID ${tag.uid}"
        feed.isNotEmpty() -> "FLIPPER BLE PAKETLERİ"
        else -> "KAYNAK YOK"
    }
    OnDeckKey { key ->
        val step = when (key) {
            DeckKey.Up -> -1
            DeckKey.Down -> 1
            else -> return@OnDeckKey
        }
        val last = ((data.size + 7) / 8 - 1).coerceAtLeast(0)
        scope.launch { state.scrollToItem((state.firstVisibleItemIndex + step).coerceIn(0, last)) }
    }
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        ScreenHeader("HEX DUMP", "${data.size} BAYT")
        MonoLine(source, Cd.Amber, 9)
        if (data.isEmpty()) {
            MonoLine("0x0000  VERİ YOK", Cd.TextDim, 10)
            MonoLine("Bir NFC kartı okuyun veya Flipper'a bağlanın.", Cd.TextDim, 9)
        } else {
            val lines = remember(data) { hexDumpLines(data, 8, 4096) }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state) {
                itemsIndexed(lines) { i, l ->
                    val chunk = data.copyOfRange(i * 8, minOf(data.size, i * 8 + 8))
                    val ascii = chunk.map { b -> val ch = b.toInt() and 0xFF; if (ch in 32..126) ch.toChar() else '.' }.joinToString("")
                    MonoLine("$l  |$ascii|", Cd.Cyan, 9)
                }
            }
        }
        KeyHint("↑↓ kaydır · NFC okunduysa kart verisi, yoksa BLE akışı")
    }
}

