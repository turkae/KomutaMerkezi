package com.komuta.merkezi.ui.components.cyberdeck

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.ui.theme.Cd

/** Alt kontrol paneli: D-Pad (^ v < > OK), ayrı HOME düğmesi ve CİHAZI İNCELE. */
@Composable
fun ControlPanel(
    modifier: Modifier,
    glow: Float,
    inspectActive: Boolean,
    onKey: (DeckKey) -> Unit,
    onInspect: () -> Unit,
    onLock: () -> Unit,
) {
    val carbon = rememberCarbonBrush()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val padSize = minOf(maxWidth * 0.56f, (maxHeight - 96.dp) * 0.98f).coerceAtLeast(120.dp)
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Cd.Obsidian)
            // karbon fiber ana levha
            drawRoundRect(carbon, Offset(size.width * 0.05f, 6f), Size(size.width * 0.90f, size.height - 12f), CornerRadius(14f))
            drawRoundRect(Color.White.copy(alpha = 0.10f), Offset(size.width * 0.05f, 6f), Size(size.width * 0.90f, size.height - 12f), CornerRadius(14f), style = Stroke(1.5f))
            // yan titanyum plakalar
            for (left in listOf(true, false)) {
                val x = if (left) 0f else size.width * 0.955f
                drawRoundRect(
                    Brush.horizontalGradient(listOf(Cd.Titanium2, Cd.Titanium4)),
                    Offset(x, size.height * 0.14f), Size(size.width * 0.045f, size.height * 0.62f), CornerRadius(6f),
                )
            }
            for ((xx, yy) in listOf(0.075f to 0.05f, 0.925f to 0.05f, 0.075f to 0.95f, 0.925f to 0.95f)) {
                rivet(Offset(size.width * xx, size.height * yy), 4f)
            }
        }
        Column(
            Modifier.fillMaxSize().padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.Center) {
                MetalDPad(padSize, glow, onKey)
                Column(
                    Modifier.fillMaxHeight().padding(start = 14.dp),
                    verticalArrangement = Arrangement.SpaceEvenly,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    RoundMetalButton("HOME", 52.dp, glow) { onKey(DeckKey.Home) }
                    RoundMetalButton("KİLİT", 52.dp, glow, padlock = true) { onLock() }
                    Text("KİLİTLE / KAPAT", color = Cd.Amber.copy(alpha = 0.75f), fontSize = 6.sp, fontWeight = FontWeight.Bold)
                }
            }
            InspectButton(Modifier.fillMaxWidth(0.78f), glow, inspectActive, onInspect)
        }
    }
}
