package com.komuta.merkezi.ui.screens

import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
        MenuEntry("Flipper Zero Yöneticisi"),
        MenuEntry("Ses · Titreşim · Ekran"),
        MenuEntry("Terminal"),
        MenuEntry("Cihaz İnceleme"),
        MenuEntry("Parmak İzi · Şifre"),
        MenuEntry("İzin Yöneticisi"),
        MenuEntry("Hata Raporu"),
        MenuEntry("Yeniden Başlat"),
        MenuEntry("Güç Kapat (Y. Başlat)"),
        MenuEntry("Kasayı Kilitle / Kapat"),
    )
    fun activate(i: Int) = when (i) {
        0 -> deck.navigate(DeckScreen.FlipperManager)
        1 -> deck.navigate(DeckScreen.Settings)
        2 -> deck.navigate(DeckScreen.Terminal)
        3 -> deck.navigate(DeckScreen.Inspect)
        4 -> deck.navigate(DeckScreen.Security)
        5 -> deck.showPermissions()
        6 -> deck.navigate(DeckScreen.Errors)
        7 -> deck.reboot()
        8 -> deck.shutdown()
        else -> deck.lockCase()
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
    var selected by remember { mutableIntStateOf(0) }
    val count = 9

    OnDeckKey { key ->
        val step = when (key) { DeckKey.Left -> -10; DeckKey.Right -> 10; else -> 0 }
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, count)
            DeckKey.Left, DeckKey.Right, DeckKey.Ok, DeckKey.Enter -> when (selected) {
                0 -> { c.settings.setSoundOn(!soundOn); feedback.toggle() }
                1 -> { c.settings.setVolume(volume + step); feedback.dial() }
                2 -> { c.settings.setHapticOn(!hapticOn); feedback.toggle() }
                3 -> { c.settings.setBrightness(brightness + step); feedback.dial() }
                4 -> { c.settings.setLedGlow(glow + step); feedback.dial() }
                5 -> { c.settings.setLightMode(lightMode.next(if (key == DeckKey.Left) -1 else 1)); feedback.toggle() }
                6 -> { c.settings.setScanlines(!scan); feedback.toggle() }
                7 -> if (key == DeckKey.Ok || key == DeckKey.Enter) deck.navigate(DeckScreen.Security)
                8 -> if (key == DeckKey.Ok || key == DeckKey.Enter) deck.showPermissions()
            }
            else -> {}
        }
    }

    @Composable
    fun SettingRow(i: Int, label: String, value: String, fraction: Float?) {
        val sel = i == selected
        Column(
            Modifier.fillMaxWidth()
                .border(if (sel) 1.2.dp else 0.6.dp, if (sel) Cd.Amber else Cd.Cyan.copy(alpha = 0.3f))
                .padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(label, style = hudText(11, if (sel) Cd.Amber else Cd.Text, FontWeight.SemiBold))
                Text(value, style = hudText(11, Cd.Cyan, mono = true))
            }
            if (fraction != null) BarMeter(fraction, Cd.Amber, Modifier.fillMaxWidth().padding(top = 3.dp))
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        ScreenHeader("AYARLAR", "${selected + 1}/$count")
        SettingRow(0, "SES", if (soundOn) "AÇIK" else "KAPALI", null)
        SettingRow(1, "SES SEVİYESİ", "%$volume", volume / 100f)
        SettingRow(2, "TİTREŞİM", if (hapticOn) "AÇIK" else "KAPALI", null)
        SettingRow(3, "EKRAN PARLAKLIĞI", "%$brightness", brightness / 100f)
        SettingRow(4, "KLAVYE / CİHAZ IŞIK PARLAKLIĞI", "%$glow", glow / 100f)
        SettingRow(5, "IŞIK MODU", lightMode.label, null)
        SettingRow(6, "TARAMA ÇİZGİLERİ", if (scan) "AÇIK" else "KAPALI", null)
        SettingRow(7, "PARMAK İZİ · ŞİFRE", "AÇ ▶", null)
        SettingRow(8, "İZİN YÖNETİCİSİ", "AÇ ▶", null)
        KeyHint("↑↓ seç · ◀▶ ayarla · OK değiştir")
    }
}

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
            cmd == "pil" -> lines += "pil %${stats?.batteryPercent} ${stats?.batteryTempC}°C ${stats?.batteryVoltageV}V ${if (stats?.charging == true) "şarjda" else ""}"
            cmd == "ram" -> lines += "ram ${stats?.ramUsedMb}/${stats?.ramTotalMb} MB · uyg. cpu %${"%.0f".format(stats?.appCpuPercent ?: 0f)}"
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
    val tick by deck.permissionTick.collectAsState()
    val caps = remember(tick, flipper) { c.capabilities.snapshot() }
    val stats by deck.stats.collectAsState()

    fun yn(b: Boolean) = if (b) "● VAR" else "○ YOK"
    fun col(b: Boolean) = if (b) Cd.Green else Cd.Red

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        ScreenHeader("CİHAZ İNCELEME", Build.VERSION.RELEASE)
        MonoLine("${caps.model}  ·  API ${caps.sdk}", Cd.Amber, 10)
        MonoLine("BLE       ${yn(caps.hasBle)}  radyo ${if (caps.bluetoothOn) "AÇIK" else "KAPALI"}", col(caps.hasBle), 9)
        MonoLine("NFC       ${yn(caps.hasNfc)}  radyo ${if (caps.nfcOn) "AÇIK" else "KAPALI"}", col(caps.hasNfc), 9)
        MonoLine("WiFi      ${yn(caps.hasWifi)}  radyo ${if (caps.wifiOn) "AÇIK" else "KAPALI"}", col(caps.hasWifi), 9)
        MonoLine("KIZILÖTESİ ${yn(caps.hasIr)}", col(caps.hasIr), 9)
        MonoLine("KAMERA FLAŞI ${yn(caps.hasFlash)}", col(caps.hasFlash), 9)
        MonoLine("KONUM SERVİSİ ${if (caps.locationOn) "AÇIK" else "KAPALI"}", if (caps.locationOn) Cd.Green else Cd.Amber, 9)
        MonoLine("İZİN BLUETOOTH ${yn(c.permissions.bluetoothGranted).replace("VAR", "VERİLDİ").replace("YOK", "EKSİK")}", col(c.permissions.bluetoothGranted), 9)
        MonoLine("İZİN WiFi/KONUM ${yn(c.permissions.wifiGranted).replace("VAR", "VERİLDİ").replace("YOK", "EKSİK")}", col(c.permissions.wifiGranted), 9)
        MonoLine("FLIPPER  ${if (flipper.status == FlipperStatus.READY) "BAĞLI ${flipper.deviceName ?: ""}" else "BAĞLI DEĞİL - Flipper Zero Bekleniyor"}", if (flipper.status == FlipperStatus.READY) Cd.Green else Cd.Amber, 9)
        MonoLine("UYG. CPU %${"%.0f".format(stats?.appCpuPercent ?: 0f)}  RAM %${stats?.ramUsedPercent ?: 0}  PİL %${stats?.batteryPercent ?: 0}  ${"%.1f".format(stats?.batteryTempC ?: 0f)}°C", Cd.Cyan, 9)
        KeyHint("< geri · CİHAZI İNCELE tekrar basılınca normal görünüm")
    }
}

@Composable
fun LogsScreen() {
    val c = LocalContainer.current
    val logs by c.log.lines.collectAsState()
    var offset by remember { mutableIntStateOf(0) }
    OnDeckKey { key ->
        when (key) {
            DeckKey.Up -> offset = (offset + 1).coerceAtMost((logs.size - 1).coerceAtLeast(0))
            DeckKey.Down -> offset = (offset - 1).coerceAtLeast(0)
            DeckKey.Ok -> offset = 0
            else -> {}
        }
    }
    val end = (logs.size - offset).coerceAtLeast(0)
    val view = logs.subList((end - 17).coerceAtLeast(0), end)
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        ScreenHeader("SİSTEM GÜNLÜĞÜ", "${logs.size} KAYIT")
        for (l in view) {
            val col = when (l.level) { LogLevel.ERROR -> Cd.Red; LogLevel.WARN -> Cd.Amber; LogLevel.OK -> Cd.Green; LogLevel.INFO -> Cd.Cyan }
            Text("${l.time} [${l.level.tag}] ${l.source}: ${l.message}", style = hudText(8, col, mono = true), maxLines = 2)
        }
        if (view.isEmpty()) MonoLine("Kayıt yok", Cd.TextDim, 10)
        KeyHint("↑↓ kaydır · OK en yeni")
    }
}

@Composable
fun HexScreen() {
    val c = LocalContainer.current
    val nfc by c.nfc.state.collectAsState()
    val feed by c.hexFeed.collectAsState()
    var row by remember { mutableIntStateOf(0) }
    val tag = nfc.tag
    val data = tag?.dump?.takeIf { it.isNotEmpty() } ?: feed
    val source = when {
        tag != null && tag.dump.isNotEmpty() -> "NFC UID ${tag.uid}"
        feed.isNotEmpty() -> "FLIPPER BLE PAKETLERİ"
        else -> "KAYNAK YOK"
    }
    OnDeckKey { key ->
        when (key) {
            DeckKey.Up -> row = (row - 1).coerceAtLeast(0)
            DeckKey.Down -> row = (row + 1).coerceAtMost(((data.size + 7) / 8 - 1).coerceAtLeast(0))
            else -> {}
        }
    }
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        ScreenHeader("HEX DUMP", "${data.size} BAYT")
        MonoLine(source, Cd.Amber, 9)
        if (data.isEmpty()) {
            MonoLine("0x0000  VERİ YOK", Cd.TextDim, 10)
            MonoLine("Bir NFC kartı okuyun veya Flipper'a bağlanın.", Cd.TextDim, 9)
        } else {
            val lines = hexDumpLines(data, 8, 4096)
            for ((i, l) in lines.withIndex().drop(row).take(15)) {
                val chunk = data.copyOfRange(i * 8, minOf(data.size, i * 8 + 8))
                val ascii = chunk.map { b -> val ch = b.toInt() and 0xFF; if (ch in 32..126) ch.toChar() else '.' }.joinToString("")
                MonoLine("$l  |$ascii|", Cd.Cyan, 9)
            }
        }
        KeyHint("↑↓ kaydır · NFC okunduysa kart verisi, yoksa BLE akışı")
    }
}

