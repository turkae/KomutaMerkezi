package com.komuta.merkezi.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.komuta.merkezi.data.settings.LightMode
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.Mono
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.hypot

/** Referans görsellerin koordinat uzayı (1125 x 2000). Bütün etkileşim bölgeleri bu uzayda tanımlıdır. */
const val ART_W = 1125f
const val ART_H = 2000f

class StageGeo(val w: Dp, val h: Dp) {
    fun x(v: Float): Dp = w * (v / ART_W)
    fun y(v: Float): Dp = h * (v / ART_H)
}

fun Modifier.rect(g: StageGeo, l: Float, t: Float, r: Float, b: Float): Modifier =
    this.offset(g.x(l), g.y(t)).size(g.x(r - l), g.y(b - t))

fun Modifier.disc(g: StageGeo, cx: Float, cy: Float, rad: Float): Modifier = rect(g, cx - rad, cy - rad, cx + rad, cy + rad)

/** Kasa animasyon durumu: kapak açıklığı, mandal, neon titreşim, alarm. */
class CaseAnim(initiallyOpen: Boolean) {
    /** 0 = kapak kapalı, 1 = tamamen kalkmış. */
    val lid = Animatable(if (initiallyOpen) 1f else 0f)
    /** 0 = mandallar kilitli, 1 = açık. */
    val latch = Animatable(if (initiallyOpen) 1f else 0f)
    val pulse = Animatable(0f)
    val alarm = Animatable(0f)
}

/** Klavye arka ışık durumu (ışık motoru girdisi). */
data class KeyboardLight(
    /** Soldan sağa: x < litUpTo olan bölge yanar (açılış dalgası); >1 = hepsi. */
    val litUpTo: Float = 2f,
    /** x < darkFrom olan bölge söner (kapanışta sıralı sönme). */
    val darkFrom: Float = -1f,
    /** 0..1: sıcak kızıl kor rengine geçiş (kapanış). */
    val ember: Float = 0f,
    val mode: LightMode = LightMode.Reactive,
    /** 0..1 kullanıcı parlaklığı. */
    val brightness: Float = 0.8f,
)

private val WhiteCyan = Color(0xFFD9FDFF)
private val EmberRed = Color(0xFFB3200F)
private val KeyDark = Color(0xFF05070A)

// ---------------------------------------------------------------------------------------------
// Klavye: görsel referanstaki klavyenin üstünde şeffaf, gerçek tuş bölgeleri + reaktif ışık
// ---------------------------------------------------------------------------------------------

private enum class Kind { Char, Esc, Backspace, Enter, Shift, Space, Up, Down, Left, Right, Gap }
private data class KeyDef(val label: String, val kind: Kind = Kind.Char, val weight: Float = 1f)

private val TR = Locale("tr", "TR")

private val keyRows: List<List<KeyDef>> = listOf(
    listOf(KeyDef("ESC", Kind.Esc)) + "1234567890".map { KeyDef(it.toString()) } + KeyDef("⌫", Kind.Backspace),
    "QWERTYUIOPĞÜ".map { KeyDef(it.toString()) },
    "ASDFGHJKLŞİ".map { KeyDef(it.toString()) } + KeyDef("⏎", Kind.Enter),
    listOf(KeyDef("⇧", Kind.Shift)) + "ZXCVBNMÖÇ".map { KeyDef(it.toString()) } + listOf(KeyDef("."), KeyDef("-")),
    listOf(
        KeyDef("", Kind.Gap, 0.218f * 12f), KeyDef("", Kind.Space, 0.404f * 12f), KeyDef("", Kind.Gap, 0.15f * 12f),
        KeyDef("←", Kind.Left, 0.057f * 12f), KeyDef("↑", Kind.Up, 0.057f * 12f),
        KeyDef("↓", Kind.Down, 0.057f * 12f), KeyDef("→", Kind.Right, 0.057f * 12f),
    ),
)

/** Görsel klavyenin tuş bölgesi: x 232..890, y 842..998 (referans uzayı). */
const val KB_L = 232f
const val KB_T = 842f
const val KB_R = 890f
const val KB_B = 998f

@Composable
fun ArtKeyboard(modifier: Modifier, light: KeyboardLight, onKey: (DeckKey) -> Unit) {
    val feedback = LocalFeedback.current
    var shift by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize()) {
        for (row in keyRows) {
            Row(Modifier.weight(1f).fillMaxSize()) {
                for (key in row) {
                    if (key.kind == Kind.Gap) {
                        Spacer(Modifier.weight(key.weight))
                        continue
                    }
                    GlassKey(
                        key, shift, light, Modifier.weight(key.weight),
                    ) {
                        if (key.kind == Kind.Space) feedback.spaceTap() else feedback.keyTap()
                        when (key.kind) {
                            Kind.Char -> {
                                onKey(DeckKey.Text(if (shift) key.label.uppercase(TR) else key.label.lowercase(TR)))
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
                            Kind.Gap -> {}
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassKey(def: KeyDef, shift: Boolean, light: KeyboardLight, modifier: Modifier, onPress: () -> Unit) {
    val scope = rememberCoroutineScope()
    val flash = remember { Animatable(0f) }
    var pressed by remember { mutableStateOf(false) }
    val scale = when (light.mode) { LightMode.Reactive -> 1f; LightMode.Stealth -> 0f; else -> 0.7f }
    val f = flash.value * scale
    val shiftOn = def.kind == Kind.Shift && shift
    Box(
        modifier
            .fillMaxSize()
            .padding(1.dp)
            .background(
                when {
                    shiftOn -> Cd.Cyan.copy(alpha = 0.55f)
                    f > 0.01f || pressed -> lerp(Cd.Amber, WhiteCyan, f.coerceIn(0f, 1f)).copy(alpha = (0.15f + 0.8f * f).coerceIn(0f, 0.95f))
                    else -> Color.Transparent
                },
                RoundedCornerShape(3.dp),
            )
            .pointerInput(def) {
                detectTapGestures(onPress = {
                    pressed = true
                    scope.launch { flash.snapTo(1f); flash.animateTo(0f, tween(650)) }
                    onPress()
                    try { tryAwaitRelease() } finally { pressed = false }
                })
            },
    )
}

/** Klavye üzerine biner: açılış dalgası, mod/parlaklık karartması, kapanış kor rengi. */
@Composable
fun KeyboardLightOverlay(modifier: Modifier, light: KeyboardLight) {
    val t = rememberInfiniteTransition(label = "kbBreath")
    val breath by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2300), RepeatMode.Reverse), label = "b")
    val b = light.brightness.coerceIn(0f, 1f)
    val base = (1f - b) * 0.8f
    val darkness = when (light.mode) {
        LightMode.Constant -> base
        LightMode.Breathing -> (base + (1f - breath) * 0.55f).coerceAtMost(0.92f)
        LightMode.Reactive -> (0.38f + base * 0.55f).coerceAtMost(0.92f)
        LightMode.Stealth -> 0.88f
    }
    Canvas(modifier) {
        fun gray(d: Float): Color { val g = (1f - d).coerceIn(0.06f, 1f); return Color(g, g, g, 1f) }
        val out = gray(0.88f)
        val lit = gray(darkness)
        if (light.darkFrom >= light.litUpTo || light.litUpTo <= 0f) {
            drawRect(out, blendMode = BlendMode.Multiply)
            return@Canvas
        }
        val p1 = light.darkFrom.coerceIn(0f, 1f)
        val p2 = light.litUpTo.coerceIn(0f, 1f)
        val p0 = (p1 - 0.05f).coerceIn(0f, p1)
        val p3 = (p2 + 0.06f).coerceIn(p2, 1f)
        drawRect(
            Brush.horizontalGradient(
                colorStops = arrayOf(0f to out, p0 to out, p1 to lit, p2 to lit, p3 to out, 1f to out),
            ),
            blendMode = BlendMode.Multiply,
        )
        if (light.ember > 0f) {
            val e = light.ember.coerceIn(0f, 1f)
            drawRect(Color(1f, 1f - 0.65f * e, 1f - 0.7f * e, 1f), blendMode = BlendMode.Multiply)
        }
        // dalga yüzü: cyan çizgi
        if (light.litUpTo in 0.02f..1.15f) {
            val cx = light.litUpTo * size.width
            drawRect(
                Brush.horizontalGradient(
                    listOf(Color.Transparent, Cd.Cyan.copy(alpha = 0.55f), Cd.Amber.copy(alpha = 0.25f), Color.Transparent),
                    cx - size.width * 0.12f, cx + size.width * 0.03f,
                ),
                blendMode = BlendMode.Plus,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Fiziksel kontrol paneli: referanstaki D-Pad / HOME / KİLİTLE / CİHAZI İNCELE üzerinde gerçek dokunuş bölgeleri
// ---------------------------------------------------------------------------------------------

private enum class Zone { Up, Down, Left, Right, Ok }

/** Ortası (340,1452), dış yarıçapı ~205 olan referans D-Pad'in üstünde 4 yön + OK. */
@Composable
fun ArtDPad(g: StageGeo, onKey: (DeckKey) -> Unit) {
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    var pressed by remember { mutableStateOf<Zone?>(null) }
    val rad = 205f
    Box(
        Modifier
            .disc(g, 340f, 1452f, rad)
            .pointerInput(Unit) {
                detectTapGestures(onPress = { pos ->
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val dx = pos.x - c.x
                    val dy = pos.y - c.y
                    val r = hypot(dx, dy) / (size.width / 2f)
                    val zone = when {
                        r < 0.36f -> Zone.Ok
                        else -> {
                            val a = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                            when {
                                a >= -135f && a < -45f -> Zone.Up
                                a >= -45f && a < 45f -> Zone.Right
                                a >= 45f && a < 135f -> Zone.Down
                                else -> Zone.Left
                            }
                        }
                    }
                    fun fire() = onKey(
                        when (zone) {
                            Zone.Up -> DeckKey.Up
                            Zone.Down -> DeckKey.Down
                            Zone.Left -> DeckKey.Left
                            Zone.Right -> DeckKey.Right
                            Zone.Ok -> DeckKey.Ok
                        },
                    )
                    pressed = zone
                    feedback.button()
                    fire()
                    val repeat = if (zone == Zone.Up || zone == Zone.Down) scope.launch {
                        delay(380)
                        while (true) { fire(); delay(110) }
                    } else null
                    try { tryAwaitRelease() } finally { repeat?.cancel(); pressed = null }
                })
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val z = pressed ?: return@Canvas
            val r = size.width / 2f
            val hot = Cd.Amber
            if (z == Zone.Ok) {
                drawCircle(hot.copy(alpha = 0.35f), r * 0.34f, center)
                drawCircle(Cd.Cyan.copy(alpha = 0.9f), r * 0.34f, center, style = Stroke(r * 0.03f))
            } else {
                val start = when (z) { Zone.Right -> -45f; Zone.Down -> 45f; Zone.Left -> 135f; else -> -135f }
                val mid = r * 0.70f
                drawArc(
                    hot.copy(alpha = 0.33f), start + 3f, 84f, false,
                    Offset(center.x - mid, center.y - mid), Size(mid * 2, mid * 2), style = Stroke(r * 0.56f),
                )
                drawArc(
                    Cd.Cyan.copy(alpha = 0.85f), start + 6f, 78f, false,
                    Offset(center.x - r * 0.97f, center.y - r * 0.97f), Size(r * 1.94f, r * 1.94f), style = Stroke(r * 0.03f),
                )
            }
        }
    }
}

/** Yuvarlak/dikdörtgen referans düğmenin üstünde dokunma bölgesi + basılınca kenar ışığı. */
@Composable
fun ArtHit(modifier: Modifier, round: Boolean, glowOn: Boolean = true, onPress: () -> Unit) {
    val feedback = LocalFeedback.current
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier.pointerInput(Unit) {
            detectTapGestures(onPress = {
                pressed = true
                feedback.button()
                onPress()
                try { tryAwaitRelease() } finally { pressed = false }
            })
        },
    ) {
        if (pressed && glowOn) {
            Canvas(Modifier.fillMaxSize()) {
                if (round) {
                    val r = size.minDimension / 2f
                    drawCircle(Cd.Amber.copy(alpha = 0.30f), r * 1.12f, center)
                    drawCircle(Cd.Cyan.copy(alpha = 0.9f), r * 0.98f, center, style = Stroke(r * 0.06f))
                } else {
                    drawRoundRect(Cd.Amber.copy(alpha = 0.30f), Offset.Zero, size, CornerRadius(14f))
                    drawRoundRect(Cd.Cyan.copy(alpha = 0.9f), Offset.Zero, size, CornerRadius(14f), style = Stroke(4f))
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Kilitli kasa: referans görselin üstüne canlı ışıklar, OLED şerit, parmak izi ve PIN tuş takımı
// ---------------------------------------------------------------------------------------------

@Composable
fun LockedOverlay(
    g: StageGeo,
    state: CaseState,
    anim: CaseAnim,
    zoomed: Boolean,
    onZoom: (Boolean) -> Unit,
    onFingerprint: () -> Unit,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onEnter: () -> Unit,
) {
    val feedback = LocalFeedback.current
    val t = rememberInfiniteTransition(label = "locked")
    val breath by t.animateFloat(0.3f, 1f, infiniteRepeatable(tween(1900), RepeatMode.Reverse), label = "breath")
    val mix by t.animateFloat(0f, 1f, infiniteRepeatable(tween(4200), RepeatMode.Reverse), label = "mix")
    val scan by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart), label = "scan")
    val pulse = anim.pulse.value
    val alarm = anim.alarm.value
    val latch = anim.latch.value
    val err = state.error || alarm > 0.2f

    Box(Modifier.fillMaxSize()) {
        // yakınlaştırılmışken boş bir yere dokunmak uzaklaştırır
        if (zoomed) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onZoom(false) } })

        Canvas(Modifier.fillMaxSize()) {
            val k = size.width / ART_W
            fun p(x: Float, y: Float) = Offset(x * k, y * k)
            // Ay-Yıldız nefes alan kırmızı/amber parıltı; açılışta cyan
            val neon = lerp(lerp(Cd.Red, Cd.Amber, mix), Cd.Cyan, pulse)
            val ec = p(560f, 565f)
            drawCircle(
                Brush.radialGradient(listOf(neon.copy(alpha = (0.20f * breath + 0.45f * pulse).coerceAtMost(0.7f)), Color.Transparent), ec, 380f * k),
                380f * k, ec, blendMode = BlendMode.Plus,
            )
            // mandal LED'leri: kilitliyken kırmızı, açılırken cyan
            val led = lerp(Cd.Red, Cd.Cyan, (latch * 3f).coerceIn(0f, 1f))
            for (lx in listOf(248f, 878f)) {
                drawCircle(led.copy(alpha = 0.45f), 26f * k, p(lx, 1006f))
                drawCircle(led, 11f * k, p(lx, 1006f))
                drawCircle(Color.White.copy(alpha = 0.6f), 3.5f * k, p(lx - 3f, 1003f))
            }
            // parmak izi halkası
            val ring = when {
                err -> Cd.Red
                pulse > 0.1f || state.scanning -> Cd.Cyan
                else -> Cd.Amber
            }
            val a = if (state.scanning || pulse > 0f) 1f else (0.45f + 0.55f * breath)
            val tl = p(432f, 1007f)
            val sz = Size(112f * k, 151f * k)
            drawRoundRect(ring.copy(alpha = 0.18f * a), tl, sz, CornerRadius(56f * k))
            drawRoundRect(ring.copy(alpha = a), tl, sz, CornerRadius(56f * k), style = Stroke(5f * k))
            val sy = 1022f + scan * 120f
            drawLine(
                Brush.horizontalGradient(listOf(Color.Transparent, ring, Color.Transparent), 440f * k, 536f * k),
                p(440f, sy), p(536f, sy), (if (state.scanning) 4f else 2f) * k,
            )
            if (alarm > 0f) drawRect(Cd.Red.copy(alpha = 0.34f * alarm))
        }

        // OLED durum şeridi
        val stripColor = when {
            err -> Cd.Red
            pulse > 0.2f -> Cd.Cyan
            else -> Cd.Amber
        }
        Box(
            Modifier
                .rect(g, 352f, 884f, 772f, 926f)
                .background(Color(0xFF130B05), RoundedCornerShape(3.dp)),
            contentAlignment = Alignment.Center,
        ) {
            val text = if (state.entry.isNotEmpty()) {
                (0 until 8).joinToString(" ") { if (it < state.entry.length) "●" else "○" }
            } else state.message
            Text(
                text, color = stripColor, fontFamily = Mono, fontWeight = FontWeight.Bold,
                fontSize = 7.sp, maxLines = 1, softWrap = false, textAlign = TextAlign.Center,
                onTextLayout = {
                    if (it.hasVisualOverflow) com.komuta.merkezi.data.log.ErrorReporter.design(
                        "oled:$text", "KİLİT EKRANI", "OLED şeridinde metin taşıyor",
                        "Metin: \"$text\" — şerit genişliğine sığmıyor (7sp, tek satır). Mesajı kısaltın.",
                    )
                },
                style = androidx.compose.ui.text.TextStyle(
                    platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
                ),
            )
        }

        // parmak izi okuyucu: gerçek BiometricPrompt
        ArtHit(Modifier.rect(g, 430f, 1003f, 548f, 1162f), round = false, glowOn = false) {
            onZoom(false)
            onFingerprint()
        }

        // PIN tuş takımı (referanstaki tuşların üzerinde); yakınlaştırılmamışken dokunuş önce yakınlaştırır
        Box(Modifier.rect(g, 565f, 1001f, 698f, 1164f)) {
            Keypad(Modifier.fillMaxSize(), pulse > 0.2f, onDigit, onBackspace, onEnter)
            if (!zoomed) {
                Box(
                    Modifier.fillMaxSize().pointerInput(Unit) {
                        detectTapGestures(onTap = { feedback.button(); onZoom(true) })
                    },
                )
            }
        }
    }
}

private val padKeys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "↵")

@Composable
private fun Keypad(modifier: Modifier, cyan: Boolean, onDigit: (Char) -> Unit, onBackspace: () -> Unit, onEnter: () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(1.5.dp)) {
        for (row in 0 until 4) {
            Row(Modifier.weight(1f).fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(1.5.dp)) {
                for (col in 0 until 3) {
                    val label = padKeys[row * 3 + col]
                    PadKey(label, cyan, Modifier.weight(1f).fillMaxHeight()) {
                        when (label) {
                            "⌫" -> onBackspace()
                            "↵" -> onEnter()
                            else -> onDigit(label[0])
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PadKey(label: String, cyan: Boolean, modifier: Modifier, onPress: () -> Unit) {
    val feedback = LocalFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(2.dp)
    val isEnter = label == "↵"
    val isBack = label == "⌫"
    val lit = when {
        isEnter -> Cd.Green
        isBack -> Cd.Red
        cyan -> Cd.Cyan
        else -> Cd.Amber
    }
    Box(
        modifier
            .background(
                when {
                    pressed -> Color(0xFF3A2600)
                    isEnter -> Cd.Green.copy(alpha = 0.30f).compositeOver(Color(0xFF0A140E))
                    isBack -> Cd.Red.copy(alpha = 0.16f).compositeOver(Color(0xFF14090B))
                    else -> Color(0xFF0E1013)
                },
                shape,
            )
            .border(if (isEnter) 1.dp else 0.5.dp, if (pressed) Cd.Cyan else lit.copy(alpha = if (isEnter) 0.95f else 0.35f), shape)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressed = true
                    feedback.pinKey()
                    onPress()
                    try { tryAwaitRelease() } finally { pressed = false }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (pressed) Cd.Cyan else lit, fontSize = if (isEnter) 9.sp else 7.sp, fontWeight = FontWeight.Bold, fontFamily = Mono,
            style = androidx.compose.ui.text.TextStyle(
                platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
                    alignment = androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
                    trim = androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
                ),
            ),
        )
    }
}
