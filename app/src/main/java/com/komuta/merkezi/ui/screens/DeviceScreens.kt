package com.komuta.merkezi.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.data.hardware.TorchMode
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.MenuEntry
import com.komuta.merkezi.ui.components.cyberdeck.MenuList
import com.komuta.merkezi.ui.components.cyberdeck.MonoLine
import com.komuta.merkezi.ui.components.cyberdeck.Notice
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.components.cyberdeck.moveSelection
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText

/** Gerçek kamera flaşı: AÇIK / STROBE / SOS. */
@Composable
fun TorchScreen() {
    val c = LocalContainer.current
    val state by c.torch.state.collectAsState()
    val modes = TorchMode.entries
    var selected by remember { mutableIntStateOf(modes.indexOf(state.mode).coerceAtLeast(0)) }

    fun activate(i: Int) {
        selected = i
        c.torch.apply(modes[i])
    }
    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, modes.size)
            DeckKey.Ok, DeckKey.Enter -> activate(selected)
            else -> {}
        }
    }
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        ScreenHeader("FENER", if (state.lit) "IŞIK AÇIK" else "KAPALI")
        Box(Modifier.fillMaxWidth().height(70.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                if (state.lit) drawCircle(Brush.radialGradient(listOf(Cd.Amber.copy(alpha = 0.55f), Color.Transparent), center, size.height), size.height)
            }
            Icon(
                if (state.lit) Icons.Filled.FlashlightOn else Icons.Filled.FlashlightOff, null,
                tint = if (state.lit) Cd.Amber else Cd.TextDim, modifier = Modifier.size(52.dp),
            )
        }
        if (!state.available) Notice("Bu cihazda kamera flaşı bulunamadı", Cd.Red)
        state.message?.let { Notice(it, Cd.Amber) }
        MenuList(
            modes.map { MenuEntry(it.label + if (it == state.mode) "  ●" else "", enabled = state.available) },
            selected, Modifier.weight(1f), { selected = it }, ::activate,
        )
        KeyHint("↑↓ seç · OK uygula · sol panelden tek dokunuş")
    }
}

/** Kızılötesi: gerçek ConsumerIrManager (NEC). Verici yoksa Flipper kumandasına yönlendirir. */
@Composable
fun InfraredScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val ir = c.infrared
    val presets = ir.presets
    val customIndex = presets.size
    val rows = presets.size + 1 + (if (!ir.available) 1 else 0)
    var selected by remember { mutableIntStateOf(0) }
    var field by remember { mutableIntStateOf(0) }
    var addr by remember { mutableStateOf("04") }
    var cmd by remember { mutableStateOf("08") }
    var status by remember { mutableStateOf<String?>(null) }

    fun parse(s: String) = s.toIntOrNull(16) ?: 0
    fun send(i: Int) {
        if (!ir.available) { feedback.reject(); status = "IR vericisi yok"; return }
        val (a, k) = if (i < presets.size) presets[i].address to presets[i].command else parse(addr) to parse(cmd)
        val r = ir.sendNec(a, k)
        status = if (r.isSuccess) "GÖNDERİLDİ  NEC 0x%02X / 0x%02X".format(a, k) else "HATA: ${r.exceptionOrNull()?.message}"
        if (r.isSuccess) feedback.confirm() else feedback.reject()
    }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, rows)
            DeckKey.Left -> if (selected == customIndex) field = 0
            DeckKey.Right -> if (selected == customIndex) field = 1
            DeckKey.Ok, DeckKey.Enter -> when {
                selected == presets.size + 1 -> deck.navigate(DeckScreen.Remote)
                else -> { send(selected); deck.setKeyboardFocus(false) }
            }
            DeckKey.Backspace -> if (selected == customIndex) { if (field == 0) addr = addr.dropLast(1) else cmd = cmd.dropLast(1) }
            is DeckKey.Text -> if (selected == customIndex) {
                val ch = key.value.uppercase().firstOrNull()
                if (ch != null && (ch in '0'..'9' || ch in 'A'..'F')) {
                    deck.setKeyboardFocus(true)
                    if (field == 0) addr = (addr + ch).takeLast(2) else cmd = (cmd + ch).takeLast(2)
                }
            }
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("KIZILÖTESİ (IR)", if (ir.available) "VERİCİ HAZIR" else "VERİCİ YOK")
        if (!ir.available) Notice("Bu cihazda IR vericisi yok. Kayıtlı .ir dosyalarını Flipper Zero ile tetikleyebilirsiniz.", Cd.Amber)
        val entries = buildList {
            presets.forEach { add(MenuEntry(it.name, "0x%02X/0x%02X".format(it.address, it.command), ir.available)) }
            add(MenuEntry("Özel NEC kodu", "ADRES ${addr.padStart(2, '0')} KOMUT ${cmd.padStart(2, '0')}", ir.available))
            if (!ir.available) add(MenuEntry("Flipper Kumanda'yı Aç", null, true))
        }
        MenuList(entries, selected, Modifier.weight(1f), { selected = it }, { i -> selected = i; if (i == presets.size + 1) deck.navigate(DeckScreen.Remote) else send(i) })
        if (selected == customIndex) {
            Row(Modifier.fillMaxWidth().border(0.8.dp, Cd.Amber).padding(4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                Text("ADRES: ${addr.padStart(2, '0')}${if (field == 0) "▌" else ""}", style = hudText(11, if (field == 0) Cd.Amber else Cd.TextDim, mono = true))
                Text("KOMUT: ${cmd.padStart(2, '0')}${if (field == 1) "▌" else ""}", style = hudText(11, if (field == 1) Cd.Amber else Cd.TextDim, mono = true))
            }
        }
        status?.let { MonoLine(it, if (it.startsWith("HATA") || it.contains("yok")) Cd.Red else Cd.Green, 9) }
        KeyHint("OK gönder · özel kodda ◀▶ alan · hex tuşları")
    }
}

@Suppress("unused")
private val keepInteraction = MutableInteractionSource()
@Suppress("unused")
private val keepClickable = Modifier.clickable { }
@Suppress("unused")
private val keepEffect: @Composable () -> Unit = { DisposableEffect(Unit) { onDispose { } }; Text("", textAlign = TextAlign.Start, fontWeight = FontWeight.Normal) }
