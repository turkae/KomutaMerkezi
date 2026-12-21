package com.komuta.merkezi.ui.components.cyberdeck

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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.komuta.merkezi.ui.screens.CaseState
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.Mono
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Kapak üzerindeki canlı ışık durumu. */
data class LidLight(
    /** 0 = mandallar kilitli, 1 = açık. */
    val latch: Float = 0f,
    /** Açılış animasyonunda neon cyan titreşim 0..1. */
    val pulse: Float = 0f,
    /** Yanlış kimlik doğrulamada kırmızı alarm 0..1. */
    val alarm: Float = 0f,
)

/** Kapağın üst yarısı (karbon fiber levha + Ay-Yıldız amblemi + menteşeler). Kasanın karesinin üst %50'sini kaplar. */
@Composable
fun CaseTop(modifier: Modifier, light: LidLight) {
    val carbon = rememberCarbonBrush()
    val t = rememberInfiniteTransition(label = "lidTop")
    val breath by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(1900), RepeatMode.Reverse), label = "breath")
    val mix by t.animateFloat(0f, 1f, infiniteRepeatable(tween(4200), RepeatMode.Reverse), label = "mix")
    Canvas(modifier) {
        drawPlate(carbon, light, breath, mix, top = true)
        drawEmblem(light, breath, mix)
    }
}

/** Kasanın ön yüzü: OLED şerit, mandallar, parmak izi okuyucu ve fiziksel PIN tuş takımı. */
@Composable
fun CaseBase(
    modifier: Modifier,
    state: CaseState,
    light: LidLight,
    onFingerprint: () -> Unit,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onEnter: () -> Unit,
) {
    val carbon = rememberCarbonBrush()
    val t = rememberInfiniteTransition(label = "lidBase")
    val breath by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(1900), RepeatMode.Reverse), label = "breath")
    val mix by t.animateFloat(0f, 1f, infiniteRepeatable(tween(4200), RepeatMode.Reverse), label = "mix")
    val scan by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart), label = "scan")

    BoxWithConstraints(modifier) {
        val s = maxWidth
        Canvas(Modifier.fillMaxSize()) { drawPlate(carbon, light, breath, mix, top = false) }

        // OLED durum şeridi (kapak ile taban arasındaki dikişte)
        Box(Modifier.align(Alignment.TopCenter).padding(top = s * 0.012f)) {
            OledStrip(state, light, Modifier.width(s * 0.70f).height(s * 0.135f))
        }
        // PIN + parmak izi paneli
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = s * 0.035f).width(s * 0.60f).height(s * 0.31f),
            horizontalArrangement = Arrangement.spacedBy(s * 0.02f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(0.82f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                FingerprintReader(state, light, breath, scan, onFingerprint)
            }
            Keypad(Modifier.weight(1.18f).fillMaxHeight(), light, onDigit, onBackspace, onEnter)
        }
        Latch(left = true, light = light, modifier = Modifier.align(Alignment.TopStart).padding(start = s * 0.03f, top = s * 0.13f))
        Latch(left = false, light = light, modifier = Modifier.align(Alignment.TopEnd).padding(end = s * 0.03f, top = s * 0.13f))
    }
}

/** Titanyum çerçeve + karbon fiber levha. top=true: kapak (üst menteşeler), false: ön gövde. */
private fun DrawScope.drawPlate(carbon: Brush, light: LidLight, breath: Float, mix: Float, top: Boolean) {
    val w = size.width
    val h = size.height
    val r = 26f
    // gövde, alt/üst kenar boşlukları kapak-taban birleşimini kapatır
    drawRoundRect(
        Brush.verticalGradient(listOf(Cd.Titanium1, Cd.Titanium3, Cd.Titanium2, Cd.Titanium4)),
        Offset(6f, if (top) 6f else -r), Size(w - 12f, h + r - (if (top) 6f else 8f)), CornerRadius(r),
    )
    var y = 12f
    while (y < h - 6f) {
        drawLine(Color.White.copy(alpha = 0.035f), Offset(12f, y), Offset(w - 12f, y), 1f)
        y += 5f
    }
    val inX = 20f
    val inTop = if (top) 20f else -r
    val inH = h - inTop - (if (top) -r else 20f)
    drawRoundRect(carbon, Offset(inX, inTop), Size(w - 2 * inX, inH), CornerRadius(18f))
    drawRoundRect(Color.Black.copy(alpha = 0.55f), Offset(inX, inTop), Size(w - 2 * inX, inH), CornerRadius(18f), style = Stroke(3f))
    drawRoundRect(Color.White.copy(alpha = 0.09f), Offset(inX + 4, inTop + 4), Size(w - 2 * inX - 8, inH - 8), CornerRadius(16f), style = Stroke(1.2f))
    val edge = lerp(lerp(Cd.Red, Cd.Amber, mix), Cd.Cyan, light.pulse)
    drawRoundRect(edge.copy(alpha = 0.14f + 0.16f * breath), Offset(inX + 10, inTop + 10), Size(w - 2 * inX - 20, inH - 20), CornerRadius(14f), style = Stroke(1.4f))
    // perçinler
    val ys = if (top) listOf(0.07f, 0.93f) else listOf(0.12f, 0.92f)
    for (fy in ys) for (fx in listOf(0.035f, 0.965f)) rivet(Offset(w * fx, h * fy), 5f)
    if (top) {
        // üst menteşeler
        for (fx in listOf(0.14f, 0.86f)) {
            val hx = w * fx
            drawRoundRect(Brush.verticalGradient(listOf(Cd.Titanium1, Cd.Titanium4)), Offset(hx - w * 0.07f, 0f), Size(w * 0.14f, h * 0.075f), CornerRadius(6f))
            rivet(Offset(hx - w * 0.035f, h * 0.035f), 3.5f)
            rivet(Offset(hx + w * 0.035f, h * 0.035f), 3.5f)
        }
        // alttaki dikiş çizgisi
        drawRect(Color.Black.copy(alpha = 0.7f), Offset(0f, h - 4f), Size(w, 4f))
    } else {
        drawRect(Color.Black.copy(alpha = 0.5f), Offset(0f, 0f), Size(w, 3f))
    }
    if (light.alarm > 0f) {
        drawRoundRect(Cd.Red.copy(alpha = 0.40f * light.alarm), Offset(6f, if (top) 6f else -r), Size(w - 12f, h + r - 8f), CornerRadius(r))
        drawRoundRect(Cd.Red.copy(alpha = 0.9f * light.alarm), Offset(8f, if (top) 8f else -r), Size(w - 16f, h + r - 12f), CornerRadius(r), style = Stroke(6f))
    }
}

private fun starPath(c: Offset, outer: Float, inner: Float, rotationDeg: Float): Path {
    val p = Path()
    for (i in 0 until 10) {
        val r = if (i % 2 == 0) outer else inner
        val a = Math.toRadians((rotationDeg + i * 36.0))
        val x = c.x + (r * cos(a)).toFloat()
        val y = c.y + (r * sin(a)).toFloat()
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    return p
}

/** Fırçalanmış titanyum kabartma Ay-Yıldız + ince neon kırmızı/kehribar/cyan hatlar. */
private fun DrawScope.drawEmblem(light: LidLight, breath: Float, mix: Float) {
    val c = Offset(size.width / 2f, size.height / 2f)
    val r = minOf(size.height * 0.34f, size.width * 0.21f)
    val outer = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(c.x - r, c.y - r), Size(r * 2, r * 2))) }
    val ir = r * 0.80f
    val ic = Offset(c.x + r * 0.30f, c.y)
    val inner = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(ic.x - ir, ic.y - ir), Size(ir * 2, ir * 2))) }
    val crescent = Path.combine(PathOperation.Difference, outer, inner)
    val star = starPath(Offset(c.x + r * 0.58f, c.y), r * 0.30f, r * 0.12f, -90f + 0f)

    val neonA = lerp(lerp(Cd.Red, Cd.Amber, mix), Cd.Cyan, light.pulse)
    val neonB = lerp(lerp(Cd.Cyan, Cd.Amber, 1f - mix), Cd.Cyan, light.pulse)

    // yumuşak parlama
    drawCircle(Brush.radialGradient(listOf(neonA.copy(alpha = 0.28f * breath + 0.3f * light.pulse), Color.Transparent), c, r * 1.8f), r * 1.8f, c)

    // devre hatları (kırmızı / kehribar / cyan)
    val lineColors = listOf(Cd.Red, Cd.Amber, Cd.Cyan)
    for (i in 0 until 3) {
        val yy = c.y + (i - 1) * r * 0.42f
        val col = lerp(lineColors[i], Cd.Cyan, light.pulse).copy(alpha = 0.35f + 0.5f * breath)
        val lx = c.x - r * 1.15f
        val rx = c.x + r * 1.15f
        drawLine(col, Offset(14f, yy), Offset(lx - i * 10f, yy), 1.6f, StrokeCap.Round)
        drawLine(col, Offset(rx + i * 10f, yy), Offset(size.width - 14f, yy), 1.6f, StrokeCap.Round)
        drawCircle(col, 3.5f, Offset(14f, yy))
        drawCircle(col, 3.5f, Offset(size.width - 14f, yy))
    }

    // kabartma: gölge → titanyum dolgu → parlak kenar
    drawPath(crescent, Color.Black.copy(alpha = 0.7f), style = Stroke(r * 0.07f))
    drawPath(
        crescent,
        Brush.linearGradient(listOf(Cd.Titanium1, Cd.Titanium3, Color(0xFFD3D8DC), Cd.Titanium2), Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r)),
    )
    drawPath(star, Color.Black.copy(alpha = 0.7f), style = Stroke(r * 0.05f))
    drawPath(
        star,
        Brush.linearGradient(listOf(Color(0xFFD3D8DC), Cd.Titanium2), Offset(c.x, c.y - r), Offset(c.x + r, c.y + r)),
    )
    // neon konturlar
    drawPath(crescent, neonA.copy(alpha = 0.22f * breath + 0.2f * light.pulse), style = Stroke(r * 0.09f))
    drawPath(crescent, neonA.copy(alpha = 0.55f + 0.45f * breath), style = Stroke(2.2f))
    drawPath(star, neonB.copy(alpha = 0.25f * breath + 0.2f * light.pulse), style = Stroke(r * 0.07f))
    drawPath(star, neonB.copy(alpha = 0.55f + 0.45f * breath), style = Stroke(2f))
    // dış ince halka
    drawCircle(neonB.copy(alpha = 0.25f + 0.25f * breath), r * 1.12f, c, style = Stroke(1.2f))
    // devre düğüm noktaları
    for (k in 0 until 12) {
        val a = k * PI.toFloat() / 6f
        drawCircle(neonA.copy(alpha = 0.6f), 2f, Offset(c.x + cos(a) * r * 1.12f, c.y + sin(a) * r * 1.12f))
    }
}

@Composable
private fun OledStrip(state: CaseState, light: LidLight, modifier: Modifier) {
    val color = when {
        state.error || light.alarm > 0.2f -> Cd.Red
        light.pulse > 0.2f -> Cd.Cyan
        else -> Cd.Amber
    }
    Column(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF020406))
            .border(1.5.dp, Cd.Titanium3, RoundedCornerShape(6.dp))
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly,
    ) {
        Text(
            state.message, color = color, fontFamily = Mono, fontSize = 9.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, softWrap = false,
        )
        // girilen hane sayısı: dolu ● / boş ○ (büyük, okunur)
        Text(
            (0 until 8).joinToString(" ") { if (it < state.entry.length) "●" else "○" },
            color = color, fontFamily = Mono, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
        )
    }
}

@Composable
private fun FingerprintReader(state: CaseState, light: LidLight, breath: Float, scan: Float, onTap: () -> Unit) {
    val feedback = LocalFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val base = when {
        state.error || light.alarm > 0.2f -> Cd.Red
        light.pulse > 0.1f -> Cd.Cyan
        state.scanning -> Cd.Cyan
        else -> lerp(Cd.Amber, Cd.Cyan, if (pressed) 1f else 0f)
    }
    Canvas(
        Modifier
            .fillMaxSize()
            .aspectRatio(1f)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressed = true
                    feedback.button()
                    try { tryAwaitRelease() } finally { pressed = false }
                }, onTap = { onTap() })
            },
    ) {
        val c = center
        val r = minOf(size.width, size.height) / 2f * 0.96f
        drawCircle(Color.Black.copy(alpha = 0.6f), r, c + Offset(0f, 4f))
        drawCircle(Brush.linearGradient(listOf(Cd.Titanium1, Cd.Titanium4), Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r)), r)
        drawCircle(Color(0xFF04070A), r * 0.86f, c)
        // tarama halkası
        val a = 0.35f + 0.55f * (if (state.scanning || light.pulse > 0f) 1f else breath)
        drawCircle(base.copy(alpha = 0.14f * a), r * 0.98f, c, style = Stroke(r * 0.16f))
        drawCircle(base.copy(alpha = a), r * 0.86f, c, style = Stroke(2.5f))
        // parmak izi çizgileri
        for (i in 1..6) {
            val rr = r * (0.10f + i * 0.10f)
            val start = 200f + i * 14f
            drawArc(
                base.copy(alpha = 0.35f + 0.5f * a * (if (i % 2 == 0) 1f else 0.7f)),
                start, 255f - i * 8f, false,
                Offset(c.x - rr, c.y - rr * 1.12f), Size(rr * 2, rr * 2.24f),
                style = Stroke(r * 0.045f, cap = StrokeCap.Round),
            )
        }
        // tarama ışığı
        val sy = c.y - r * 0.8f + scan * r * 1.6f
        drawLine(
            Brush.horizontalGradient(listOf(Color.Transparent, base, Color.Transparent), c.x - r * 0.8f, c.x + r * 0.8f),
            Offset(c.x - r * 0.8f, sy), Offset(c.x + r * 0.8f, sy), if (state.scanning) 5f else 2.5f,
        )
        if (pressed) drawCircle(base.copy(alpha = 0.25f), r * 0.86f, c)
    }
}

private val padKeys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "↵")

@Composable
private fun Keypad(modifier: Modifier, light: LidLight, onDigit: (Char) -> Unit, onBackspace: () -> Unit, onEnter: () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        for (row in 0 until 4) {
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                for (col in 0 until 3) {
                    val label = padKeys[row * 3 + col]
                    PadKey(label, light, Modifier.weight(1f).fillMaxHeight()) {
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
private fun PadKey(label: String, light: LidLight, modifier: Modifier, onPress: () -> Unit) {
    val feedback = LocalFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(6.dp)
    val lit = if (light.pulse > 0.2f) Cd.Cyan else Cd.Amber
    val special = label == "↵" || label == "⌫"
    Box(
        modifier
            .background(Color.Black.copy(alpha = 0.7f), shape)
            .padding(bottom = if (pressed) 0.dp else 2.dp)
            .background(
                Brush.verticalGradient(
                    if (pressed) listOf(Color(0xFF4A3000), Color(0xFF1E1300)) else listOf(Color(0xFF30343A), Color(0xFF14171B)),
                ),
                shape,
            )
            .border(1.dp, if (pressed) Cd.Cyan.copy(alpha = 0.9f) else lit.copy(alpha = 0.25f), shape)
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
        Text(
            label,
            color = if (pressed) Cd.Cyan else lit.copy(alpha = if (special) 0.85f else 1f),
            fontSize = 17.sp, fontWeight = FontWeight.Bold, fontFamily = Mono,
        )
    }
}

/** Kenar mandalı: kilitliyken kırmızı LED, açılırken dışa doğru savrulur ve LED cyan olur. */
@Composable
private fun Latch(left: Boolean, light: LidLight, modifier: Modifier) {
    val led = lerp(Cd.Red, Cd.Cyan, (light.latch * 3f).coerceIn(0f, 1f))
    Canvas(
        modifier
            .width(30.dp)
            .height(78.dp)
            .graphicsLayer {
                transformOrigin = TransformOrigin(if (left) 0f else 1f, 0.5f)
                rotationY = (if (left) -1f else 1f) * light.latch * 78f
                cameraDistance = 14f * density
                alpha = 1f - 0.35f * light.latch
            },
    ) {
        val w = size.width
        val h = size.height
        drawRoundRect(Color.Black.copy(alpha = 0.6f), Offset(2f, 5f), Size(w, h - 4f), CornerRadius(8f))
        drawRoundRect(
            Brush.horizontalGradient(if (left) listOf(Cd.Titanium2, Cd.Titanium1, Cd.Titanium3) else listOf(Cd.Titanium3, Cd.Titanium1, Cd.Titanium2)),
            Offset(0f, 0f), Size(w, h - 6f), CornerRadius(8f),
        )
        drawRoundRect(Color.White.copy(alpha = 0.25f), Offset(0f, 0f), Size(w, h - 6f), CornerRadius(8f), style = Stroke(1.2f))
        for (i in 0 until 4) {
            val yy = h * (0.46f + i * 0.1f)
            drawLine(Color.Black.copy(alpha = 0.55f), Offset(w * 0.2f, yy), Offset(w * 0.8f, yy), 2f)
        }
        val lc = Offset(w / 2f, h * 0.2f)
        drawCircle(led.copy(alpha = 0.35f + 0.25f * light.alarm), w * 0.55f, lc)
        drawCircle(led, w * 0.2f, lc)
        drawCircle(Color.White.copy(alpha = 0.6f), w * 0.07f, lc - Offset(w * 0.05f, w * 0.05f))
    }
}
