package com.komuta.merkezi.ui.screens

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.mutableFloatStateOf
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
import kotlin.random.Random

private const val FLAP_W = 200f
private const val FLAP_H = 140f
private const val BIRD_X = 40f
private const val BIRD_R = 5f
private const val PIPE_W = 16f
private const val GAP_H = 42f
private const val PIPE_SPACING = 85f
private const val GRAVITY = 0.32f
private const val FLAP_V = -4.6f
private const val SPEED = 2.2f

private data class Pipe(val x: Float, val gapY: Float, val scored: Boolean = false)

private fun randomGap() = Random.nextFloat() * (FLAP_H - GAP_H - 24f) + GAP_H / 2f + 12f

/** Flappy Bird tarzı: tek tuşla (▲/OK/BOŞLUK/dokun) kanat çırpıp borulardan geçme. */
@Composable
fun FlappyGameScreen() {
    val c = LocalContainer.current
    val feedback = LocalFeedback.current
    var state by remember { mutableStateOf(GameState.Ready) }
    var birdY by remember { mutableFloatStateOf(FLAP_H / 2f) }
    var birdV by remember { mutableFloatStateOf(0f) }
    var pipes by remember { mutableStateOf(listOf(Pipe(FLAP_W + 30f, randomGap()), Pipe(FLAP_W + 30f + PIPE_SPACING, randomGap()))) }
    var score by remember { mutableIntStateOf(0) }
    var high by remember { mutableIntStateOf(c.settings.flappyHighScore) }

    fun reset() {
        birdY = FLAP_H / 2f
        birdV = 0f
        pipes = listOf(Pipe(FLAP_W + 30f, randomGap()), Pipe(FLAP_W + 30f + PIPE_SPACING, randomGap()))
        score = 0
        state = GameState.Playing
    }

    fun flap() {
        if (state == GameState.Playing) { birdV = FLAP_V; feedback.keyTap() } else reset()
    }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Ok, DeckKey.Enter -> flap()
            is DeckKey.Text -> if (key.value == " ") flap()
            else -> {}
        }
    }

    LaunchedEffect(state) {
        while (state == GameState.Playing) {
            delay(28L)
            birdV += GRAVITY
            birdY += birdV
            var gained = 0
            pipes = pipes.map { p ->
                val np = p.copy(x = p.x - SPEED)
                if (!np.scored && np.x + PIPE_W < BIRD_X) { gained++; np.copy(scored = true) } else np
            }.filter { it.x > -PIPE_W }
            if (pipes.isEmpty() || pipes.last().x < FLAP_W - PIPE_SPACING + SPEED) {
                val lastX = pipes.lastOrNull()?.x ?: (FLAP_W)
                pipes = pipes + Pipe(lastX + PIPE_SPACING, randomGap())
            }
            if (gained > 0) { score += gained; feedback.dial() }
            val crashedPipe = pipes.any { p ->
                val withinX = BIRD_X + BIRD_R > p.x && BIRD_X - BIRD_R < p.x + PIPE_W
                val inGap = birdY - BIRD_R > p.gapY - GAP_H / 2f && birdY + BIRD_R < p.gapY + GAP_H / 2f
                withinX && !inGap
            }
            if (crashedPipe || birdY - BIRD_R < 0f || birdY + BIRD_R > FLAP_H) {
                state = GameState.Over
                feedback.reject()
                if (score > high) { high = score; c.settings.flappyHighScore = score }
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("OYUNLAR · FLAPPY", "SKOR $score  REKOR $high")
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .border(1.dp, Cd.Cyan.copy(alpha = 0.6f))
                .clickable(remember { MutableInteractionSource() }, null) { flap() },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val sx = size.width / FLAP_W
                val sy = size.height / FLAP_H
                for (p in pipes) {
                    drawRoundRect(
                        Cd.Green.copy(alpha = 0.85f),
                        Offset(p.x * sx, 0f),
                        Size(PIPE_W * sx, (p.gapY - GAP_H / 2f) * sy),
                        CornerRadius(2f),
                    )
                    drawRoundRect(
                        Cd.Green.copy(alpha = 0.85f),
                        Offset(p.x * sx, (p.gapY + GAP_H / 2f) * sy),
                        Size(PIPE_W * sx, size.height - (p.gapY + GAP_H / 2f) * sy),
                        CornerRadius(2f),
                    )
                }
                drawRoundRect(
                    Cd.Amber,
                    Offset((BIRD_X - BIRD_R) * sx, (birdY - BIRD_R) * sy),
                    Size(BIRD_R * 2 * sx, BIRD_R * 2 * sy),
                    CornerRadius(BIRD_R * sx),
                )
            }
            if (state != GameState.Playing) {
                Text(
                    if (state == GameState.Over) "OYUN BİTTİ\nSKOR $score\nOK: TEKRAR" else "FLAPPY\nOK / BOŞLUK / DOKUN: ÇIRP",
                    style = hudText(13, Cd.Amber, FontWeight.Bold, glow = 0.8f, mono = true), textAlign = TextAlign.Center,
                    modifier = Modifier.background(Color(0xE602060A), RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        KeyHint("▲ / OK / BOŞLUK / dokun: çırp · ◀/ESC menü")
    }
}
