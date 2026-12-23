package com.komuta.merkezi.ui.components.cyberdeck

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.komuta.merkezi.ui.theme.Cd
import kotlin.math.cos
import kotlin.math.sin

/** Metal kol anahtarı (toggle switch): kol yukarı = açık. */
@Composable
fun MetalToggle(label: String, on: Boolean, modifier: Modifier = Modifier, onColor: Color = Cd.Amber, onToggle: () -> Unit) {
    val feedback = LocalFeedback.current
    Column(
        modifier.pointerInput(Unit) { detectTapGestures(onTap = { feedback.toggle(); onToggle() }) },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(width = 34.dp, height = 46.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                val c = Offset(size.width / 2, size.height / 2)
                drawRoundRect(
                    Brush.verticalGradient(listOf(Color(0xFF9AA1A8), Color(0xFF3A3F44))),
                    topLeft = Offset(2f, 2f), size = androidx.compose.ui.geometry.Size(size.width - 4f, size.height - 4f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f),
                )
                drawRoundRect(Color(0xFF0B0E12), Offset(7f, 7f), androidx.compose.ui.geometry.Size(size.width - 14f, size.height - 14f), androidx.compose.ui.geometry.CornerRadius(8f))
                // gövde deliği ve kol
                val tipY = if (on) c.y - size.height * 0.30f else c.y + size.height * 0.30f
                drawLine(Color(0xFF1B1E22), c, Offset(c.x, tipY), 9f, StrokeCap.Round)
                drawLine(Brush.horizontalGradient(listOf(Color(0xFFE6EAEE), Color(0xFF7D848B))), c, Offset(c.x, tipY), 6f, StrokeCap.Round)
                drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFA7AEB5), Color(0xFF50565C)), Offset(c.x - 2f, tipY - 2f), 9f), 6f, Offset(c.x, tipY))
                drawCircle(Cd.BrassDark, 5f, c)
                drawCircle(if (on) onColor else Color(0xFF3A2A0A), 2.4f, Offset(size.width - 7f, 9f))
            }
        }
        Text(label, color = Cd.TextDim, fontSize = 7.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

/** Dönen pirinç kadran: her dokunuşta bir kademe ilerler (dairesel kadran tıkırtısı). */
@Composable
fun BrassKnob(label: String, steps: Int, index: Int, modifier: Modifier = Modifier, onStep: () -> Unit) {
    val feedback = LocalFeedback.current
    Column(modifier.pointerInput(Unit) { detectTapGestures(onTap = { feedback.dial(); onStep() }) }, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(46.dp)) {
            val c = center
            val r = size.minDimension / 2
            // kademe işaretleri
            for (i in 0 until steps) {
                val a = Math.toRadians((-135.0 + 270.0 * i / (steps - 1).coerceAtLeast(1)))
                val on = i <= index
                drawLine(
                    if (on) Cd.Amber else Color(0xFF4A3A18),
                    c + Offset(cos(a).toFloat(), sin(a).toFloat()) * (r * 0.86f),
                    c + Offset(cos(a).toFloat(), sin(a).toFloat()) * (r * 1.0f), 2.2f, StrokeCap.Round,
                )
            }
            drawCircle(Color.Black.copy(alpha = 0.6f), r * 0.78f, c + Offset(0f, 2f))
            rotate(-135f + 270f * index / (steps - 1).coerceAtLeast(1), c) {
                drawCircle(Brush.linearGradient(listOf(Cd.BrassLight, Cd.Brass, Cd.BrassDark), Offset.Zero, Offset(size.width, size.height)), r * 0.74f, c)
                // tırtıklı kenar
                for (i in 0 until 24) {
                    val a = Math.toRadians(i * 15.0)
                    drawLine(Color.Black.copy(alpha = 0.35f), c + Offset(cos(a).toFloat(), sin(a).toFloat()) * (r * 0.66f), c + Offset(cos(a).toFloat(), sin(a).toFloat()) * (r * 0.74f), 1.4f)
                }
                drawLine(Color(0xFF1B1408), c - Offset(0f, r * 0.2f), c - Offset(0f, r * 0.62f), 3f, StrokeCap.Round)
            }
        }
        Text(label, color = Cd.TextDim, fontSize = 7.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

/** Büyük, ışıklı kehribar CİHAZI İNCELE düğmesi. */
@Composable
fun InspectButton(modifier: Modifier, glow: Float, active: Boolean, onClick: () -> Unit) {
    val feedback = LocalFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val pulse by rememberInfiniteTransition(label = "inspect").motionFloat(
        0.55f, 1f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "pulse",
    )
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .height(62.dp)
            .drawBehind {
                drawRoundRect(
                    Brush.radialGradient(listOf(Cd.Amber.copy(alpha = 0.35f * glow * pulse), Color.Transparent), center, size.maxDimension * 0.7f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(30f),
                )
            }
            .padding(horizontal = 4.dp, vertical = 3.dp)
            .offset(y = if (pressed) 2.dp else 0.dp)
            .background(Brush.linearGradient(listOf(Cd.BrassLight, Cd.Brass, Cd.BrassDark)), shape)
            .padding(4.dp)
            .background(Color(0xFF241B08), shape)
            .padding(3.dp)
            .background(
                Brush.verticalGradient(
                    if (pressed || active) listOf(Color(0xFFFFD36B), Color(0xFFFF9500)) else listOf(Color(0xFFFFC233), Color(0xFFFF9500), Color(0xFFD97A00)),
                ),
                RoundedCornerShape(7.dp),
            )
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressed = true
                    feedback.button()
                    try {
                        tryAwaitRelease()
                    } finally {
                        pressed = false
                    }
                }, onTap = { onClick() })
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (active) "NORMAL GÖRÜNÜM" else "CİHAZI İNCELE",
            color = Color(0xFF3B2300),
            fontSize = 21.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.5.sp,
        )
    }
}

/** Gövde üzerindeki LED şeridi (gerçek bağlantı durumları). */
/** Mikro LED davranışı: sabit, senkron yavaş yanıp sönme (tarama) veya hızlı kırmızı yanıp sönme (uyarı). */
/** Off = söner · Dim = hazır/boşta (düşük parlaklık) · Steady = sürekli · Blink = etkinlik · Fast = hata/yoğun · Pulse = kalp atışı */
enum class LedMode { Off, Dim, Steady, Blink, Fast, Pulse }

data class LedSpec(val label: String, val mode: LedMode, val color: Color)

/**
 * Gerçek LED'ler: metal çerçeve, cam kubbe, yanınca çekirdek + hale. Parlaklık sürekli animasyonla hesaplanır
 * (yanıp sönme, kalp atışı), sadece açık/kapalı değil.
 */
@Composable
fun LedStrip(items: List<LedSpec>, glow: Float, modifier: Modifier = Modifier) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "led")
    val slow by t.motionFloat(0f, 1f, infiniteRepeatable(tween(900, easing = androidx.compose.animation.core.LinearEasing)), label = "slow", still = 0f)
    val fast by t.motionFloat(0f, 1f, infiniteRepeatable(tween(220, easing = androidx.compose.animation.core.LinearEasing)), label = "fast", still = 0f)
    val beat by t.motionFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = androidx.compose.animation.core.LinearEasing)), label = "beat", still = 0.10f)
    Canvas(modifier) {
        val n = items.size
        if (n == 0) return@Canvas
        val slot = size.width / n
        val r = (size.height * 0.34f).coerceAtMost(slot * 0.28f)
        for ((i, spec) in items.withIndex()) {
            val c = Offset(slot * (i + 0.5f), size.height / 2f)
            val level = when (spec.mode) {
                LedMode.Off -> 0f
                LedMode.Dim -> 0.32f
                LedMode.Steady -> 1f
                LedMode.Blink -> if (slow < 0.5f) 1f else 0.06f
                LedMode.Fast -> if (fast < 0.5f) 1f else 0.04f
                LedMode.Pulse -> maxOf(
                    (1f - kotlin.math.abs(beat - 0.10f) / 0.10f).coerceIn(0f, 1f),
                    0.8f * (1f - kotlin.math.abs(beat - 0.30f) / 0.10f).coerceIn(0f, 1f),
                    0.12f,
                )
            } * glow.coerceIn(0f, 1f)
            // metal çerçeve
            drawCircle(Brush.verticalGradient(listOf(Color(0xFF9AA0A8), Color(0xFF2B2F36)), c.y - r * 1.5f, c.y + r * 1.5f), r * 1.35f, c)
            drawCircle(Color(0xFF05070A), r * 1.05f, c)
            // hale
            if (level > 0.05f) {
                drawCircle(
                    Brush.radialGradient(listOf(spec.color.copy(alpha = 0.55f * level), Color.Transparent), c, r * 4.2f),
                    r * 4.2f, c, blendMode = androidx.compose.ui.graphics.BlendMode.Plus,
                )
            }
            // cam kubbe: kapalıyken koyu renkli cam
            val dome = androidx.compose.ui.graphics.lerp(spec.color.copy(alpha = 1f).let { Color(it.red * 0.18f, it.green * 0.18f, it.blue * 0.18f, 1f) }, spec.color, level)
            drawCircle(dome, r, c)
            if (level > 0.15f) drawCircle(Color.White.copy(alpha = 0.75f * level), r * 0.42f, c)
            // cam parlaması
            drawCircle(Color.White.copy(alpha = 0.28f), r * 0.28f, Offset(c.x - r * 0.35f, c.y - r * 0.38f))
        }
    }
}

/** Analog gösterge: ibre 0..1. */
@Composable
fun AnalogGauge(level: Float, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val c = Offset(size.width / 2, size.height * 0.62f)
        val r = size.width / 2
        drawCircle(Brush.verticalGradient(listOf(Cd.Titanium1, Cd.Titanium3)), r)
        drawCircle(Color(0xFFE9E0C8), r * 0.84f)
        drawCircle(Color(0xFFCFC3A5), r * 0.84f, style = Stroke(1.5f))
        for (i in 0..10) {
            val a = Math.toRadians(-150.0 + 120.0 * i / 10.0)
            val inner = if (i % 5 == 0) 0.55f else 0.68f
            drawLine(
                if (i >= 8) Color(0xFFB3261E) else Color(0xFF3B3320),
                c + Offset(cos(a).toFloat(), sin(a).toFloat()) * (r * inner * 1.1f),
                c + Offset(cos(a).toFloat(), sin(a).toFloat()) * (r * 0.78f), 1.4f,
            )
        }
        val a = Math.toRadians(-150.0 + 120.0 * level.coerceIn(0f, 1f))
        drawLine(Color(0xFFB3261E), c, c + Offset(cos(a).toFloat(), sin(a).toFloat()) * (r * 0.8f), 2f, StrokeCap.Round)
        drawCircle(Color(0xFF2A2A2A), 3f, c)
    }
}

enum class PowerLight { StandbyBreath, BootPulse, OnSteady }

/** Klavye güvertesindeki fiziksel görünümlü güç tuşu: kapalıyken nefes alan kırmızı/kehribar, açıkken sabit cyan. */
@Composable
fun PowerButton(light: PowerLight, glow: Float, modifier: Modifier = Modifier, onPress: () -> Unit) {
    val feedback = LocalFeedback.current
    var pressed by remember { mutableStateOf(false) }
    // Kilitlemeli (latching) tuş: sistem açıkken içeride kalır, kapanınca yay gibi eski yüksekliğine döner.
    val isOn = light != PowerLight.StandbyBreath
    val sink by androidx.compose.animation.core.animateFloatAsState(
        if (pressed || isOn) 1f else 0f,
        if (pressed || isOn) androidx.compose.animation.core.tween(70)
        else androidx.compose.animation.core.spring(dampingRatio = 0.32f, stiffness = 520f),
        label = "pwrSink",
    )
    val onNow by androidx.compose.runtime.rememberUpdatedState(isOn)
    val t = rememberInfiniteTransition(label = "power")
    val breath by t.motionFloat(0.25f, 1f, infiniteRepeatable(tween(1700), RepeatMode.Reverse), label = "breath")
    val fast by t.motionFloat(0.3f, 1f, infiniteRepeatable(tween(260), RepeatMode.Reverse), label = "fast")
    val mix by t.motionFloat(0f, 1f, infiniteRepeatable(tween(3400), RepeatMode.Reverse), label = "mix", still = 0.5f)
    val color = when (light) {
        PowerLight.StandbyBreath -> androidx.compose.ui.graphics.lerp(Cd.Red, Cd.Amber, mix)
        PowerLight.BootPulse -> Cd.Amber
        PowerLight.OnSteady -> Cd.Cyan
    }
    val level = when (light) {
        PowerLight.StandbyBreath -> breath
        PowerLight.BootPulse -> fast
        PowerLight.OnSteady -> 1f
    }
    Canvas(
        modifier.pointerInput(Unit) {
            detectTapGestures(onPress = {
                pressed = true
                if (onNow) feedback.powerPop() else feedback.powerLatch()
                try {
                    tryAwaitRelease()
                } finally {
                    pressed = false
                }
            }, onTap = { onPress() })
        },
    ) {
        // Referanstaki cam güç tuşunun (perspektifle basık elips) üstünde yalnızca simge ve ışık çizilir.
        val c = center
        val p = size.width / 76f
        val sc = 1f - 0.08f * sink
        val gc = c + Offset(0f, 1.6f * p * sink)
        withTransform({ scale(1f, 0.72f, pivot = gc) }) {
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.34f * level * glow.coerceAtLeast(0.5f)), Color.Transparent), gc, 36f * p), 36f * p, gc, blendMode = androidx.compose.ui.graphics.BlendMode.Plus)
            val rr = 18.5f * p * sc
            val sw = 5.0f * p * sc
            val a = (0.30f + 0.70f * level).coerceIn(0f, 1f)
            val bar0 = gc - Offset(0f, rr * 1.05f)
            val bar1 = gc - Offset(0f, rr * 0.05f)
            val tl = gc - Offset(rr, rr)
            val sz = androidx.compose.ui.geometry.Size(rr * 2, rr * 2)
            drawArc(color.copy(alpha = 0.22f * a), -60f, 300f, false, tl, sz, style = Stroke(sw * 2.2f, cap = StrokeCap.Round), blendMode = androidx.compose.ui.graphics.BlendMode.Plus)
            drawLine(color.copy(alpha = 0.22f * a), bar0, bar1, sw * 2.2f, StrokeCap.Round, blendMode = androidx.compose.ui.graphics.BlendMode.Plus)
            drawArc(color.copy(alpha = a), -60f, 300f, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
            drawLine(color.copy(alpha = a), bar0, bar1, sw, StrokeCap.Round)
            drawArc(Color.White.copy(alpha = 0.35f * a), -60f, 300f, false, tl, sz, style = Stroke(sw * 0.3f, cap = StrokeCap.Round))
        }
        // içeri çökme: cam yüzey kararır, üst-sol kenarda iç gölge, alt-sağda ince kenar ışığı
        val oc = c - Offset(37f * p, 26f * p); val os = androidx.compose.ui.geometry.Size(74f * p, 52f * p)
        if (sink > 0.01f) {
            drawOval(Color.Black.copy(alpha = 0.20f * sink), oc, os)
            drawArc(Color.Black.copy(alpha = 0.55f * sink), 140f, 160f, false, oc, os, style = Stroke(3.2f * p))
            drawArc(Color.White.copy(alpha = 0.18f * sink), -40f, 140f, false, oc - Offset(0.8f * p, 0.8f * p), os, style = Stroke(1.1f * p))
        }
    }
}

/** Ayrı, dairesel fırçalanmış titanyum/pirinç düğme (HOME). */
@Composable
fun RoundMetalButton(label: String, size: Dp, glow: Float, modifier: Modifier = Modifier, padlock: Boolean = false, onPress: () -> Unit) {
    val feedback = LocalFeedback.current
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier
            .size(size)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressed = true
                    feedback.button()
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
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2f
            drawCircle(Color.Black.copy(alpha = 0.6f), r, center + Offset(0f, r * 0.05f))
            drawCircle(Brush.linearGradient(listOf(Cd.BrassLight, Cd.Brass, Cd.BrassDark), Offset.Zero, Offset(this.size.width, this.size.height)), r * 0.98f, center)
            drawCircle(Color(0xFF1B1408), r * 0.84f, center)
            drawCircle(
                Brush.linearGradient(
                    if (pressed) listOf(Color(0xFF8A5A12), Color(0xFF3B2606)) else listOf(Color(0xFFDDE1E5), Color(0xFF8E959C), Color(0xFF50565C)),
                    Offset(center.x - r, center.y - r), Offset(center.x + r, center.y + r),
                ),
                r * 0.78f, center,
            )
            if (pressed) {
                drawCircle(Cd.Amber.copy(alpha = 0.3f * (0.4f + glow)), r * 0.78f, center)
                // basılıyken sıcak kehribar/cyan kenar ışığı
                drawCircle(Cd.Amber.copy(alpha = 0.35f), r * 1.18f, center)
                drawCircle(Cd.Cyan.copy(alpha = 0.9f), r * 1.02f, center, style = Stroke(r * 0.07f))
            }
            if (padlock) {
                val c = center
                val bw = r * 0.62f
                val bh = r * 0.46f
                val col = Color(0xFF23262A)
                drawArc(col, 180f, 180f, false, Offset(c.x - bw * 0.34f, c.y - bh * 1.1f), androidx.compose.ui.geometry.Size(bw * 0.68f, bh * 1.2f), style = Stroke(r * 0.1f))
                drawRoundRect(col, Offset(c.x - bw / 2f, c.y - bh * 0.35f), androidx.compose.ui.geometry.Size(bw, bh), androidx.compose.ui.geometry.CornerRadius(r * 0.08f))
                drawCircle(Cd.Amber, r * 0.06f, Offset(c.x, c.y - bh * 0.05f))
            }
        }
        if (!padlock) Text(label, color = Color(0xFF23262A), fontSize = (size.value * 0.19f).sp, fontWeight = FontWeight.Black)
    }
}
