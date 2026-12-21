package com.komuta.merkezi.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.Mono

/**
 * Yakınlaştırılmış görünümde ekranın altına gelen kompakt kumanda şeridi: yön tuşları + OK, GERİ, HOME,
 * büyüt / küçült ve 1× (zoomsuz hale dön). Alttaki asıl kumanda paneli zoomda ekranı kapladığı için bunun yerine çıkar.
 */
@Composable
fun ZoomControlBar(
    modifier: Modifier = Modifier,
    onKey: (DeckKey) -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onReset: () -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0x00060A10), Color(0xF2060A10), Color(0xFA05080D))))
            .navigationBarsPadding()
            .padding(start = 14.dp, end = 14.dp, top = 22.dp, bottom = 10.dp)
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            // yön tuşları
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BarKey("▲", 46.dp, Cd.Amber) { onKey(DeckKey.Up) }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    BarKey("◀", 46.dp, Cd.Amber) { onKey(DeckKey.Left) }
                    BarKey("OK", 46.dp, Cd.Cyan, bold = true) { onKey(DeckKey.Ok) }
                    BarKey("▶", 46.dp, Cd.Amber) { onKey(DeckKey.Right) }
                }
                BarKey("▼", 46.dp, Cd.Amber) { onKey(DeckKey.Down) }
            }
            // geri / home / zoom
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BarKey("GERİ", 56.dp, Cd.Amber, small = true) { onKey(DeckKey.Back) }
                    BarKey("HOME", 56.dp, Cd.Amber, small = true) { onKey(DeckKey.Home) }
                    BarKey("1×", 56.dp, Cd.Green, bold = true) { onReset() }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BarKey("−", 56.dp, Cd.Cyan, bold = true, big = true) { onZoomOut() }
                    BarKey("+", 56.dp, Cd.Cyan, bold = true, big = true) { onZoomIn() }
                }
                Text("iki parmakla da büyütüp küçültebilirsin", fontFamily = Mono, fontSize = 8.sp, color = Cd.TextDim)
            }
        }
    }
}

@Composable
private fun BarKey(label: String, size: Dp, color: Color, bold: Boolean = false, small: Boolean = false, big: Boolean = false, onClick: () -> Unit) {
    val feedback = LocalFeedback.current
    var down by remember { mutableStateOf(false) }
    Box(
        Modifier
            .size(size)
            .background(
                Brush.radialGradient(if (down) listOf(color.copy(alpha = 0.45f), Color(0xFF10151C)) else listOf(Color(0xFF232B35), Color(0xFF0C1117))),
                if (label.length > 2 && !small) RoundedCornerShape(10.dp) else CircleShape,
            )
            .border(1.5.dp, if (down) color else color.copy(alpha = 0.7f), if (label.length > 2 && !small) RoundedCornerShape(10.dp) else CircleShape)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    down = true
                    feedback.button()
                    onClick()
                    tryAwaitRelease()
                    down = false
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, fontFamily = Mono, color = if (down) Color.White else color,
            fontWeight = if (bold || label.length <= 2) FontWeight.Bold else FontWeight.SemiBold,
            fontSize = if (big) 24.sp else if (small) 11.sp else if (label.length <= 2) 15.sp else 12.sp,
        )
    }
}
