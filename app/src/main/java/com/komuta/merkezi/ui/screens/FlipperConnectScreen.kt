package com.komuta.merkezi.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.flipper.FlipperStatus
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

private class LinkAction(val label: String, val detail: String? = null, val run: () -> Unit)

/**
 * Flipper bağlantı aşaması: izin → tarama (BLE + USB) → eşleştirme → hazır. Bağlı değilken sahte başarı
 * göstermez. [onBrowse] verilirse (Flipper merkezinin içinde) araçlara bağlanmadan da göz atılabilir.
 */
@Composable
fun FlipperConnectScreen(onBrowse: (() -> Unit)? = null) {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val conn by c.flipper.connection.collectAsState()
    val scan by c.flipper.scan.collectAsState()
    val trail by c.flipper.events.collectAsState()
    val granted = rememberPermission { c.permissions.bluetoothGranted }
    var selected by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) { onDispose { c.flipper.stopScan() } }

    val ready = conn.status == FlipperStatus.READY
    val busy = conn.status == FlipperStatus.BONDING || conn.status == FlipperStatus.CONNECTING || conn.status == FlipperStatus.DISCOVERING
    val btOn = c.flipper.bluetoothEnabled

    val actions = buildList {
        if (ready) {
            add(LinkAction("Flipper Araçları") {
                // Merkez yığında zaten varsa oraya dön; yoksa aç
                if (deck.stack.value.dropLast(1).lastOrNull() == DeckScreen.FlipperHub) deck.back()
                else deck.navigate(DeckScreen.FlipperHub)
            })
            add(LinkAction("Cihaz Bilgisi ve İşlemler") { deck.navigate(DeckScreen.FlipperDevice) })
            add(LinkAction("Bağlantıyı Kes") { c.flipper.disconnect() })
        } else if (busy) {
            add(LinkAction("İptal Et") { c.flipper.disconnect() })
        } else {
            if (conn.status == FlipperStatus.ERROR && conn.address != null) {
                add(LinkAction("Tekrar Dene", conn.deviceName) { c.flipper.retry() })
                if (conn.canForget) {
                    add(LinkAction("Eşleşmeyi Unut ve Yeniden Eşleştir") {
                        if (!c.flipper.forgetAndRepair()) note = "Otomatik silinemedi: Android Bluetooth ayarlarından Flipper'ı unutun"
                    })
                }
            }
            if (!btOn && granted) add(LinkAction("Bluetooth Ayarlarını Aç") { c.flipper.openBluetoothSettings() })
            add(LinkAction(if (scan.scanning) "Taramayı Durdur" else "Flipper Zero Tara (BLE + USB)") {
                if (!granted) deck.permissionRequester?.invoke()
                if (scan.scanning) c.flipper.stopScan() else c.flipper.startScan()
            })
            scan.devices.forEach { d ->
                val detail = if (d.usb) "USB KABLO"
                else (d.rssi?.let { "${it}dBm" } ?: "") + (if (d.bonded) " EŞLİ" else "") + (if (!d.likelyFlipper) " ?" else "")
                add(LinkAction(d.name, detail) { c.flipper.connect(d) })
            }
            add(LinkAction(if (scan.showAll) "Liste: tüm BLE cihazları" else "Liste: yalnız Flipper", "DEĞİŞTİR") { c.flipper.toggleShowAll() })
        }
        if (!ready && onBrowse != null) add(LinkAction("Bağlanmadan araçlara göz at", "WiFi kartı açık", onBrowse))
    }
    val sel = selected.coerceIn(0, actions.size - 1)

    LaunchedEffect(granted) { if (conn.status == FlipperStatus.DISCONNECTED) c.flipper.startScan() }
    LaunchedEffect(ready) { note = null; selected = 0 }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, sel, actions.size)
            DeckKey.Ok, DeckKey.Enter -> actions.getOrNull(sel)?.run?.invoke()
            DeckKey.Left -> deck.back()
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("FLIPPER · BAĞLANTI", if (ready) "BAĞLI" else "BAĞLI DEĞİL")
        Steps(
            when {
                ready -> 4
                conn.status == FlipperStatus.BONDING || conn.status == FlipperStatus.CONNECTING || conn.status == FlipperStatus.DISCOVERING -> 2
                granted -> 1
                else -> 0
            },
        )
        // Ekran küçük (320x208): tek bir durum kutusu, altında eylemler
        when {
            ready -> Notice("Bağlandı: ${conn.deviceName ?: "Flipper"}", Cd.Green)
            conn.status == FlipperStatus.BONDING -> Notice("${conn.message ?: "Eşleşiliyor"}\nFlipper'daki 6 haneli kodu telefon penceresine girin", Cd.Cyan)
            busy -> Notice(conn.message ?: "Bağlanıyor…", Cd.Cyan)
            conn.status == FlipperStatus.ERROR -> Notice("HATA: ${conn.message}", Cd.Red)
            !granted -> PermissionNotice("Bluetooth taraması ve bağlantısı")
            !btOn -> Notice("Telefonun Bluetooth'u kapalı (USB-C kablo yine çalışır)", Cd.Red)
            scan.devices.isEmpty() -> Notice("Flipper'ı USB-C ile takın veya Flipper'da Ayarlar > Bluetooth'u açın.", Cd.Amber)
            else -> Notice("Listeden Flipper'ınızı seçin", Cd.Amber)
        }
        // Tek durum satırı: liste ekranda kalsın. Bluetooth kapalıyken neden zaten yukarıda yazar
        if (!ready && !busy) {
            val problem = scan.message?.takeIf { btOn }
            if (problem != null) MonoLine(problem, Cd.Red, 9)
            else if (scan.scanning) MonoLine("Aranıyor… BLE: ${scan.bleSeen} cihaz · USB yoklanıyor", Cd.TextDim, 9)
        }
        MenuList(
            actions.map { MenuEntry(it.label, it.detail) },
            sel, Modifier.weight(1f), { selected = it }, { i -> selected = i; actions.getOrNull(i)?.run?.invoke() },
        )
        note?.let { MonoLine(it, Cd.Red, 9) }
        if (!ready && !scan.scanning && note == null) trail.takeLast(1).forEach { MonoLine(it, Cd.TextDim, 8) }
        KeyHint("▲▼ seç · OK uygula · ◀ geri")
    }
}

/** Bağlantı adım çubuğu; [active] sıradaki adımın indeksi (4 = hepsi tamam). */
@Composable
private fun Steps(active: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        listOf("1 İZİN", "2 TARA", "3 EŞLEŞ", "4 HAZIR").forEachIndexed { i, label ->
            val color = when {
                i < active -> Cd.Green
                i == active -> Cd.Amber
                else -> Cd.TextDim
            }
            Box(
                Modifier.weight(1f)
                    .background(color.copy(alpha = if (i <= active) 0.14f else 0.05f), RoundedCornerShape(3.dp))
                    .border(0.8.dp, color.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
                    .padding(vertical = 2.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, style = hudText(8, color, FontWeight.Bold, mono = true), maxLines = 1) }
        }
    }
}
