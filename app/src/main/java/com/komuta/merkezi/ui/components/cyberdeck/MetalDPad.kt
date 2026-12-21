package com.komuta.merkezi.ui.components.cyberdeck

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.platform.LocalDensity
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.ui.theme.Cd
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private enum class Zone { Up, Down, Left, Right, Ok }

/** Fırçalanmış titanyum + pirinç halkalı dairesel D-Pad: ^ v < > ve ortada OK. */
@Composable
fun MetalDPad(size: Dp, glow: Float, onKey: (DeckKey) -> Unit) {
    val feedback = LocalFeedback.current
    var pressed by remember { mutableStateOf<Zone?>(null) }
    val density = LocalDensity.current

    fun fire(zone: Zone) {
        if (zone == Zone.Ok) feedback.button() else feedback.dial()
        onKey(
            when (zone) {
                Zone.Up -> DeckKey.Up
                Zone.Down -> DeckKey.Down
                Zone.Left -> DeckKey.Left
                Zone.Right -> DeckKey.Right
                Zone.Ok -> DeckKey.Ok
            },
        )
    }

    Box(Modifier.size(size)) {
        Canvas(
            Modifier
                .size(size)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val c = Offset(this.size.width / 2f, this.size.height / 2f)
                        val r = this.size.width / 2f
                        val v = down.position - c
                        val dist = hypot(v.x, v.y)
                        if (dist > r * 0.97f) return@awaitEachGesture
                        val zone = if (dist < r * 0.34f) {
                            Zone.Ok
                        } else {
                            val deg = Math.toDegrees(atan2(v.y, v.x).toDouble())
                            when {
                                deg >= -135 && deg < -45 -> Zone.Up
                                deg >= -45 && deg < 45 -> Zone.Right
                                deg >= 45 && deg < 135 -> Zone.Down
                                else -> Zone.Left
                            }
                        }
                        pressed = zone
                        fire(zone)
                        val repeatable = zone == Zone.Up || zone == Zone.Down
                        var timedOut = true
                        withTimeoutOrNull(380) {
                            waitForUpOrCancellation()
                            timedOut = false
                        }
                        if (timedOut && repeatable) {
                            while (true) {
                                fire(zone)
                                var ended = false
                                withTimeoutOrNull(110) {
                                    waitForUpOrCancellation()
                                    ended = true
                                }
                                if (ended) break
                            }
                        } else if (timedOut) {
                            waitForUpOrCancellation()
                        }
                        pressed = null
                    }
                },
        ) {
            drawDPad(pressed, glow)
        }
        // etiketler
        val s = size
        Label("OK", Alignment.Center, s, 0f, 0f, 17, density)
    }
}

@Composable
private fun Label(text: String, align: Alignment, size: Dp, fx: Float, fy: Float, sp: Int, density: androidx.compose.ui.unit.Density) {
    val px = with(density) { size.toPx() }
    val half = px / 2f
    Box(Modifier.size(size), contentAlignment = align) {
        Text(
            text,
            color = Color(0xFF23262A),
            fontSize = sp.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.offset { IntOffset((half * fx).toInt(), (half * fy).toInt()) },
        )
    }
}

private fun DrawScope.wedge(c: Offset, r0: Float, r1: Float, startDeg: Float): Path {
    val gap = 3.5f
    val outer = Rect(c - Offset(r1, r1), Size(2 * r1, 2 * r1))
    val inner = Rect(c - Offset(r0, r0), Size(2 * r0, 2 * r0))
    return Path().apply {
        arcTo(outer, startDeg + gap, 90f - 2 * gap, true)
        arcTo(inner, startDeg + 90f - gap, -(90f - 2 * gap), false)
        close()
    }
}

private fun DrawScope.chevron(c: Offset, dirDeg: Float, s: Float, color: Color) {
    val a = Math.toRadians(dirDeg.toDouble())
    val d = Offset(cos(a).toFloat(), sin(a).toFloat())
    val n = Offset(-d.y, d.x)
    val tip = c + d * s
    val p = Path().apply {
        moveTo((tip - d * s * 1.1f + n * s * 1.1f).x, (tip - d * s * 1.1f + n * s * 1.1f).y)
        lineTo(tip.x, tip.y)
        lineTo((tip - d * s * 1.1f - n * s * 1.1f).x, (tip - d * s * 1.1f - n * s * 1.1f).y)
    }
    drawPath(p, color, style = Stroke(width = s * 0.38f, cap = StrokeCap.Round))
}

private fun DrawScope.drawDPad(pressed: Zone?, glow: Float) {
    val c = center
    val r = size.width / 2f
    // dış pirinç halka
    drawCircle(Color.Black.copy(alpha = 0.6f), r, c + Offset(0f, r * 0.03f))
    drawCircle(Brush.linearGradient(listOf(Cd.BrassLight, Cd.Brass, Cd.BrassDark), Offset.Zero, Offset(size.width, size.height)), r * 0.98f, c)
    drawCircle(Color(0xFF14171B), r * 0.9f, c)
    // dört kama
    val zones = listOf(Zone.Up to -135f, Zone.Right to -45f, Zone.Down to 45f, Zone.Left to 135f)
    for ((zone, start) in zones) {
        val path = wedge(c, r * 0.30f, r * 0.87f, start)
        val on = pressed == zone
        drawPath(
            path,
            Brush.linearGradient(
                if (on) listOf(Color(0xFF8A5A12), Color(0xFF3B2606)) else listOf(Color(0xFFD7DCE1), Color(0xFF8E959C), Color(0xFF50565C)),
                Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r),
            ),
        )
        drawPath(path, Color.White.copy(alpha = 0.22f), style = Stroke(1.2f))
        if (on) drawPath(path, Cd.Amber.copy(alpha = 0.35f * (0.4f + glow)))
        val mid = Math.toRadians((start + 45f).toDouble())
        val pos = c + Offset(cos(mid).toFloat(), sin(mid).toFloat()) * (r * 0.62f)
        val dir = when (zone) {
            Zone.Up -> -90f
            Zone.Down -> 90f
            Zone.Left -> 180f
            else -> 0f
        }
        chevron(pos, dir, r * 0.075f, Color(0xFF23262A))
    }
    // OK merkez
    val okOn = pressed == Zone.Ok
    drawCircle(Color.Black.copy(alpha = 0.5f), r * 0.33f, c + Offset(0f, r * 0.02f))
    drawCircle(Brush.linearGradient(listOf(Cd.BrassLight, Cd.BrassDark), c - Offset(r, r), c + Offset(r, r)), r * 0.32f, c)
    drawCircle(
        Brush.linearGradient(
            if (okOn) listOf(Color(0xFF8A5A12), Color(0xFF3B2606)) else listOf(Color(0xFFD7DCE1), Color(0xFF8E959C), Color(0xFF5A6066)),
            c - Offset(r * 0.3f, r * 0.3f), c + Offset(r * 0.3f, r * 0.3f),
        ),
        r * 0.27f, c,
    )
    if (okOn) drawCircle(Cd.Amber.copy(alpha = 0.3f * (0.4f + glow)), r * 0.27f, c)
}
