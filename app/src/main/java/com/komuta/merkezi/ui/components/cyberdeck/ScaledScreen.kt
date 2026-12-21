package com.komuta.merkezi.ui.components.cyberdeck

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.ui.theme.Cd

/**
 * İçeriği "sanal çözünürlükte" yerleştirir: ekran fiziksel olarak ne kadar küçük olursa olsun,
 * içerik [virtualWidth] dp genişliğindeymiş gibi düzenlenir ve tek tip ölçeklenir.
 */
@Composable
fun ScaledScreen(virtualWidth: Dp, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    BoxWithConstraints(modifier) {
        val d = LocalDensity.current
        val k = constraints.maxWidth / (virtualWidth.value * d.density)
        CompositionLocalProvider(LocalDensity provides Density(d.density * k, 1f)) {
            Box(Modifier.fillMaxSize(), content = content)
        }
    }
}

/**
 * OLED panel: koyu cam, ince çerçeve, tarama çizgileri, parlaklık kısma ve CRT aç/kapa efekti.
 * [crtX]/[crtY] 1 = tam açık; (1, ~0) = yatay ince çizgi; (0, 0) = tamamen sönük.
 */
@Composable
fun OledScreen(
    modifier: Modifier,
    virtualWidth: Dp,
    accent: Color,
    brightness: Int,
    scanlines: Boolean,
    crtX: Float,
    crtY: Float,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(5.dp)
    val lit = crtX > 0.001f
    Box(
        modifier
            .clip(shape)
            .background(Color(0xFF02060A))
            .border(0.8.dp, accent.copy(alpha = if (lit) 0.45f else 0.12f), shape),
    ) {
        if (lit) {
            Box(Modifier.fillMaxSize().graphicsLayer { scaleX = crtX; scaleY = crtY }) {
                ScaledScreen(virtualWidth, Modifier.fillMaxSize(), content)
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            if (lit && scanlines) {
                var y = 0f
                while (y < size.height) {
                    drawLine(Color.Black.copy(alpha = 0.22f), Offset(0f, y), Offset(size.width, y), 1f)
                    y += 3f
                }
            }
            if (lit) {
                drawRect(
                    Brush.radialGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)),
                        center = center,
                        radius = size.maxDimension * 0.75f,
                    ),
                )
                val dim = (100 - brightness) / 100f * 0.85f
                if (dim > 0f) drawRect(Color.Black.copy(alpha = dim))
            }
            // CRT: sönerken yatay ince beyaz çizgi
            if (lit && crtY < 0.5f) {
                val w = size.width * crtX
                val h = (3f + 10f * crtY)
                drawRect(Color.White.copy(alpha = 0.95f), Offset((size.width - w) / 2f, size.height / 2f - h / 2f), androidx.compose.ui.geometry.Size(w, h))
                drawRect(Cd.Cyan.copy(alpha = 0.25f), Offset((size.width - w) / 2f, size.height / 2f - h * 3f), androidx.compose.ui.geometry.Size(w, h * 6f))
            }
            // cam yansıması (kapalıyken de görünür)
            drawRect(
                Brush.linearGradient(
                    listOf(Color.White.copy(alpha = if (lit) 0.06f else 0.10f), Color.Transparent),
                    Offset.Zero, Offset(size.width * 0.6f, size.height * 0.5f),
                ),
            )
        }
    }
}
