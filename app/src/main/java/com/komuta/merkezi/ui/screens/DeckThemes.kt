package com.komuta.merkezi.ui.screens

import com.komuta.merkezi.ui.components.cyberdeck.motionFloat
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import com.komuta.merkezi.ui.theme.Cd
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** Orta ekranın 5 teması: ana menü ve saat ekranının duvar kağıdı + vurgu renkleri. */
enum class DeckTheme(val label: String, val accent: Color, val accent2: Color, val flag: Boolean) {
    STANDARD("STANDART", Cd.Cyan, Cd.Amber, false),
    FLAG_RED("TÜRK BAYRAĞI", Color(0xFFFF4358), Color(0xFFFFFFFF), true),
    MATRIX("HACKER MATRIX", Color(0xFF39FF88), Color(0xFFC9FFDB), false),
    CYBER("SİBER MAVİ", Cd.Cyan, Cd.Amber, false),
    AMBER_CRT("KEHRİBAR CRT", Cd.Amber, Color(0xFFFFD98A), false),
    NEON_FLAG("NEON BAYRAK", Color(0xFFFF2A4B), Cd.Cyan, true);

    val plain: Boolean get() = this == STANDARD

    companion object { fun of(i: Int): DeckTheme = entries[((i % entries.size) + entries.size) % entries.size] }
}

private val FlagRed = Color(0xFFE30A17)

private fun crescentPath(c: Offset, r: Float): Path {
    val outer = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c.x - r, c.y - r, c.x + r, c.y + r)) }
    val ri = r * 0.8f; val ci = Offset(c.x + r * 0.25f, c.y)
    val inner = Path().apply { addOval(androidx.compose.ui.geometry.Rect(ci.x - ri, ci.y - ri, ci.x + ri, ci.y + ri)) }
    return Path.combine(PathOperation.Difference, outer, inner)
}

private fun starPath(c: Offset, r: Float, rotDeg: Float): Path {
    val p = Path()
    for (i in 0 until 10) {
        val a = Math.toRadians((rotDeg - 90.0) + i * 36.0)
        val rad = if (i % 2 == 0) r else r * 0.382f
        val x = c.x + (cos(a) * rad).toFloat(); val y = c.y + (sin(a) * rad).toFloat()
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close(); return p
}

private fun hash(a: Int, b: Int): Int { var h = a * 73856093 xor b * 19349663; h = h xor (h ushr 13); h *= 1274126177; return h xor (h ushr 16) }

/** Tema duvar kağıdı (animasyonlu). Üstüne okunabilirlik için karartma uygulanır. */
@Composable
fun ThemeWallpaper(theme: DeckTheme, modifier: Modifier = Modifier, dim: Float = 0f) {
    val tr = rememberInfiniteTransition(label = "wall")
    val t by tr.motionFloat(0f, 1f, infiniteRepeatable(tween(12000, easing = LinearEasing), RepeatMode.Restart), label = "t", still = 0f)
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE } }
    Canvas(modifier) {
        when (theme) {
            DeckTheme.STANDARD -> Unit
            DeckTheme.FLAG_RED -> drawFlag(t)
            DeckTheme.MATRIX -> drawMatrix(t, paint)
            DeckTheme.CYBER -> drawCyber(t)
            DeckTheme.AMBER_CRT -> drawCrt(t, paint)
            DeckTheme.NEON_FLAG -> drawNeonFlag(t)
        }
        if (dim > 0f) drawRect(Color.Black.copy(alpha = dim))
        // okunabilirlik: kenarlara doğru koyulaşma
        drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)), center, size.maxDimension * 0.75f))
    }
}

private fun DrawScope.drawFlag(t: Float) {
    @Suppress("UNUSED_VARIABLE") val d = density
    drawRect(Brush.verticalGradient(listOf(Color(0xFFC40C1C), FlagRed, Color(0xFF8E0612))))
    val u = size.minDimension
    val c = Offset(size.width * 0.38f, size.height * 0.5f)
    val r = u * 0.34f
    val wave = sin(t * 2 * PI.toFloat()) * u * 0.004f
    drawPath(crescentPath(c + Offset(wave, 0f), r), Color.White)
    drawPath(starPath(Offset(c.x + r * 0.98f + wave, c.y), r * 0.34f, -18f), Color.White)
    // dalgalanan bayrak: ilerleyen ışık şeritleri
    val band = size.width * 0.35f
    val x = (t * (size.width + band * 2)) - band
    drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.10f), Color.Transparent), x, x + band), blendMode = BlendMode.Plus)
    drawRect(Color.Black.copy(alpha = 0.22f))
}

private fun DrawScope.drawMatrix(t: Float, paint: Paint) {
    drawRect(Color(0xFF010703))
    val colW = px(13f)
    val cols = (size.width / colW).toInt() + 1
    val rows = 16
    paint.textSize = colW * 0.95f
    val glyphs = "01ABCDEF<>/\\|=+*#ｱｲｳｴｵｶｷｸ"
    val cv = drawContext.canvas.nativeCanvas
    for (i in 0 until cols) {
        val speed = 0.5f + (hash(i, 1) and 255) / 255f * 0.9f
        val phase = (hash(i, 2) and 1023) / 1023f
        val head = ((t * speed * 3f + phase) % 1.25f) * (size.height + rows * colW) - rows * colW * 0.2f
        for (j in 0 until rows) {
            val y = head - j * colW
            if (y < -colW || y > size.height + colW) continue
            val ch = glyphs[(hash(i * 31 + j, floor(t * 40f + j * 0.7f).toInt()) and 0xFFFF) % glyphs.length]
            val a = (1f - j / rows.toFloat()).coerceIn(0f, 1f)
            paint.color = if (j == 0) android.graphics.Color.argb(255, 210, 255, 225) else android.graphics.Color.argb((a * a * 200).toInt(), 57, 255, 136)
            cv.drawText(ch.toString(), i * colW, y, paint)
        }
    }
    drawRect(Color.Black.copy(alpha = 0.25f))
}

private fun DrawScope.drawCyber(t: Float) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF030912), Color(0xFF071A2C), Color(0xFF030912))))
    val horizon = size.height * 0.52f
    val cx = size.width / 2f
    val col = Cd.Cyan
    // zemin ızgarası (perspektif)
    for (i in -10..10) {
        val x2 = cx + i * size.width * 0.16f
        drawLine(col.copy(alpha = 0.22f), Offset(cx + i * size.width * 0.02f, horizon), Offset(x2, size.height), 1.2f)
    }
    for (k in 0 until 9) {
        val f = ((k + t * 1f) % 9f) / 9f
        val y = horizon + (size.height - horizon) * f * f
        drawLine(col.copy(alpha = 0.10f + 0.25f * f), Offset(0f, y), Offset(size.width, y), 1.2f)
    }
    // HUD halkaları
    val c = Offset(cx, horizon - size.height * 0.18f)
    val R = size.minDimension * 0.28f
    drawCircle(col.copy(alpha = 0.25f), R, c, style = Stroke(1.5f))
    drawCircle(col.copy(alpha = 0.15f), R * 0.72f, c, style = Stroke(1f))
    for (k in 0 until 3) {
        val a0 = t * 360f * (if (k % 2 == 0) 1f else -1.4f) + k * 120f
        drawArc(col.copy(alpha = 0.75f), a0, 52f, false, c - Offset(R, R), Size(R * 2, R * 2), style = Stroke(3f))
    }
    drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.25f), Color.Transparent), c, R * 0.6f), R * 0.6f, c, blendMode = BlendMode.Plus)
}

private fun DrawScope.drawCrt(t: Float, paint: Paint) {
    drawRect(Color(0xFF0A0600))
    paint.textSize = px(10f)
    val lineH = px(14f)
    val cv = drawContext.canvas.nativeCanvas
    val scroll = (t * lineH * 12f) % lineH
    val rows = (size.height / lineH).toInt() + 2
    val hex = "0123456789ABCDEF"
    val shift = floor(t * 12f).toInt()
    for (r in 0 until rows) {
        val sb = StringBuilder()
        for (k in 0 until 30) { val h = hash(r + shift, k); sb.append(hex[h and 15]).append(hex[(h shr 4) and 15]).append(' ') }
        paint.color = android.graphics.Color.argb(46, 255, 176, 0)
        cv.drawText(sb.toString(), 6f, r * lineH - scroll, paint)
    }
    // tarama çizgileri + hafif titreşim
    var y = 0f
    while (y < size.height) { drawRect(Color.Black.copy(alpha = 0.22f), Offset(0f, y), Size(size.width, 1.2f)); y += 3.5f }
    val bar = ((t * 2f) % 1f) * (size.height + 80f) - 40f
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Cd.Amber.copy(alpha = 0.08f), Color.Transparent), bar - 40f, bar + 40f), Offset(0f, bar - 40f), Size(size.width, 80f), blendMode = BlendMode.Plus)
    drawRect(Cd.Amber.copy(alpha = 0.03f + 0.02f * sin(t * 40f)))
}

private fun DrawScope.drawNeonFlag(t: Float) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF04060B), Color(0xFF0B0710), Color(0xFF04060B))))
    // ince kırmızı ızgara
    val g = px(26f)
    var x = 0f
    while (x < size.width) { drawLine(Color(0xFFFF2A4B).copy(alpha = 0.06f), Offset(x, 0f), Offset(x, size.height), 1f); x += g }
    var y = 0f
    while (y < size.height) { drawLine(Color(0xFFFF2A4B).copy(alpha = 0.06f), Offset(0f, y), Offset(size.width, y), 1f); y += g }
    val u = size.minDimension
    val c = Offset(size.width * 0.38f, size.height * 0.5f)
    val r = u * 0.34f
    val pulse = 0.75f + 0.25f * sin(t * 2 * PI.toFloat() * 2f)
    val cres = crescentPath(c, r)
    val star = starPath(Offset(c.x + r * 0.98f, c.y), r * 0.34f, -18f)
    for ((w, a) in listOf(14f to 0.10f, 8f to 0.18f, 4f to 0.35f)) {
        drawPath(cres, Color(0xFFFF2A4B).copy(alpha = a * pulse), style = Stroke(w), blendMode = BlendMode.Plus)
        drawPath(star, Color(0xFFFF2A4B).copy(alpha = a * pulse), style = Stroke(w), blendMode = BlendMode.Plus)
    }
    drawPath(cres, Color(0xFFFFB3BD), style = Stroke(2f))
    drawPath(star, Color(0xFFFFB3BD), style = Stroke(2f))
    drawPath(cres, Cd.Cyan.copy(alpha = 0.14f * pulse))
    drawPath(star, Cd.Cyan.copy(alpha = 0.14f * pulse))
}

private fun DrawScope.px(dp: Float): Float = dp * density
