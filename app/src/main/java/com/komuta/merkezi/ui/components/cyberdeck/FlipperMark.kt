package com.komuta.merkezi.ui.components.cyberdeck

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Flipper bölümünün simgesi: bu uygulamaya özgü, sıçrayan bir yunus silueti (resmi logo değildir). */
val FlipperMark: ImageVector by lazy {
    ImageVector.Builder("FlipperMark", 24.dp, 24.dp, 24f, 24f).apply {
        // EvenOdd: göz, gövdeden oyulur
        path(fill = SolidColor(Color.White), pathFillType = PathFillType.EvenOdd) {
            moveTo(23f, 12.4f)
            curveTo(21.4f, 12f, 20.3f, 11.6f, 19.5f, 10.5f)
            curveTo(17.9f, 8.1f, 15.4f, 6.6f, 12.4f, 6.8f)
            curveTo(11.6f, 4.8f, 10f, 3.4f, 7.6f, 3f)
            curveTo(8.5f, 4.7f, 8.8f, 6.3f, 8.3f, 8.1f)
            curveTo(5.6f, 9.8f, 4f, 12.5f, 3.9f, 15.6f)
            curveTo(2.7f, 15.9f, 1.6f, 16.8f, 1f, 18.4f)
            curveTo(2.5f, 18.1f, 3.6f, 18.2f, 4.5f, 18.9f)
            curveTo(4.6f, 20f, 5.4f, 21f, 6.9f, 21.6f)
            curveTo(7.1f, 19.9f, 6.9f, 18.5f, 6.3f, 17.3f)
            curveTo(6.6f, 15f, 7.9f, 13.3f, 9.9f, 12.4f)
            curveTo(10.2f, 14.3f, 11.4f, 15.8f, 13.4f, 16.6f)
            curveTo(13.1f, 15.1f, 13.2f, 13.7f, 13.9f, 12.4f)
            curveTo(15.6f, 12.3f, 17.1f, 12.9f, 18.6f, 13.5f)
            curveTo(20.2f, 14.1f, 21.9f, 13.7f, 23f, 12.4f)
            close()
            moveTo(17.8f, 10.1f)
            curveTo(18.3f, 10.1f, 18.7f, 10.5f, 18.7f, 11f)
            curveTo(18.7f, 11.5f, 18.3f, 11.9f, 17.8f, 11.9f)
            curveTo(17.3f, 11.9f, 16.9f, 11.5f, 16.9f, 11f)
            curveTo(16.9f, 10.5f, 17.3f, 10.1f, 17.8f, 10.1f)
            close()
        }
    }.build()
}
