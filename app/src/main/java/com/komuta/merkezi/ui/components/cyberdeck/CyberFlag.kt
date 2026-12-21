package com.komuta.merkezi.ui.components.cyberdeck

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import com.komuta.merkezi.ui.theme.Cd
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Cyber tasarımlı Türk Bayrağı (Ay-Yıldız): wireframe ızgara, neon kontur, glitch kaymaları ve tarama çizgisi.
 *
 * @param draw     0..1 konturların çizilme ilerlemesi
 * @param fill     0..1 dolgu (kırmızı alan, beyaz-cyan ay-yıldız)
 * @param glitch   0..1 glitch şiddeti (renk kanalı kayması + yatay dilim kayması)
 * @param alpha    0..1 genel görünürlük (hologram sönümü için)
 * @param scan     0..1 tarama çizgisinin dikey konumu (<0 ise çizilmez)
 * @param seed     glitch dilimlerinin rastgeleliği için tohum
 */
@Composable
fun CyberFlag(
    modifier: Modifier,
    draw: Float,
    fill: Float,
    glitch: Float,
    alpha: Float,
    scan: Float,
    seed: Int,
) {
    Canvas(modifier) {
        if (alpha <= 0.01f) return@Canvas
        val unit = min(size.width / 1.5f, size.height)
        val origin = Offset((size.width - unit * 1.5f) / 2f, (size.height - unit) / 2f)
        val m = Matrix().apply {
            translate(origin.x, origin.y)
            scale(unit, unit)
        }
        val field = Path().apply { addRect(androidx.compose.ui.geometry.Rect(0f, 0f, 1.5f, 1f)) }.also { it.transform(m) }
        val outer = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(0.5f - 0.25f, 0.5f - 0.25f), Size(0.5f, 0.5f))) }
        val innerC = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(0.5f + 0.0625f - 0.2f, 0.5f - 0.2f), Size(0.4f, 0.4f))) }
        val crescent = Path.combine(PathOperation.Difference, outer, innerC).also { it.transform(m) }
        val star = starPath(0.5f + 0.2563f + 0.125f, 0.5f, 0.125f).also { it.transform(m) }

        fun layers(dx: Float, tint: Color?, includeFill: Boolean) {
            translate(dx, 0f) {
                if (includeFill && fill > 0f) {
                    drawPath(field, Brush.linearGradient(listOf(Color(0xFF7A0017).copy(alpha = fill * 0.55f * alpha), Color(0xFF2A0008).copy(alpha = fill * 0.75f * alpha)), origin, origin + Offset(unit * 1.5f, unit)))
                    drawPath(crescent, (tint ?: Color(0xFFF4FBFF)).copy(alpha = fill * 0.9f * alpha))
                    drawPath(star, (tint ?: Color.White).copy(alpha = fill * alpha.coerceAtLeast(0f)))
                }
                // wireframe ızgara
                val gridP = (draw * 1.4f).coerceIn(0f, 1f)
                if (gridP > 0f) {
                    val lineColor = (tint ?: Cd.Cyan).copy(alpha = 0.14f * alpha)
                    for (i in 1 until 15) {
                        val x = origin.x + unit * 1.5f * i / 15f
                        drawLine(lineColor, Offset(x, origin.y), Offset(x, origin.y + unit * gridP), 1f)
                    }
                    for (j in 1 until 10) {
                        val y = origin.y + unit * j / 10f
                        drawLine(lineColor, Offset(origin.x, y), Offset(origin.x + unit * 1.5f * gridP, y), 1f)
                    }
                }
                neon(field, tint ?: Cd.Cyan, draw, alpha, unit * 0.012f)
                neon(crescent, tint ?: Cd.Red, draw, alpha, unit * 0.016f)
                neon(star, tint ?: Color.White, draw, alpha, unit * 0.016f)
            }
        }

        // renk kanalı kayması
        val g = glitch * unit * 0.03f
        if (glitch > 0.02f) {
            layers(-g, Color(0xFF00E5FF).copy(alpha = 0.7f), false)
            layers(g, Color(0xFFFF2A4B).copy(alpha = 0.7f), false)
        }
        // yatay dilim kayması
        if (glitch > 0.05f) {
            val rnd = Random(seed)
            repeat(3) {
                val top = origin.y + rnd.nextFloat() * unit * 0.9f
                val hh = unit * (0.03f + rnd.nextFloat() * 0.06f)
                val dx = (rnd.nextFloat() - 0.5f) * unit * 0.25f * glitch
                clipRect(origin.x - unit * 0.3f, top, origin.x + unit * 1.8f, top + hh) { layers(dx, null, true) }
            }
        }
        layers(0f, null, true)

        // tarama çizgisi
        if (scan in 0f..1f) {
            val y = origin.y + unit * scan
            drawLine(Brush.horizontalGradient(listOf(Color.Transparent, Cd.Cyan.copy(alpha = 0.9f * alpha), Color.Transparent), origin.x, origin.x + unit * 1.5f), Offset(origin.x, y), Offset(origin.x + unit * 1.5f, y), 3f)
            drawRect(Brush.verticalGradient(listOf(Cd.Cyan.copy(alpha = 0.12f * alpha), Color.Transparent), y, y + unit * 0.12f), Offset(origin.x, y), Size(unit * 1.5f, unit * 0.12f))
        }
    }
}

private fun starPath(cx: Float, cy: Float, r: Float): Path {
    val inner = r * 0.382f
    return Path().apply {
        for (i in 0 until 10) {
            val ang = PI + i * PI / 5.0
            val rad = if (i % 2 == 0) r else inner
            val x = cx + (rad * cos(ang)).toFloat()
            val y = cy + (rad * sin(ang)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
}

private fun DrawScope.neon(path: Path, color: Color, progress: Float, alpha: Float, width: Float) {
    if (progress <= 0f) return
    val shown = if (progress >= 0.999f) path else Path().also {
        val pm = PathMeasure()
        pm.setPath(path, false)
        pm.getSegment(0f, pm.length * progress, it, true)
    }
    val round = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawPath(shown, color.copy(alpha = 0.10f * alpha), style = Stroke(width * 7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(shown, color.copy(alpha = 0.25f * alpha), style = Stroke(width * 3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(shown, color.copy(alpha = alpha), style = round)
}
