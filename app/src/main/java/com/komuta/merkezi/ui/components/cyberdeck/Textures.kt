package com.komuta.merkezi.ui.components.cyberdeck

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.komuta.merkezi.ui.theme.Cd

/** Karbon fiber (twill dokuma) deseni: 8x8 piksellik bitmap'in tekrarlanması. */
@Composable
fun rememberCarbonBrush(): Brush = remember {
    val size = 8
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    for (y in 0 until size) for (x in 0 until size) {
        val cell = (((x + y) shr 1) and 1) == 0
        val base = if (cell) 0x22 else 0x0F
        val shade = base + (if (x % 2 == 0) 4 else 0)
        bmp.setPixel(x, y, android.graphics.Color.argb(255, shade, shade + 2, shade + 5))
    }
    val shader: Shader = ImageShader(bmp.asImageBitmap(), TileMode.Repeated, TileMode.Repeated)
    ShaderBrush(shader)
}

val TitaniumBrush: Brush = Brush.verticalGradient(
    listOf(Cd.Titanium1, Cd.Titanium2, Cd.Titanium3, Cd.Titanium2, Cd.Titanium4),
)
val TitaniumBrushH: Brush = Brush.horizontalGradient(
    listOf(Cd.Titanium4, Cd.Titanium2, Cd.Titanium1, Cd.Titanium2, Cd.Titanium4),
)
val BrassBrush: Brush = Brush.linearGradient(listOf(Cd.BrassLight, Cd.Brass, Cd.BrassDark))
val CopperBrush: Brush = Brush.verticalGradient(listOf(Cd.CopperLight, Cd.Copper, Cd.CopperDark))

/** Fırçalanmış titanyum yüzey: gradyan + ince yatay fırça çizgileri. */
fun Modifier.brushedTitanium(shape: Shape = RectangleShape, base: Brush = TitaniumBrush): Modifier =
    this.clip(shape).drawWithCache {
        val lines = ArrayList<Pair<Float, Float>>()
        var y = 0f
        var i = 0
        while (y < size.height) {
            lines += y to (0.03f + ((i * 37) % 9) / 120f)
            y += 2f + (i * 13) % 3
            i++
        }
        onDrawBehind {
            drawRect(base)
            for ((ly, a) in lines) {
                drawLine(Color.White.copy(alpha = a), Offset(0f, ly), Offset(size.width, ly), 1f)
            }
        }
    }

/** Karbon fiber yüzey. */
@Composable
fun Modifier.carbonFiber(shape: Shape = RectangleShape): Modifier {
    val brush = rememberCarbonBrush()
    return this.clip(shape).drawWithCache { onDrawBehind { drawRect(brush) } }
}

/** Pirinç perçin. */
fun DrawScope.rivet(center: Offset, radius: Float) {
    drawCircle(Color.Black.copy(alpha = 0.6f), radius * 1.25f, center + Offset(radius * 0.15f, radius * 0.2f))
    drawCircle(
        Brush.radialGradient(listOf(Cd.BrassLight, Cd.Brass, Cd.BrassDark), center - Offset(radius * 0.3f, radius * 0.3f), radius * 1.4f),
        radius,
        center,
    )
    drawLine(Cd.BrassDark, center - Offset(radius * 0.6f, 0f), center + Offset(radius * 0.6f, 0f), radius * 0.25f)
}

