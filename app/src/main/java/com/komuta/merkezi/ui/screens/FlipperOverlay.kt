package com.komuta.merkezi.ui.screens

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import com.komuta.merkezi.data.flipper.FlipperScreenReader
import com.komuta.merkezi.data.flipper.ScreenText

internal const val FLIPPER_LCD_BG = 0xFFFF8C1A.toInt()
internal const val FLIPPER_LCD_FG = 0xFF1A0A00.toInt()

/**
 * Büyütülmüş Flipper ekranının üstüne, tanınan İngilizce yazıları kapatıp Türkçelerini çizer.
 * [width] 128 LCD pikselinin ekrandaki genişliğidir; boş alan varsa yazı oraya taşar, yoksa daralır.
 */
internal fun drawTurkishOverlay(canvas: Canvas, width: Float, pixels: BooleanArray, texts: List<ScreenText>) {
    val scale = width / FlipperScreenReader.W
    val fill = Paint()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    for (t in texts) {
        if (t.turkish == t.source) continue
        paint.typeface = Typeface.create("sans-serif-condensed", if (t.primary || t.inverted) Typeface.BOLD else Typeface.NORMAL)
        paint.textSize = (if (t.primary) 10f else 9.4f) * scale
        paint.textScaleX = 1f
        val top = (t.baseline - 9).coerceAtLeast(0)
        val bottom = (t.baseline + 2).coerceAtMost(FlipperScreenReader.H)

        fun free(x: Int) = x in 0 until FlipperScreenReader.W && (top until bottom).all { pixels[it * FlipperScreenReader.W + x] == t.inverted }
        var left = (t.x - 1).coerceAtLeast(0)
        var right = (t.x + t.width + 1).coerceAtMost(FlipperScreenReader.W)
        val need = paint.measureText(t.turkish) / scale + 1
        // Liste satırları soldan hizalıdır; kutu içindeki ve ortadaki yazılar ortalı kalır
        val centered = t.buttonKey != null || t.x > LIST_TEXT_X
        if (centered) {
            while (right - left < need && free(right) && free(right + 1) && free(left - 1) && free(left - 2)) {
                left--
                right++
            }
        }
        while (right - left < need && free(right) && free(right + 1)) right++
        while (right - left < need && free(left - 1) && free(left - 2)) left--

        val available = (right - left - 0.5f) * scale
        val natural = paint.measureText(t.turkish)
        if (natural > available) {
            val squeeze = available / natural
            paint.textScaleX = squeeze.coerceAtLeast(MIN_SQUEEZE)
            if (squeeze < MIN_SQUEEZE) paint.textSize *= squeeze / MIN_SQUEEZE
        }
        fill.color = if (t.inverted) FLIPPER_LCD_FG else FLIPPER_LCD_BG
        canvas.drawRect(left * scale, top * scale, right * scale, bottom * scale, fill)
        paint.color = if (t.inverted) FLIPPER_LCD_BG else FLIPPER_LCD_FG
        val textWidth = paint.measureText(t.turkish)
        val x = if (centered) {
            ((t.x + t.width / 2f) * scale - textWidth / 2).coerceIn(left * scale, maxOf(left * scale, right * scale - textWidth))
        } else {
            (left + 0.5f) * scale
        }
        canvas.drawText(t.turkish, x, t.baseline * scale, paint)
    }
}

private const val MIN_SQUEEZE = 0.65f
private const val LIST_TEXT_X = 8

/** Dokunulan LCD noktasındaki yazı: aynı satırda tek yazı varsa satırın her yeri onu seçer. */
internal fun textAt(texts: List<ScreenText>, x: Float, y: Float): ScreenText? {
    val row = texts.filter { y >= it.baseline - 11 && y <= it.baseline + 4 }
    val nearest = row.minByOrNull { maxOf(it.x - x, x - (it.x + it.width), 0f) } ?: return null
    val distance = maxOf(nearest.x - x, x - (nearest.x + nearest.width), 0f)
    val wholeRow = row.size == 1 && nearest.buttonKey == null
    return nearest.takeIf { wholeRow || distance <= 8 }
}
