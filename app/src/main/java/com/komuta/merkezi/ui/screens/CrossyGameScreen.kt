package com.komuta.merkezi.ui.screens

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText
import kotlinx.coroutines.delay

private const val CX_COLS = 11
private const val CX_ROWS = 9
private const val LANE_SPACING = 3

/** Satır yönü: 0 sabit (başlangıç/hedef), +1 sağa, -1 sola akan trafik şeridi. */
private val laneDir = IntArray(CX_ROWS) { r -> if (r in 1..CX_ROWS - 2) (if (r % 2 == 0) 1 else -1) else 0 }

/** Karşıya Geç (Frogger tarzı): ▲▼◀▶/WASD ile şeritleri geçip en üst sıraya ulaş. */
@Composable
fun CrossyGameScreen() {
    val c = LocalContainer.current
    val feedback = LocalFeedback.current
    var state by remember { mutableStateOf(GameState.Ready) }
    var px by remember { mutableIntStateOf(CX_COLS / 2) }
    var py by remember { mutableIntStateOf(CX_ROWS - 1) }
    var phases by remember { mutableStateOf(List(CX_ROWS) { 0 }) }
    var score by remember { mutableIntStateOf(0) }
    var high by remember { mutableIntStateOf(c.settings.crossyHighScore) }

    fun reset() {
        px = CX_COLS / 2
        py = CX_ROWS - 1
        phases = List(CX_ROWS) { 0 }
        score = 0
        state = GameState.Playing
    }

    fun occupied(row: Int, col: Int): Boolean {
        if (laneDir[row] == 0) return false
        return ((col + phases[row]) % LANE_SPACING + LANE_SPACING) % LANE_SPACING == 0
    }

    fun move(dr: Int, dc: Int) {
        if (state != GameState.Playing) return
        px = (px + dc).coerceIn(0, CX_COLS - 1)
        py = (py + dr).coerceIn(0, CX_ROWS - 1)
        if (py == 0) {
            score++
            feedback.dial()
            py = CX_ROWS - 1
            px = CX_COLS / 2
        }
    }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up -> move(-1, 0)
            DeckKey.Down -> move(1, 0)
            DeckKey.Left -> move(0, -1)
            DeckKey.Right -> move(0, 1)
            DeckKey.Ok, DeckKey.Enter -> if (state != GameState.Playing) reset()
            is DeckKey.Text -> when (key.value) {
                "w" -> move(-1, 0)
                "s" -> move(1, 0)
                "a" -> move(0, -1)
                "d" -> move(0, 1)
                " " -> if (state != GameState.Playing) reset()
            }
            else -> {}
        }
    }

    LaunchedEffect(state) {
        while (state == GameState.Playing) {
            delay((260 - score * 3).coerceAtLeast(100).toLong())
            phases = phases.mapIndexed { i, p -> if (laneDir[i] != 0) ((p + laneDir[i]) % CX_COLS + CX_COLS) % CX_COLS else p }
            if (occupied(py, px)) {
                state = GameState.Over
                feedback.reject()
                if (score > high) { high = score; c.settings.crossyHighScore = score }
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("OYUNLAR · KARŞIYA GEÇ", "SKOR $score  REKOR $high")
        Box(
            Modifier.fillMaxWidth().weight(1f).border(1.dp, Cd.Cyan.copy(alpha = 0.6f)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val cell = minOf(size.width / CX_COLS, size.height / CX_ROWS)
                val ox = (size.width - cell * CX_COLS) / 2f
                val oy = (size.height - cell * CX_ROWS) / 2f
                for (row in 0 until CX_ROWS) {
                    val rowColor = when {
                        row == 0 -> Cd.Green.copy(alpha = 0.12f)
                        row == CX_ROWS - 1 -> Cd.Cyan.copy(alpha = 0.06f)
                        else -> Color.Transparent
                    }
                    if (rowColor != Color.Transparent) {
                        drawRect(rowColor, Offset(ox, oy + row * cell), Size(CX_COLS * cell, cell))
                    }
                    for (col in 0 until CX_COLS) {
                        if (occupied(row, col)) {
                            drawRoundRect(
                                if (laneDir[row] > 0) Cd.Red else Cd.Amber2,
                                Offset(ox + col * cell + 1.5f, oy + row * cell + 3f),
                                Size(cell - 3f, cell - 6f),
                                CornerRadius(3f),
                            )
                        }
                    }
                }
                for (x in 0..CX_COLS) drawLine(Cd.Cyan.copy(alpha = 0.06f), Offset(ox + x * cell, oy), Offset(ox + x * cell, oy + CX_ROWS * cell), 1f)
                drawRoundRect(
                    Cd.Green,
                    Offset(ox + px * cell + 2, oy + py * cell + 2),
                    Size(cell - 4, cell - 4),
                    CornerRadius(cell / 3),
                )
            }
            if (state != GameState.Playing) {
                Text(
                    if (state == GameState.Over) "OYUN BİTTİ\nSKOR $score\nOK: TEKRAR" else "KARŞIYA GEÇ\nOK / BOŞLUK: BAŞLAT",
                    style = hudText(13, Cd.Amber, FontWeight.Bold, glow = 0.8f, mono = true), textAlign = TextAlign.Center,
                    modifier = Modifier.background(Color(0xE602060A), RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        KeyHint("D-Pad / ok tuşları / WASD · en üst sıraya ulaş · ◀/ESC menü")
    }
}
