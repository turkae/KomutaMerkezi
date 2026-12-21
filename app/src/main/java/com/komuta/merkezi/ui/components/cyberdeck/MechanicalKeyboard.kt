package com.komuta.merkezi.ui.components.cyberdeck

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.lerp
import com.komuta.merkezi.data.settings.LightMode
import kotlinx.coroutines.launch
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

/** Klavye arka ışık durumu (ışık motoru girdisi). */
data class KeyboardLight(
    /** Soldan sağa: x < litUpTo olan tuşlar yanar (açılış dalgası); >1 = hepsi. */
    val litUpTo: Float = 2f,
    /** x < darkFrom olan tuşlar söner (kapanışta sıralı sönme). */
    val darkFrom: Float = -1f,
    /** 0..1: sıcak kızıl kor rengine geçiş (kapanış). */
    val ember: Float = 0f,
    val mode: LightMode = LightMode.Reactive,
    /** 0..1 kullanıcı parlaklığı. */
    val brightness: Float = 0.8f,
)

private val WhiteCyan = Color(0xFFD9FDFF)
private val EmberRed = Color(0xFFB3200F)

/** Cyberdeck'in üzerindeki mini mekanik klavye (Türkçe Q düzeni). Dokunma anında ses + titreşim verir. */
@Composable
fun MechanicalKeyboard(modifier: Modifier, glow: Float, light: KeyboardLight = KeyboardLight(brightness = glow), onKey: (DeckKey) -> Unit) {
    val feedback = LocalFeedback.current
    var shift by remember { mutableStateOf(false) }
    val transition = rememberInfiniteTransition(label = "kbBreath")
    val breath = transition.animateFloat(0.25f, 1f, infiniteRepeatable(tween(2200), RepeatMode.Reverse), label = "kb")

    BoxWithConstraints(modifier) {
        val keyW: Dp = maxWidth / 12f
        val fontSize: TextUnit = (keyW.value * 0.42f).sp
        Column(Modifier.fillMaxSize()) {
            for (row in rows) {
                val total = row.sumOf { it.weight.toDouble() }.toFloat()
                var acc = 0f
                Row(Modifier.weight(1f).fillMaxSize()) {
                    for (key in row) {
                        val kx = (acc + key.weight / 2f) / total
                        acc += key.weight
                        KeyCap(
                            def = key,
                            shift = shift,
                            light = light,
                            kx = kx,
                            breath = breath,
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
    light: KeyboardLight,
    kx: Float,
    breath: State<Float>,
    fontSize: TextUnit,
    modifier: Modifier,
    onPress: () -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val flash = remember { Animatable(0f) }
    val on = kx < light.litUpTo && kx >= light.darkFrom
    val crest = on && kx > light.litUpTo - 0.10f && light.litUpTo < 1.2f
    val modeLevel = when (light.mode) {
        LightMode.Constant -> 1f
        LightMode.Breathing -> breath.value
        LightMode.Reactive -> 0.55f
        LightMode.Stealth -> 0f
    }
    val flashScale = when (light.mode) { LightMode.Reactive -> 1f; LightMode.Stealth -> 0f; else -> 0.6f }
    val f = flash.value * flashScale
    val level = if (on) (modeLevel * (1f - 0.35f * light.ember) + f).coerceIn(0f, 1f) * light.brightness else 0f
    val ledColor = lerp(
        lerp(lerp(Cd.Amber, EmberRed, light.ember), Cd.Cyan, if (crest) 1f else 0f),
        WhiteCyan, f.coerceIn(0f, 1f),
    )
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
            .background(ledColor.copy(alpha = ((if (lit) 0.75f else 0.20f) + 0.55f * f) * level.coerceAtLeast(0f)), shape)
            .padding(bottom = 0.7.dp)
            .background(Brush.verticalGradient(listOf(top, bottom)), shape)
            .border(0.3.dp, Color.White.copy(alpha = 0.08f), shape)
            .pointerInput(def) {
                detectTapGestures(onPress = {
                    pressed = true
                    scope.launch { flash.snapTo(1f); flash.animateTo(0f, tween(600)) }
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
            color = if (isEsc) Color.White.copy(alpha = 0.35f + 0.65f * level.coerceIn(0f, 1f))
                else if (lit) ledColor else ledColor.copy(alpha = 0.18f + 0.8f * level.coerceIn(0f, 1f)),
            fontSize = if (def.kind == Kind.Esc) fontSize * 0.7f else fontSize,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}
