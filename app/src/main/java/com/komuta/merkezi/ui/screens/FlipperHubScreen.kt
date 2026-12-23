package com.komuta.merkezi.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Contactless
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.SettingsInputAntenna
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.flipper.FlipperStatus
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.MonoLine
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText

/** Merkezdeki karo. [needsLink]: Flipper bağlantısı olmadan anlamı yok. */
internal class HubTile(val label: String, val icon: ImageVector, val screen: DeckScreen, val needsLink: Boolean = true)

private const val COLUMNS = 4

/** Sıra: ekran, temassız kartlar, radyo/IR/anahtar, donanım, depolama, cihaz. */
internal val hubTiles = listOf(
    HubTile("Ekran", Icons.Filled.Cast, DeckScreen.FlipperLive),
    HubTile("NFC", Icons.Filled.Nfc, DeckScreen.FlipperNfc),
    HubTile("125 kHz", Icons.Filled.Contactless, DeckScreen.FlipperRfid),
    HubTile("Sub-GHz", Icons.Filled.SettingsInputAntenna, DeckScreen.FlipperRadio),
    HubTile("Kızılötesi", Icons.Filled.SettingsRemote, DeckScreen.FlipperIr),
    HubTile("iButton", Icons.Filled.VpnKey, DeckScreen.FlipperIButtonMenu),
    HubTile("USB", Icons.Filled.Usb, DeckScreen.FlipperUsb),
    HubTile("GPIO", Icons.Filled.DeveloperBoard, DeckScreen.FlipperGpio),
    HubTile("WiFi Kartı", Icons.Filled.Wifi, DeckScreen.FlipperWifi, needsLink = false),
    // Marauder'ın ARAÇLAR sekmesine doğrudan gider: keşif/dinleme/algılama (yayın yapan saldırı yok)
    HubTile("Saldırı Araçları", Icons.Filled.Radar, DeckScreen.FlipperAttackTools, needsLink = false),
    HubTile("Uygulama", Icons.Filled.Apps, DeckScreen.FlipperApps),
    HubTile("Dosyalar", Icons.Filled.Folder, DeckScreen.FlipperFiles),
    HubTile("Cihaz", Icons.Filled.Info, DeckScreen.FlipperDevice),
)

/**
 * Flipper merkezi: Flipper'a dair her şeyin tek girişi. Bağlı değilken bağlantı aşaması gösterilir;
 * bağlanınca araç karoları gelir.
 */
@Composable
fun FlipperHubScreen() {
    val c = LocalContainer.current
    val conn by c.flipper.connection.collectAsState()
    var browse by rememberSaveable { mutableStateOf(false) }
    val ready = conn.status == FlipperStatus.READY
    // Bağlantı bir kez kurulduysa, sonraki kopmada yine bağlantı aşaması gelsin
    LaunchedEffect(ready) { if (ready) browse = false }
    if (ready || browse) FlipperToolGrid(ready) { browse = false }
    else FlipperConnectScreen(onBrowse = { browse = true })
}

@Composable
private fun FlipperToolGrid(ready: Boolean, onNeedLink: () -> Unit) {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val conn by c.flipper.connection.collectAsState()
    val info by c.flipper.info.collectAsState()
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val src = remember { MutableInteractionSource() }

    fun activate(i: Int) {
        val tile = hubTiles.getOrNull(i) ?: return
        selected = i
        if (tile.needsLink && !ready) onNeedLink() else deck.navigate(tile.screen)
    }

    OnDeckKey { key ->
        val n = hubTiles.size
        when (key) {
            DeckKey.Left -> if (selected == 0) deck.back() else selected--
            DeckKey.Right -> selected = (selected + 1) % n
            DeckKey.Up -> selected = (selected - COLUMNS + n) % n
            DeckKey.Down -> selected = (selected + COLUMNS) % n
            DeckKey.Ok, DeckKey.Enter -> activate(selected)
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        ScreenHeader("FLIPPER", if (ready) "BAĞLI" else "BAĞLI DEĞİL")
        MonoLine(
            if (ready) {
                val battery = info?.batteryPercent?.let { "  ·  PİL %$it" }.orEmpty()
                val firmware = info?.firmwareVersion?.let { "  ·  FW $it" }.orEmpty()
                "● ${conn.deviceName ?: "Flipper"}$battery$firmware"
            } else "○ Bağlantı yok — yalnız WiFi kartı araçları açılır",
            if (ready) Cd.Green else Cd.Amber, 9,
        )
        hubTiles.chunked(COLUMNS).forEachIndexed { row, tiles ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                tiles.forEachIndexed { col, tile ->
                    val i = row * COLUMNS + col
                    val usable = ready || !tile.needsLink
                    val sel = selected == i
                    Column(
                        Modifier.weight(1f).fillMaxSize()
                            .background(if (sel) Cd.Amber.copy(alpha = 0.18f) else Color(0xFF07131B), RoundedCornerShape(5.dp))
                            .border(if (sel) 1.6.dp else 0.8.dp, if (sel) Cd.Amber else Cd.Cyan.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
                            .clickable(src, null) { feedback.dial(); activate(i) }
                            .padding(horizontal = 1.dp, vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(tile.icon, null, tint = if (usable) Cd.Amber else Cd.TextDim, modifier = Modifier.size(19.dp))
                        Text(
                            tile.label,
                            style = hudText(8, if (usable) Cd.Text else Cd.TextDim).copy(lineHeight = 9.sp),
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
        KeyHint("${selected + 1}/${hubTiles.size}  ·  ▲▼◀▶ seç  ·  OK aç")
    }
}
