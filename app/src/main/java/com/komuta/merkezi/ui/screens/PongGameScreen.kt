package com.komuta.merkezi.ui.screens

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.input.pointer.pointerInput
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
import kotlin.math.abs
import kotlin.random.Random

private const val PONG_W = 200f
private const val PONG_H = 120f
private const val PADDLE_H = 26f
private const val PADDLE_W = 5f
private const val PADDLE_X = 8f
private const val BALL_R = 3f
private const val WIN_SCORE = 7

/** İki raketli Ping Pong: oyuncu solda (▲▼/WS/sürükle), rakip sağda yapay zekâ ile oynar. */
@Composable
fun PongGameScreen() {
    val c = LocalContainer.current
    val feedback = LocalFeedback.current
    var state by remember { mutableStateOf(GameState.Ready) }
    var playerY by remember { mutableFloatStateOf(PONG_H / 2f) }
    var aiY by remember { mutableFloatStateOf(PONG_H / 2f) }
    var ballX by remember { mutableFloatStateOf(PONG_W / 2f) }
    var ballY by remember { mutableFloatStateOf(PONG_H / 2f) }
    var ballVX by remember { mutableFloatStateOf(2.4f) }
    var ballVY by remember { mutableFloatStateOf(1.1f) }
    var playerScore by remember { mutableIntStateOf(0) }
    var aiScore by remember { mutableIntStateOf(0) }
    var high by remember { mutableIntStateOf(c.settings.pongHighScore) }

    fun serve(towardPlayer: Boolean) {
        ballX = PONG_W / 2f
        ballY = PONG_H / 2f
        ballVX = (if (towardPlayer) -2.4f else 2.4f)
        ballVY = (Random.nextFloat() * 2f - 1f) * 1.6f
    }

    fun reset() {
        playerY = PONG_H / 2f
        aiY = PONG_H / 2f
        playerScore = 0
        aiScore = 0
        serve(Random.nextBoolean())
        state = GameState.Playing
    }

    fun movePlayer(dy: Float) {
        if (state != GameState.Playing) return
        playerY = (playerY + dy).coerceIn(PADDLE_H / 2f, PONG_H - PADDLE_H / 2f)
    }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up -> movePlayer(-10f)
            DeckKey.Down -> movePlayer(10f)
            DeckKey.Ok, DeckKey.Enter -> if (state != GameState.Playing) reset()
            is DeckKey.Text -> when (key.value) {
                "w" -> movePlayer(-10f)
                "s" -> movePlayer(10f)
                " " -> if (state != GameState.Playing) reset()
            }
            else -> {}
        }
    }

    LaunchedEffect(state) {
        while (state == GameState.Playing) {
            delay(30L)
            val aiStep = (ballY - aiY).coerceIn(-2.6f, 2.6f)
            aiY = (aiY + aiStep).coerceIn(PADDLE_H / 2f, PONG_H - PADDLE_H / 2f)
            ballX += ballVX
            ballY += ballVY
            if (ballY <= BALL_R || ballY >= PONG_H - BALL_R) {
                ballVY = -ballVY
                ballY = ballY.coerceIn(BALL_R, PONG_H - BALL_R)
            }
            if (ballVX < 0 && ballX <= PADDLE_X + PADDLE_W + BALL_R && ballX >= PADDLE_X && abs(ballY - playerY) <= PADDLE_H / 2f + BALL_R) {
                ballVX = -ballVX * 1.04f
                feedback.dial()
            }
            val aiX = PONG_W - PADDLE_X
            if (ballVX > 0 && ballX >= aiX - PADDLE_W - BALL_R && ballX <= aiX && abs(ballY - aiY) <= PADDLE_H / 2f + BALL_R) {
                ballVX = -ballVX * 1.04f
            }
            if (ballX < 0f) {
                aiScore++
                feedback.reject()
                serve(false)
            } else if (ballX > PONG_W) {
                playerScore++
                feedback.dial()
                serve(true)
            }
            if (playerScore >= WIN_SCORE || aiScore >= WIN_SCORE) {
                state = GameState.Over
                if (playerScore > high) { high = playerScore; c.settings.pongHighScore = playerScore }
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("OYUNLAR · PING PONG", "SEN $playerScore — RAKİP $aiScore  REKOR $high")
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .border(1.dp, Cd.Cyan.copy(alpha = 0.6f))
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        movePlayer(drag.y / size.height * PONG_H * 1.4f)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val sx = size.width / PONG_W
                val sy = size.height / PONG_H
                drawLine(Cd.Cyan.copy(alpha = 0.15f), Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), 2f)
                drawRoundRect(
                    Cd.Amber,
                    Offset(PADDLE_X * sx, (playerY - PADDLE_H / 2f) * sy),
                    Size(PADDLE_W * sx, PADDLE_H * sy),
                    CornerRadius(2f),
                )
                drawRoundRect(
                    Cd.Red,
                    Offset((PONG_W - PADDLE_X - PADDLE_W) * sx, (aiY - PADDLE_H / 2f) * sy),
                    Size(PADDLE_W * sx, PADDLE_H * sy),
                    CornerRadius(2f),
                )
                drawRoundRect(
                    Cd.Text,
                    Offset((ballX - BALL_R) * sx, (ballY - BALL_R) * sy),
                    Size(BALL_R * 2 * sx, BALL_R * 2 * sy),
                    CornerRadius(BALL_R * sx),
                )
            }
            if (state != GameState.Playing) {
                val msg = when (state) {
                    GameState.Over -> if (playerScore > aiScore) "KAZANDIN!\nSKOR $playerScore-$aiScore\nOK: TEKRAR" else "KAYBETTİN\nSKOR $playerScore-$aiScore\nOK: TEKRAR"
                    else -> "PING PONG\nOK / BOŞLUK: BAŞLAT"
                }
                Text(
                    msg,
                    style = hudText(13, Cd.Amber, FontWeight.Bold, glow = 0.8f, mono = true), textAlign = TextAlign.Center,
                    modifier = Modifier.background(Color(0xE602060A), RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        KeyHint("▲▼ / WS / sürükle · $WIN_SCORE sayı kazanır · ◀/ESC menü")
    }
}
