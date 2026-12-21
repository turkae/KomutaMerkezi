package com.komuta.merkezi.ui.components.cyberdeck

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.ui.theme.Cd

/** Cyberdeck bölgelerinin (gövde genişliğine oranlı) yerleşim sabitleri. Zoom hesapları da bunları kullanır. */
object DeckLayout {
    // x, y, w, h (oran)
    val centerScreen = floatArrayOf(0.228f, 0.038f, 0.544f, 0.50f)
    val leftScreen = floatArrayOf(0.050f, 0.075f, 0.140f, 0.460f)
    val rightScreen = floatArrayOf(0.810f, 0.075f, 0.140f, 0.460f)
    val keyboard = floatArrayOf(0.197f, 0.640f, 0.576f, 0.205f)
}

private fun Modifier.at(s: Dp, r: FloatArray): Modifier =
    this.offset(s * r[0], s * r[1]).size(s * r[2], s * r[3])

/**
 * Üçlü katlanır ekranlı, karbon fiber + fırçalanmış titanyum gövdeli, bakır ısı borulu Cyberdeck PC.
 * Gövde Canvas ile çizilir; ekranlar, klavye ve anahtarlar gerçek etkileşimli Compose bileşenleridir.
 */
@Composable
fun DeckChassis(
    modifier: Modifier,
    leds: List<Triple<String, Boolean, Color>>,
    glow: Float,
    powerLight: PowerLight,
    onPower: () -> Unit,
    left: @Composable BoxScope.() -> Unit,
    center: @Composable BoxScope.() -> Unit,
    right: @Composable BoxScope.() -> Unit,
    keyboard: @Composable BoxScope.() -> Unit,
) {
    val carbon = rememberCarbonBrush()
    BoxWithConstraints(modifier) {
        val s = maxWidth
        Canvas(Modifier.fillMaxSize()) { drawDeckBody(carbon, glow) }

        Box(Modifier.at(s, DeckLayout.leftScreen), content = left)
        Box(Modifier.at(s, DeckLayout.centerScreen), content = center)
        Box(Modifier.at(s, DeckLayout.rightScreen), content = right)
        Box(Modifier.at(s, DeckLayout.keyboard), content = keyboard)

        // güç tuşu (klavye güvertesinin sağ üst köşesi) + LED şeridi
        PowerButton(powerLight, glow, Modifier.offset(s * 0.848f, s * 0.628f).size(s * 0.082f), onPower)
        LedStrip(leds, glow, Modifier.offset(s * 0.07f, s * 0.918f).size(s * 0.27f, s * 0.05f))
    }
}

private fun DrawScope.plate(x: Float, y: Float, w: Float, h: Float, r: Float = 6f) {
    drawRoundRect(Color.Black.copy(alpha = 0.55f), Offset(x + 2, y + 3), Size(w, h), CornerRadius(r))
    drawRoundRect(Brush.verticalGradient(listOf(Cd.Titanium2, Cd.Titanium4), y, y + h), Offset(x, y), Size(w, h), CornerRadius(r))
    drawRoundRect(Color.White.copy(alpha = 0.18f), Offset(x, y), Size(w, h), CornerRadius(r), style = Stroke(1.2f))
}

private fun DrawScope.drawDeckBody(carbon: Brush, glow: Float) {
    val w = size.width
    val h = size.height
    fun X(v: Float) = v * w
    fun Y(v: Float) = v * h

    // zemin
    drawRect(Cd.Obsidian)
    drawRect(carbon, alpha = 0.35f)

    // üst köşe plakaları
    for (flip in listOf(false, true)) {
        val p = Path().apply {
            if (!flip) { moveTo(0f, 0f); lineTo(X(0.17f), 0f); lineTo(X(0.10f), Y(0.035f)); lineTo(X(0.035f), Y(0.035f)); lineTo(0f, Y(0.11f)) }
            else { moveTo(w, 0f); lineTo(X(0.83f), 0f); lineTo(X(0.90f), Y(0.035f)); lineTo(X(0.965f), Y(0.035f)); lineTo(w, Y(0.11f)) }
            close()
        }
        drawPath(p, Brush.linearGradient(listOf(Cd.Titanium1, Cd.Titanium3), Offset(0f, 0f), Offset(w * 0.2f, h * 0.1f)))
        drawPath(p, Color.White.copy(alpha = 0.2f), style = Stroke(1.2f))
        rivet(Offset(if (flip) X(0.945f) else X(0.055f), Y(0.017f)), w * 0.007f)
    }
    // üst orta karbon plaka
    val top = Path().apply { moveTo(X(0.30f), 0f); lineTo(X(0.70f), 0f); lineTo(X(0.66f), Y(0.014f)); lineTo(X(0.34f), Y(0.014f)); close() }
    drawPath(top, Brush.verticalGradient(listOf(Cd.Titanium2, Cd.Titanium4)))

    // ---- ekran çerçeveleri ----
    fun frame(x: Float, y: Float, fw: Float, fh: Float) {
        plate(X(x), Y(y), X(fw), Y(fh), 10f)
        drawRoundRect(Color(0xFF0A0D11), Offset(X(x) + 7, Y(y) + 7), Size(X(fw) - 14, Y(fh) - 14), CornerRadius(7f))
    }
    frame(0.034f, 0.050f, 0.176f, 0.515f)
    frame(0.790f, 0.050f, 0.176f, 0.515f)
    frame(0.208f, 0.016f, 0.584f, 0.553f)

    // bakır borular (yan çerçevelerde)
    for (xx in listOf(0.036f, 0.964f)) {
        drawLine(CopperBrush, Offset(X(xx), Y(0.12f)), Offset(X(xx), Y(0.50f)), 4f, StrokeCap.Round)
        drawLine(Color.White.copy(alpha = 0.3f), Offset(X(xx) - 1f, Y(0.12f)), Offset(X(xx) - 1f, Y(0.50f)), 1f)
    }
    // menteşeler
    for (yy in listOf(0.13f, 0.43f)) for (xx in listOf(0.196f, 0.780f)) {
        plate(X(xx), Y(yy), X(0.024f), Y(0.075f), 3f)
        rivet(Offset(X(xx) + X(0.012f), Y(yy) + Y(0.018f)), w * 0.0045f)
        rivet(Offset(X(xx) + X(0.012f), Y(yy) + Y(0.057f)), w * 0.0045f)
    }
    // ekran altı menteşe tabanı
    for (xx in listOf(0.26f, 0.69f)) plate(X(xx), Y(0.566f), X(0.05f), Y(0.03f), 3f)

    // ---- taban gövde ----
    val body = Path().apply {
        moveTo(X(0.05f), Y(0.60f)); lineTo(X(0.95f), Y(0.60f)); lineTo(X(0.99f), Y(0.975f)); lineTo(X(0.01f), Y(0.975f)); close()
    }
    drawPath(body, Brush.linearGradient(listOf(Cd.Titanium1, Cd.Titanium3, Cd.Titanium4), Offset(0f, Y(0.6f)), Offset(w, h)))
    val inner = Path().apply {
        moveTo(X(0.065f), Y(0.612f)); lineTo(X(0.935f), Y(0.612f)); lineTo(X(0.968f), Y(0.90f)); lineTo(X(0.032f), Y(0.90f)); close()
    }
    drawPath(inner, carbon)
    drawPath(inner, Color.Black.copy(alpha = 0.25f), style = Stroke(3f))
    drawPath(body, Color.White.copy(alpha = 0.22f), style = Stroke(1.2f))
    // ön dudak
    drawRoundRect(Brush.verticalGradient(listOf(Cd.Titanium3, Cd.Titanium4), Y(0.9f), Y(0.975f)), Offset(X(0.02f), Y(0.90f)), Size(X(0.96f), Y(0.075f)), CornerRadius(4f))
    drawRoundRect(carbon, Offset(X(0.36f), Y(0.915f)), Size(X(0.28f), Y(0.05f)), CornerRadius(3f))
    // sap
    val handle = Path().apply {
        moveTo(X(0.405f), Y(0.915f)); cubicTo(X(0.41f), Y(0.865f), X(0.59f), Y(0.865f), X(0.595f), Y(0.915f))
    }
    drawPath(handle, Color(0xFF0B0B0D), style = Stroke(w * 0.022f, cap = StrokeCap.Round))
    drawPath(handle, Color.White.copy(alpha = 0.12f), style = Stroke(1.5f, cap = StrokeCap.Round))
    rivet(Offset(X(0.40f), Y(0.92f)), w * 0.008f)
    rivet(Offset(X(0.60f), Y(0.92f)), w * 0.008f)
    // mandallar
    for (xx in listOf(0.10f, 0.855f)) {
        plate(X(xx), Y(0.895f), X(0.045f), Y(0.065f), 3f)
        drawRoundRect(Color(0xFF0B0B0D), Offset(X(xx) + X(0.008f), Y(0.93f)), Size(X(0.029f), Y(0.02f)), CornerRadius(2f), style = Stroke(2f))
    }

    // ---- ısı boruları + kablo ----
    for (i in 0..2) {
        val yy = 0.633f + i * 0.0105f
        val p = Path().apply {
            moveTo(X(0.20f), Y(yy)); cubicTo(X(0.30f), Y(yy - 0.018f), X(0.42f), Y(yy + 0.020f), X(0.55f), Y(yy))
            cubicTo(X(0.62f), Y(yy - 0.008f), X(0.66f), Y(yy + 0.006f), X(0.70f), Y(yy))
        }
        drawPath(p, Color.Black.copy(alpha = 0.5f), style = Stroke(w * 0.0105f, cap = StrokeCap.Round))
        drawPath(p, CopperBrush, style = Stroke(w * 0.0085f, cap = StrokeCap.Round))
        drawPath(p, Color.White.copy(alpha = 0.35f), style = Stroke(1.2f, cap = StrokeCap.Round))
    }
    val cable = Path().apply {
        moveTo(X(0.21f), Y(0.655f)); cubicTo(X(0.35f), Y(0.60f), X(0.45f), Y(0.70f), X(0.60f), Y(0.640f))
    }
    drawPath(cable, Color(0xFF0A0A0C), style = Stroke(w * 0.012f, cap = StrokeCap.Round))
    drawPath(cable, Color(0xFF3A3A40), style = Stroke(w * 0.010f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 3f))))
    for (xx in listOf(0.26f, 0.43f)) {
        drawRoundRect(BrassBrush, Offset(X(xx), Y(0.622f)), Size(X(0.012f), Y(0.052f)), CornerRadius(2f))
    }
    // soğutma ızgarası
    for (i in 0 until 9) drawLine(Color.Black, Offset(X(0.44f) + i * X(0.018f), Y(0.572f)), Offset(X(0.44f) + i * X(0.018f), Y(0.595f)), 2f)

    // ---- sol kontrol plakası ----
    plate(X(0.045f), Y(0.640f), X(0.135f), Y(0.235f))
    drawCircle(Color.Black.copy(alpha = 0.6f), X(0.034f), Offset(X(0.112f), Y(0.696f)))
    drawCircle(Brush.radialGradient(listOf(Cd.BrassLight, Cd.Brass, Cd.BrassDark), Offset(X(0.105f), Y(0.688f)), X(0.04f)), X(0.032f), Offset(X(0.112f), Y(0.694f)))
    for (i in 0 until 14) {
        val a = Math.toRadians(i * 360.0 / 14)
        drawLine(Color.Black.copy(alpha = 0.4f), Offset(X(0.112f), Y(0.694f)) + Offset(kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat()) * X(0.027f), Offset(X(0.112f), Y(0.694f)) + Offset(kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat()) * X(0.032f), 1.2f)
    }
    for (i in 0..2) {
        val cx = X(0.075f) + i * X(0.032f)
        drawRoundRect(Brush.horizontalGradient(listOf(Color(0xFFE4E8EC), Color(0xFF6E757C)), cx - 4, cx + 4), Offset(cx - 3.5f, Y(0.752f) + i * 3f), Size(7f, Y(0.085f) - i * 3f), CornerRadius(4f))
        drawCircle(Color(0xFFCDD2D7), 5f, Offset(cx, Y(0.752f) + i * 3f))
    }
    // ---- sağ üst: iki pirinç düğme ----
    plate(X(0.655f), Y(0.628f), X(0.125f), Y(0.060f), 4f)
    for (xx in listOf(0.69f, 0.745f)) {
        drawCircle(Brush.radialGradient(listOf(Cd.BrassLight, Cd.Brass, Cd.BrassDark), Offset(X(xx) - 3, Y(0.652f) - 3), X(0.022f)), X(0.017f), Offset(X(xx), Y(0.654f)))
    }
    // gösterge plakası
    plate(X(0.800f), Y(0.612f), X(0.150f), Y(0.110f))
    // anahtar/knob plakası
    plate(X(0.800f), Y(0.725f), X(0.150f), Y(0.075f))
    drawCircle(Brush.radialGradient(listOf(Cd.BrassLight, Cd.Brass, Cd.BrassDark), Offset(X(0.905f), Y(0.755f)), X(0.03f)), X(0.022f), Offset(X(0.905f), Y(0.762f)))
    // iz topu
    plate(X(0.800f), Y(0.808f), X(0.150f), Y(0.082f))
    drawCircle(Color.Black, X(0.034f), Offset(X(0.875f), Y(0.849f)))
    drawCircle(Brush.radialGradient(listOf(Color(0xFF6A6F77), Color(0xFF14161A), Color.Black), Offset(X(0.866f), Y(0.838f)), X(0.04f)), X(0.029f), Offset(X(0.875f), Y(0.849f)))
    // antenler
    for ((dx, dy) in listOf(0.0f to 0.0f, 0.016f to 0.01f)) {
        drawLine(Color(0xFF111316), Offset(X(0.958f + dx), Y(0.62f)), Offset(X(0.978f + dx), Y(0.50f + dy)), 5f, StrokeCap.Round)
        drawLine(Color.White.copy(alpha = 0.18f), Offset(X(0.958f + dx), Y(0.62f)), Offset(X(0.978f + dx), Y(0.50f + dy)), 1f, StrokeCap.Round)
    }
    // klavye yuvası (altında amber ışık sızıntısı)
    drawRoundRect(Color(0xFF050608), Offset(X(0.188f), Y(0.628f) + 4f), Size(X(0.594f), Y(0.228f)), CornerRadius(6f))
    drawRoundRect(Cd.Amber.copy(alpha = 0.10f * glow), Offset(X(0.188f), Y(0.628f) + 4f), Size(X(0.594f), Y(0.228f)), CornerRadius(6f), style = Stroke(3f))
    drawRoundRect(BrassBrush, Offset(X(0.188f), Y(0.628f) + 4f), Size(X(0.594f), Y(0.228f)), CornerRadius(6f), style = Stroke(1.2f))
    // taban perçinleri
    for ((xx, yy) in listOf(0.06f to 0.63f, 0.94f to 0.63f, 0.04f to 0.88f, 0.96f to 0.88f)) rivet(Offset(X(xx), Y(yy)), w * 0.006f)
}
