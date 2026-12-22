package com.komuta.merkezi.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.komuta.merkezi.audio.Feedback
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.domain.Phase
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.Mono
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class CapIcon { Up, Down, Left, Right, Back, Home, Lock }

/**
 * Yatay görünüm: kumanda tuşları, bilgisayar klavyesi tuşları gibi tasarlanmış gerçek tuş başlıklarıdır (keycap).
 * Ekrana sabittir: çanta yakınlaştırılsa/kaydırılsa bile yerinden oynamaz. Konum ve boyutlar ekran oranından hesaplanır.
 *  - Yön tuşları: sol kenarda artı biçiminde dört ayrı tuş + OK (her biri ayrı, birbirine karışmaz)
 *  - GERİ / HOME / KİLİTLE / CİHAZI İNCELE: ekranın altındaki orta şeritte tek sıra
 * Kilit ekranında görünmez.
 */
@Composable
fun ControlKeys(
    sw: Dp, sh: Dp, lid: Float, phase: Phase, current: DeckScreen, panelProgress: Float,
    onKey: (DeckKey) -> Unit, onLock: () -> Unit, onInspect: () -> Unit, feedback: Feedback,
) {
    if (lid <= 0.5f) return
    val vis = (((lid - 0.5f) * 2f).coerceIn(0f, 1f)) * panelProgress.coerceIn(0f, 1f)
    if (vis <= 0.01f) return

    // ---- yön tuşları (artı düzeni) ----
    val k = minOf(sh * 0.080f, sw * 0.037f)
    val gp = k * 0.10f
    val cluster = k * 3f + gp * 2f
    val ox = sw * 0.003f
    val oy = sh * 0.620f - cluster / 2f
    val step = k + gp

    // ---- orta şerit ----
    val kh = minOf(sh * 0.072f, sw * 0.032f)
    val rg = kh * 0.16f
    val inspW = kh * 3.3f
    val rowW = kh * 3f + inspW + rg * 3f
    var x = sw * 0.5025f - rowW / 2f
    val ry = sh * 0.508f - kh / 2f

    Box(Modifier.fillMaxSize().graphicsLayer { alpha = vis }) {
        KeyCap(k, k, CapIcon.Up, null, repeat = true, onPress = { onKey(DeckKey.Up) }, feedback = feedback, modifier = Modifier.offset(ox + step, oy))
        KeyCap(k, k, CapIcon.Left, null, repeat = true, onPress = { onKey(DeckKey.Left) }, feedback = feedback, modifier = Modifier.offset(ox, oy + step))
        KeyCap(k, k, null, "OK", accent = true, onPress = { onKey(DeckKey.Ok) }, feedback = feedback, modifier = Modifier.offset(ox + step, oy + step))
        KeyCap(k, k, CapIcon.Right, null, repeat = true, onPress = { onKey(DeckKey.Right) }, feedback = feedback, modifier = Modifier.offset(ox + step * 2, oy + step))
        KeyCap(k, k, CapIcon.Down, null, repeat = true, onPress = { onKey(DeckKey.Down) }, feedback = feedback, modifier = Modifier.offset(ox + step, oy + step * 2))

        KeyCap(kh, kh, CapIcon.Back, null, onPress = { onKey(DeckKey.Back) }, feedback = feedback, modifier = Modifier.offset(x, ry))
        x += kh + rg
        KeyCap(kh, kh, CapIcon.Home, null, onPress = { onKey(DeckKey.Home) }, feedback = feedback, modifier = Modifier.offset(x, ry))
        x += kh + rg
        KeyCap(kh, kh, CapIcon.Lock, null, onPress = onLock, feedback = feedback, modifier = Modifier.offset(x, ry))
        x += kh + rg
        KeyCap(
            inspW, kh, null, "CİHAZI İNCELE", accent = true, amber = true, dim = phase != Phase.Running, lit = current == DeckScreen.Inspect,
            onPress = { if (phase == Phase.Running) onInspect() else feedback.reject() }, feedback = feedback,
            modifier = Modifier.offset(x, ry),
        )
    }
}

/** Tek bir bilgisayar tuşu: oyuk yuva, kabartma tuş yüzü, yan kenar (derinlik); basınca yüz aşağı çöker ve amber yanar. */
@Composable
private fun KeyCap(
    w: Dp, h: Dp, glyph: CapIcon?, text: String?, modifier: Modifier = Modifier,
    repeat: Boolean = false, accent: Boolean = false, amber: Boolean = false, dim: Boolean = false, lit: Boolean = false,
    onPress: () -> Unit, feedback: Feedback,
) {
    val press by rememberUpdatedState(onPress)
    val scope = rememberCoroutineScope()
    var down by remember { mutableStateOf(false) }
    val p by animateFloatAsState(if (down) 1f else 0f, tween(if (down) 40 else 120), label = "cap")
    Box(
        modifier
            .size(w, h)
            .alpha(if (dim) 0.5f else 1f)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    down = true
                    feedback.button()
                    press()
                    var job: Job? = null
                    if (repeat) job = scope.launch { delay(420); while (true) { press(); delay(115) } }
                    try { tryAwaitRelease() } finally { job?.cancel(); down = false }
                })
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val inset = size.minDimension * 0.045f
            val depth = size.height * 0.15f
            val cr = CornerRadius(size.minDimension * 0.20f)
            // yuva (oyuk)
            drawRoundRect(Color(0xFF020304), Offset.Zero, size, CornerRadius(size.minDimension * 0.25f))
            // tuşun yan kenarı (gövde)
            val bodyTop = inset + 1f
            val bodyH = size.height - inset * 2 - 1f
            drawRoundRect(
                Brush.verticalGradient(listOf(Color(0xFF232830), Color(0xFF08090C)), bodyTop, bodyTop + bodyH),
                Offset(inset, bodyTop), Size(size.width - inset * 2, bodyH), cr,
            )
            // tuş yüzü: basınca derinlik kadar aşağı iner
            val fy = inset + depth * 0.15f + depth * 0.85f * p - depth * 0.15f
            val fh = bodyH - depth * (1f - p * 0.85f) + 0f
            val faceTop = bodyTop + (depth * 0.85f) * p
            val faceH = bodyH - depth
            val fx = inset + size.width * 0.02f
            val fw = size.width - inset * 2 - size.width * 0.04f
            val top: Color; val bot: Color
            when {
                amber -> { top = Color(0xFFF2A81E); bot = Color(0xFFB36A0A) }
                accent -> { top = Color(0xFF4A3F2A); bot = Color(0xFF241D10) }
                else -> { top = Color(0xFF3B424C); bot = Color(0xFF1C2127) }
            }
            drawRoundRect(Brush.verticalGradient(listOf(top, bot), faceTop, faceTop + faceH), Offset(fx, faceTop), Size(fw, faceH), cr)
            // üst kenar ışığı + kenarlık
            drawRoundRect(
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.42f * (1f - p)), Color.Transparent), faceTop, faceTop + faceH * 0.5f),
                Offset(fx, faceTop), Size(fw, faceH), cr, style = Stroke(size.minDimension * 0.05f),
            )
            drawRoundRect(
                (if (amber) Color(0xFFFFD27A) else Cd.Amber).copy(alpha = if (accent || amber) 0.75f else 0.38f),
                Offset(fx, faceTop), Size(fw, faceH), cr, style = Stroke(size.minDimension * 0.022f),
            )
            // basma ışıması
            if (p > 0f) {
                drawRoundRect(Cd.Amber.copy(alpha = 0.40f * p), Offset(fx, faceTop), Size(fw, faceH), cr, blendMode = BlendMode.Plus)
                drawRoundRect(Cd.Amber.copy(alpha = 0.95f * p), Offset(fx - 1f, faceTop - 1f), Size(fw + 2f, faceH + 2f), cr, style = Stroke(size.minDimension * 0.06f), blendMode = BlendMode.Plus)
            }
            if (lit) drawRoundRect(Cd.Amber.copy(alpha = 0.35f), Offset(fx, faceTop), Size(fw, faceH), cr, blendMode = BlendMode.Plus)
            if (glyph != null) {
                val c = Offset(fx + fw / 2f, faceTop + faceH / 2f)
                drawGlyph(glyph, c, minOf(fw, faceH) * 0.5f, if (p > 0.3f) Color.White else Cd.Amber)
            }
        }
        if (text != null) {
            val fontSz = (h.value * if (amber) 0.34f else 0.40f).sp
            Box(
                Modifier.fillMaxSize().graphicsLayer { translationY = size.height * 0.13f * p - size.height * 0.07f },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text, fontSize = fontSz, fontWeight = FontWeight.Bold, fontFamily = Mono, maxLines = 1,
                    color = if (amber) Color(0xFF1A1006) else if (p > 0.3f) Color.White else Cd.Amber,
                )
            }
        }
    }
}

private fun DrawScope.drawGlyph(gl: CapIcon, c: Offset, r: Float, col: Color) {
    val sw = r * 0.22f
    when (gl) {
        CapIcon.Up, CapIcon.Down, CapIcon.Left, CapIcon.Right -> {
            val s = r * 0.82f
            val path = Path().apply {
                when (gl) {
                    CapIcon.Up -> { moveTo(c.x, c.y - s); lineTo(c.x - s, c.y + s * 0.65f); lineTo(c.x + s, c.y + s * 0.65f) }
                    CapIcon.Down -> { moveTo(c.x, c.y + s); lineTo(c.x - s, c.y - s * 0.65f); lineTo(c.x + s, c.y - s * 0.65f) }
                    CapIcon.Left -> { moveTo(c.x - s, c.y); lineTo(c.x + s * 0.65f, c.y - s); lineTo(c.x + s * 0.65f, c.y + s) }
                    else -> { moveTo(c.x + s, c.y); lineTo(c.x - s * 0.65f, c.y - s); lineTo(c.x - s * 0.65f, c.y + s) }
                }
                close()
            }
            drawPath(path, col.copy(alpha = 0.28f), style = Stroke(sw * 2.4f, join = StrokeJoin.Round), blendMode = BlendMode.Plus)
            drawPath(path, col)
            drawPath(path, col, style = Stroke(sw * 0.6f, join = StrokeJoin.Round))
        }
        CapIcon.Back -> {
            val path = Path().apply {
                moveTo(c.x - r * 0.45f, c.y - r * 0.35f)
                lineTo(c.x + r * 0.25f, c.y - r * 0.35f)
                cubicTo(c.x + r * 0.75f, c.y - r * 0.35f, c.x + r * 0.75f, c.y + r * 0.45f, c.x + r * 0.25f, c.y + r * 0.45f)
                lineTo(c.x - r * 0.35f, c.y + r * 0.45f)
            }
            drawPath(path, col, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            val head = Path().apply {
                moveTo(c.x - r * 0.75f, c.y - r * 0.35f); lineTo(c.x - r * 0.30f, c.y - r * 0.78f); lineTo(c.x - r * 0.30f, c.y + r * 0.08f); close()
            }
            drawPath(head, col)
        }
        CapIcon.Home -> {
            val roof = Path().apply {
                moveTo(c.x - r * 0.85f, c.y - r * 0.05f); lineTo(c.x, c.y - r * 0.80f); lineTo(c.x + r * 0.85f, c.y - r * 0.05f)
            }
            drawPath(roof, col, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawRect(col, Offset(c.x - r * 0.52f, c.y - r * 0.08f), Size(r * 1.04f, r * 0.82f), style = Stroke(sw * 0.9f))
            drawRect(col, Offset(c.x - r * 0.14f, c.y + r * 0.22f), Size(r * 0.28f, r * 0.52f))
        }
        CapIcon.Lock -> {
            drawArc(col, 180f, 180f, false, Offset(c.x - r * 0.38f, c.y - r * 0.80f), Size(r * 0.76f, r * 0.9f), style = Stroke(sw, cap = StrokeCap.Round))
            drawRoundRect(col, Offset(c.x - r * 0.60f, c.y - r * 0.08f), Size(r * 1.20f, r * 0.92f), CornerRadius(r * 0.16f))
            drawCircle(Color(0xFF1A1006), r * 0.12f, Offset(c.x, c.y + r * 0.34f))
        }
    }
}
