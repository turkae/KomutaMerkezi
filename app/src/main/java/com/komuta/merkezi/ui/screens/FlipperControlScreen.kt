package com.komuta.merkezi.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Contactless
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.ElectricalServices
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.SettingsInputAntenna
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.flipper.FlipperStatus
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.MonoLine
import com.komuta.merkezi.ui.components.cyberdeck.Notice
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.components.cyberdeck.moveSelection
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText
import kotlinx.coroutines.launch

private data class ControlTile(
    val label: String,
    val hint: String,
    val icon: ImageVector,
    /** Flipper'da başlatılacak uygulama (ardından Türkçe canlı ekran açılır). */
    val app: String? = null,
    val screen: DeckScreen = DeckScreen.FlipperLive,
)

private val controlTiles = listOf(
    ControlTile("Canlı Ekran", "Türkçe · dokunmatik", Icons.Filled.DesktopWindows),
    ControlTile("NFC Oku", "Flipper'da", Icons.Filled.Nfc, app = "NFC"),
    ControlTile("RFID Oku", "125 kHz", Icons.Filled.Contactless, app = "125 kHz RFID"),
    ControlTile("Radyo Tara", "oku · kaydet", Icons.Filled.Radar, app = "Sub-GHz"),
    ControlTile("Radyo Gönder", "kayıtlılar", Icons.Filled.SettingsInputAntenna, screen = DeckScreen.FlipperSubGhz),
    ControlTile("Kumandalar", "kayıtlı .ir", Icons.Filled.SettingsRemote, screen = DeckScreen.Remote),
    ControlTile("TV Kumandası", "kızılötesi", Icons.Filled.Sensors, screen = DeckScreen.InfraredCommands),
    ControlTile("iButton", "kayıtlı anahtar", Icons.Filled.Key, screen = DeckScreen.FlipperIButton),
    ControlTile("Pinler", "GPIO · 5V", Icons.Filled.ElectricalServices, screen = DeckScreen.FlipperGpio),
    ControlTile("WiFi Kartı", "Devboard", Icons.Filled.Router, screen = DeckScreen.Devboard),
    ControlTile("Uygulamalar", "tüm .fap", Icons.Filled.Apps, screen = DeckScreen.FlipperApps),
    ControlTile("Dosyalar", "SD kart", Icons.Filled.Folder, screen = DeckScreen.FlipperFiles),
)

/**
 * Saat ekranı gibi ayrı, dokunmatik araç paneli: her araç tek dokunuşla açılır. Flipper'ın kendi
 * uygulaması gereken araçlar RPC ile başlatılıp Türkçe canlı ekrana geçilir.
 */
@Composable
fun FlipperControlScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val conn by c.flipper.connection.collectAsState()
    val info by c.flipper.info.collectAsState()
    val ready = conn.status == FlipperStatus.READY
    val favorites by c.settings.controlFavorites.collectAsState()
    val recents by c.settings.controlRecents.collectAsState()
    var selected by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }
    var noteBad by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val cols = 4

    fun activate(i: Int) {
        feedback.confirm()
        val tile = controlTiles[i]
        if (!ready && tile.app != null) { deck.navigate(DeckScreen.FlipperManager); return }
        c.settings.recordControlRecent(tile.label)
        note = tile.app?.let { "${tile.label}: Flipper'da açılıyor…" }
        noteBad = false
        scope.launch {
            try {
                tile.app?.let { c.flipper.client.startApp(it) }
                deck.navigate(tile.screen)
            } catch (e: Exception) {
                note = "HATA: ${e.message}"; noteBad = true
                feedback.reject()
            }
        }
    }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up -> selected = (selected - cols + controlTiles.size) % controlTiles.size
            DeckKey.Down -> selected = (selected + cols) % controlTiles.size
            DeckKey.Left, DeckKey.Right -> selected = moveSelection(key, selected, controlTiles.size)
            DeckKey.Ok, DeckKey.Enter -> activate(selected)
            is DeckKey.Text -> if (key.value == "f") { feedback.toggle(); c.settings.toggleControlFavorite(controlTiles[selected].label) }
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        ScreenHeader("FLIPPER KONTROL MERKEZİ", if (ready) "BAĞLI · ${conn.deviceName ?: "Flipper"}" else "BAĞLI DEĞİL")
        if (!ready) {
            Notice(
                "Flipper bağlı değil — bağlanmak için buraya dokunun.",
                Cd.Amber,
                Modifier.clickable(remember { MutableInteractionSource() }, null) { deck.navigate(DeckScreen.FlipperManager) },
            )
        }
        info?.let {
            MonoLine(
                "${it.hardwareName ?: "Flipper"}  ·  PİL ${it.batteryPercent?.let { p -> "%$p" } ?: "—"}  ·  SD ${
                    if (it.sdPresent == true) "${(it.sdFree ?: 0) / 1_048_576}/${(it.sdTotal ?: 0) / 1_048_576} MB boş" else "yok"
                }",
                Cd.TextDim, 9,
            )
        }
        if (favorites.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for ((i, tile) in controlTiles.withIndex()) {
                    if (tile.label !in favorites) continue
                    Row(
                        Modifier.background(Cd.Amber.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
                            .border(0.8.dp, Cd.Amber.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                            .clickable(remember { MutableInteractionSource() }, null) { selected = i; activate(i) }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("★", style = hudText(10, Cd.Amber))
                        Text(tile.label, style = hudText(9, Cd.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (recents.isNotEmpty()) {
            MonoLine("SON KULLANILAN: ${recents.joinToString("  ·  ")}", Cd.TextDim, 8)
        }
        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (row in 0 until (controlTiles.size + cols - 1) / cols) {
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (col in 0 until cols) {
                        val i = row * cols + col
                        if (i >= controlTiles.size) { Box(Modifier.weight(1f)); continue }
                        val tile = controlTiles[i]
                        val sel = selected == i
                        val fav = tile.label in favorites
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                        Column(
                            Modifier.fillMaxSize()
                                .background(if (sel) Cd.Amber.copy(alpha = 0.18f) else Color(0xFF0B1A24), RoundedCornerShape(5.dp))
                                .border(if (sel) 1.4.dp else 0.8.dp, if (sel) Cd.Amber else Cd.Cyan.copy(alpha = 0.4f), RoundedCornerShape(5.dp))
                                .clickable(remember { MutableInteractionSource() }, null) { selected = i; activate(i) }
                                .padding(horizontal = 3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(tile.icon, null, tint = if (sel) Cd.Amber else Cd.Cyan, modifier = Modifier.size(22.dp))
                            Text(tile.label, style = hudText(10, Cd.Text, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(tile.hint, style = hudText(7, Cd.TextDim), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (fav) {
                            Text(
                                "★", style = hudText(10, Cd.Amber),
                                modifier = Modifier.align(Alignment.TopEnd).padding(2.dp),
                            )
                        }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            QuickAction("Flipper'ı Bul", Icons.Filled.NotificationsActive, Modifier.weight(1f)) {
                scope.launch {
                    try { c.flipper.client.findDevice(); note = "Flipper uyarı verdi"; noteBad = false }
                    catch (e: Exception) { note = "HATA: ${e.message}"; noteBad = true }
                }
            }
            QuickAction("Saati Eşitle", Icons.Filled.Sync, Modifier.weight(1f)) {
                scope.launch {
                    try { c.flipper.client.syncClock(); note = "Saat eşitlendi"; noteBad = false }
                    catch (e: Exception) { note = "HATA: ${e.message}"; noteBad = true }
                }
            }
            QuickAction("Yönetici / Bilgi", Icons.Filled.Info, Modifier.weight(1f)) { deck.navigate(DeckScreen.FlipperManager) }
        }
        note?.let { MonoLine(it, if (noteBad) Cd.Red else Cd.Green, 9) }
        KeyHint("Dokun veya ↑↓◀▶ seç · OK aç · F: favori yap/kaldır")
    }
}

@Composable
private fun QuickAction(label: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.background(Color(0xFF0B1A24), RoundedCornerShape(4.dp))
            .border(0.8.dp, Cd.Cyan.copy(alpha = 0.4f), RoundedCornerShape(4.dp))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Cd.Amber, modifier = Modifier.size(14.dp))
        Text(label, style = hudText(9, Cd.Text), maxLines = 1)
    }
}
