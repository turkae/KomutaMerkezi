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
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.data.hardware.TorchMode
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.flipper.FlipperStatus
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText

@Composable
private fun ShortcutButton(
    label: String,
    icon: ImageVector,
    accent: Color,
    active: Boolean,
    modifier: Modifier,
    sub: String? = null,
    onClick: () -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier
            .fillMaxWidth()
            .background(accent.copy(alpha = if (active) 0.26f else 0.08f), shape)
            .border(if (active) 2.dp else 1.4.dp, accent.copy(alpha = if (active) 1f else 0.75f), shape)
            .clickable(src, null, onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, tint = accent, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = hudText(13, if (active) Color.White else Cd.Text, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Clip)
            if (sub != null) Text(sub, style = hudText(9, Cd.TextDim, mono = true), maxLines = 1, overflow = TextOverflow.Clip)
        }
    }
}

/** Sol dikey ekran: hızlı donanım kontrolleri (gerçek işlem yapan kısayollar). */
@Composable
fun LeftShortcutPanel() {
    val deck = LocalDeck.current
    val c = LocalContainer.current
    val feedback = LocalFeedback.current
    val soundOn by c.settings.soundOn.collectAsState()
    val hapticOn by c.settings.hapticOn.collectAsState()
    val torch by c.torch.state.collectAsState()
    val flipper by c.flipper.connection.collectAsState()
    val info by c.flipper.info.collectAsState()
    val stats by deck.stats.collectAsState()
    val phase by deck.phase.collectAsState()
    val enabled = phase == com.komuta.merkezi.domain.Phase.Running

    val flipperColor = when (flipper.status) {
        FlipperStatus.READY -> Cd.Green
        FlipperStatus.ERROR -> Cd.Red
        FlipperStatus.DISCONNECTED -> Cd.Amber
        else -> Cd.Cyan
    }
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ShortcutButton(
            "FLİPPER", com.komuta.merkezi.ui.components.cyberdeck.FlipperMark, flipperColor, flipper.status == FlipperStatus.READY, Modifier.weight(1f),
            sub = when (flipper.status) {
                FlipperStatus.READY -> "BAĞLI"
                FlipperStatus.DISCONNECTED -> "BAĞLI DEĞİL"
                FlipperStatus.ERROR -> "HATA"
                else -> "BAĞLANIYOR"
            },
        ) {
            if (enabled) {
                feedback.button()
                if (deck.current != DeckScreen.FlipperHub) deck.navigate(DeckScreen.FlipperHub)
            }
        }
        ShortcutButton(
            if (soundOn) "SES: AÇIK" else "SES: KAPALI",
            if (soundOn) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff, Cd.Cyan, soundOn, Modifier.weight(1f),
        ) {
            if (enabled) {
                // kapatırken tık sesi çalsın diye önce geri bildirim
                if (soundOn) feedback.toggle()
                c.settings.setSoundOn(!soundOn)
                if (!soundOn) feedback.toggle()
            }
        }
        ShortcutButton(
            "FENER", if (torch.lit) Icons.Filled.FlashlightOn else Icons.Filled.FlashlightOff, Cd.Amber, torch.lit, Modifier.weight(1f),
            sub = if (!torch.available) "FLAŞ YOK" else if (torch.lit) "AÇIK" else "KAPALI",
        ) {
            if (enabled) {
                feedback.toggle()
                if (torch.available) c.torch.apply(if (torch.mode == TorchMode.OFF) TorchMode.ON else TorchMode.OFF) else feedback.reject()
            }
        }
        ShortcutButton(
            if (hapticOn) "TİTREŞİM" else "TİTREŞİM ✕", Icons.Filled.Vibration, Cd.Cyan, hapticOn, Modifier.weight(1f),
            sub = if (hapticOn) "AÇIK" else "KAPALI",
        ) {
            if (enabled) {
                c.settings.setHapticOn(!hapticOn)
                feedback.toggle()
            }
        }
        val flipperBatt = if (flipper.status == FlipperStatus.READY) info?.batteryPercent?.let { " · FLP %$it" } ?: "" else ""
        ShortcutButton(
            "PİL: %${stats?.batteryPercent ?: 0}", Icons.Filled.BatteryFull, Cd.Cyan, stats?.charging == true, Modifier.weight(1f),
            sub = "${"%.1f".format(stats?.batteryTempC ?: 0f)}°C$flipperBatt",
        ) {
            if (enabled) {
                feedback.button()
                if (deck.current != DeckScreen.ClockFace) deck.navigate(DeckScreen.ClockFace)
            }
        }
    }
}

/** Sağ dikey ekran: hızlı araçlar ve görünüm kontrolleri. */
@Composable
fun RightShortcutPanel() {
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val zoom by deck.manualZoom.collectAsState()
    val zoomLevel by deck.zoomLevel.collectAsState()
    val focus by deck.keyboardFocus.collectAsState()
    val phase by deck.phase.collectAsState()
    val stack by deck.stack.collectAsState()
    val enabled = phase == com.komuta.merkezi.domain.Phase.Running
    val top = stack.last()

    fun open(s: DeckScreen) {
        feedback.button()
        if (deck.current == s) deck.back() else deck.navigate(s)
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ShortcutButton("ZOOM", Icons.Filled.ZoomIn, Cd.Amber, zoom, Modifier.weight(1f), sub = when (zoomLevel) { 1 -> "KONTROL"; 2 -> "EKRAN"; else -> "NORMAL" }) {
            if (enabled) { feedback.toggle(); deck.toggleZoom() }
        }
        ShortcutButton("KLAVYE", Icons.Filled.Keyboard, Cd.Cyan, focus, Modifier.weight(1f), sub = if (focus) "ODAKTA" else "KAPALI") {
            if (enabled) { feedback.toggle(); deck.toggleKeyboardFocus() }
        }
        val errCount by com.komuta.merkezi.data.log.ErrorReporter.reports.collectAsState()
        ShortcutButton(
            "HATA", Icons.Filled.Terminal, if (errCount.isEmpty()) Cd.Green else Cd.Red, top == DeckScreen.Errors, Modifier.weight(1f),
            sub = if (errCount.isEmpty()) "SORUN YOK" else "${errCount.size} KAYIT",
        ) {
            if (enabled) open(DeckScreen.Errors)
        }
        ShortcutButton("HEX", Icons.Filled.Code, Cd.Cyan, top == DeckScreen.Hex, Modifier.weight(1f)) {
            if (enabled) open(DeckScreen.Hex)
        }
        ShortcutButton("UYGULAMA", Icons.Filled.Apps, Cd.Amber, top == DeckScreen.Apps, Modifier.weight(1f), sub = "BAŞLAT") {
            if (enabled) open(DeckScreen.Apps)
        }
    }
}

