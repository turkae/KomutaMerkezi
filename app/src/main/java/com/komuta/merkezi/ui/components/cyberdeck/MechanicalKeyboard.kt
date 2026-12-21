package com.komuta.merkezi.ui.components.cyberdeck

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.ui.theme.Cd
import java.util.Locale

private enum class Kind { Char, Esc, Backspace, Enter, Shift, Space, Up, Down, Left, Right }
private data class KeyDef(val label: String, val kind: Kind = Kind.Char, val weight: Float = 1f)

private val TR = Locale("tr", "TR")

private val rows: List<List<KeyDef>> = listOf(
    listOf(KeyDef("ESC", Kind.Esc)) + "1234567890".map { KeyDef(it.toString()) } + KeyDef("⌫", Kind.Backspace),
    "QWERTYUIOPĞÜ".map { KeyDef(it.toString()) },
    "ASDFGHJKLŞİ".map { KeyDef(it.toString()) } + KeyDef("⏎", Kind.Enter),
    listOf(KeyDef("⇧", Kind.Shift)) + "ZXCVBNMÖÇ".map { KeyDef(it.toString()) } + listOf(KeyDef("."), KeyDef("-")),
    listOf(KeyDef("", Kind.Space, 8f), KeyDef("←", Kind.Left), KeyDef("↑", Kind.Up), KeyDef("↓", Kind.Down), KeyDef("→", Kind.Right)),
)

/** Cyberdeck'in üzerindeki mini mekanik klavye (Türkçe Q düzeni). Dokunma anında ses + titreşim verir. */
@Composable
fun MechanicalKeyboard(modifier: Modifier, glow: Float, onKey: (DeckKey) -> Unit) {
    val feedback = LocalFeedback.current
    var shift by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier) {
        val keyW: Dp = maxWidth / 12f
        val fontSize: TextUnit = (keyW.value * 0.42f).sp
        Column(Modifier.fillMaxSize()) {
            for (row in rows) {
                Row(Modifier.weight(1f).fillMaxSize().let { it }) {
                    for (key in row) {
                        KeyCap(
                            def = key,
                            shift = shift,
                            glow = glow,
                            fontSize = fontSize,
                            modifier = Modifier.weight(key.weight),
                            onPress = {
                                when (key.kind) {
                                    Kind.Space -> feedback.spaceTap()
                                    else -> feedback.keyTap()
                                }
                                when (key.kind) {
                                    Kind.Char -> {
                                        val text = if (shift) key.label.uppercase(TR) else key.label.lowercase(TR)
                                        onKey(DeckKey.Text(text))
                                        shift = false
                                    }
                                    Kind.Esc -> onKey(DeckKey.Esc)
                                    Kind.Backspace -> onKey(DeckKey.Backspace)
                                    Kind.Enter -> onKey(DeckKey.Enter)
                                    Kind.Shift -> shift = !shift
                                    Kind.Space -> onKey(DeckKey.Text(" "))
                                    Kind.Up -> onKey(DeckKey.Up)
                                    Kind.Down -> onKey(DeckKey.Down)
                                    Kind.Left -> onKey(DeckKey.Left)
                                    Kind.Right -> onKey(DeckKey.Right)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyCap(
    def: KeyDef,
    shift: Boolean,
    glow: Float,
    fontSize: TextUnit,
    modifier: Modifier,
    onPress: () -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val isEsc = def.kind == Kind.Esc
    val lit = pressed || (def.kind == Kind.Shift && shift)
    val shape = RoundedCornerShape(2.dp)
    val top = when {
        lit -> Color(0xFF5A3A00)
        isEsc -> Color(0xFFFF6A1F)
        else -> Color(0xFF2C2C30)
    }
    val bottom = when {
        lit -> Color(0xFF2A1A00)
        isEsc -> Color(0xFFC2410C)
        else -> Color(0xFF111114)
    }
    Box(
        modifier
            .fillMaxSize()
            .padding(0.5.dp)
            .offset(y = if (pressed) 0.6.dp else 0.dp)
            .background(Cd.Amber.copy(alpha = (if (lit) 0.7f else 0.18f) * glow), shape)
            .padding(bottom = 0.7.dp)
            .background(Brush.verticalGradient(listOf(top, bottom)), shape)
            .border(0.3.dp, Color.White.copy(alpha = 0.08f), shape)
            .pointerInput(def) {
                detectTapGestures(onPress = {
                    pressed = true
                    onPress()
                    try {
                        tryAwaitRelease()
                    } finally {
                        pressed = false
                    }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        val label = if (def.kind == Kind.Char && !shift) def.label.lowercase(TR).uppercase(TR) else def.label
        Text(
            text = label,
            color = if (isEsc) Color.White else if (lit) Cd.Amber else Cd.Amber.copy(alpha = 0.55f + 0.4f * glow),
            fontSize = if (def.kind == Kind.Esc) fontSize * 0.7f else fontSize,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}
