package com.komuta.merkezi.ui.screens

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Rocket
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.SportsTennis
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Flight
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.random.Random

private const val COLS = 20
private const val ROWS = 13

private enum class Dir(val dx: Int, val dy: Int) { Up(0, -1), Down(0, 1), Left(-1, 0), Right(1, 0) }
internal enum class GameState { Ready, Playing, Over }

/** [screen] null: "Ana Menü" satırı (videodaki OYUNLAR listesinin son satırı). */
private data class GameEntry(val label: String, val icon: ImageVector, val screen: DeckScreen?, val high: Int)

/** OYUNLAR ızgarasındaki 5 oyun: ▲▼ seç, OK/dokun başlat. */
@Composable
fun GamesScreen() {
    val deck = LocalDeck.current
    val c = LocalContainer.current
    val feedback = LocalFeedback.current
    val entries = listOf(
        GameEntry("YILAN", Icons.Filled.SportsEsports, DeckScreen.GameSnake, c.settings.snakeHighScore),
        GameEntry("PING PONG", Icons.Filled.SportsTennis, DeckScreen.GamePong, c.settings.pongHighScore),
        GameEntry("FLAPPY", Icons.Filled.Flight, DeckScreen.GameFlappy, c.settings.flappyHighScore),
        GameEntry("KARŞIYA GEÇ", Icons.Filled.DirectionsCar, DeckScreen.GameCrossy, c.settings.crossyHighScore),
        GameEntry("UZAY ARACI", Icons.Filled.Rocket, DeckScreen.GameSpace, c.settings.spaceHighScore),
        GameEntry("ANA MENÜ", Icons.Filled.Home, null, 0),
    )
    var selected by remember { mutableIntStateOf(0) }

    fun open(i: Int) {
        feedback.confirm()
        entries[i].screen?.let(deck::navigate) ?: deck.home()
    }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up -> selected = (selected - 1 + entries.size) % entries.size
            DeckKey.Down -> selected = (selected + 1) % entries.size
            DeckKey.Ok, DeckKey.Enter -> open(selected)
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        ScreenHeader("OYUNLAR", "${selected + 1}/${entries.size}")
        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            entries.forEachIndexed { i, e ->
                val sel = selected == i
                Row(
                    Modifier.fillMaxWidth().weight(1f)
                        .background(if (sel) Cd.Amber.copy(alpha = 0.18f) else Color(0xFF0B1A24), RoundedCornerShape(5.dp))
                        .border(if (sel) 1.4.dp else 0.8.dp, if (sel) Cd.Amber else Cd.Cyan.copy(alpha = 0.4f), RoundedCornerShape(5.dp))
                        .clickable(remember { MutableInteractionSource() }, null) { selected = i; open(i) }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(e.icon, null, tint = if (sel) Cd.Amber else Cd.Cyan, modifier = Modifier.size(20.dp))
                    Text(e.label, style = hudText(12, Cd.Text, FontWeight.Bold), modifier = Modifier.weight(1f))
                    if (e.screen != null) Text("REKOR ${e.high}", style = hudText(9, Cd.TextDim, mono = true))
                }
            }
        }
        KeyHint("▲▼ seç · OK oyna · ◀/ESC geri")
    }
}

/** Terminal temalı Snake: D-Pad, klavye (oklar / WASD) veya ekrana kaydırma ile oynanır. */
@Composable
fun SnakeGameScreen() {
    val c = LocalContainer.current
    val feedback = LocalFeedback.current
    var state by remember { mutableStateOf(GameState.Ready) }
    var snake by remember { mutableStateOf(listOf(Pair(8, 6), Pair(7, 6), Pair(6, 6))) }
    var dir by remember { mutableStateOf(Dir.Right) }
    var pending by remember { mutableStateOf(Dir.Right) }
    var food by remember { mutableStateOf(Pair(14, 6)) }
    var score by remember { mutableIntStateOf(0) }
    var high by remember { mutableIntStateOf(c.settings.snakeHighScore) }

    fun reset() {
        snake = listOf(Pair(8, 6), Pair(7, 6), Pair(6, 6))
        dir = Dir.Right
        pending = Dir.Right
        food = Pair(14, 6)
        score = 0
        state = GameState.Playing
    }

    fun turn(d: Dir) {
        if (state != GameState.Playing) return
        if (d.dx + dir.dx == 0 && d.dy + dir.dy == 0) return
        pending = d
    }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up -> turn(Dir.Up)
            DeckKey.Down -> turn(Dir.Down)
            DeckKey.Left -> turn(Dir.Left)
            DeckKey.Right -> turn(Dir.Right)
            DeckKey.Ok, DeckKey.Enter -> if (state != GameState.Playing) reset()
            is DeckKey.Text -> when (key.value) {
                "w" -> turn(Dir.Up)
                "s" -> turn(Dir.Down)
                "a" -> turn(Dir.Left)
                "d" -> turn(Dir.Right)
                " " -> if (state != GameState.Playing) reset()
            }
            else -> {}
        }
    }

    LaunchedEffect(state) {
        while (state == GameState.Playing) {
            delay((190 - score * 4L).coerceAtLeast(70L))
            dir = pending
            val head = snake.first()
            val next = Pair(head.first + dir.dx, head.second + dir.dy)
            val hitWall = next.first !in 0 until COLS || next.second !in 0 until ROWS
            val ate = next == food
            val body = if (ate) snake else snake.dropLast(1)
            if (hitWall || next in body) {
                state = GameState.Over
                feedback.reject()
                if (score > high) {
                    high = score
                    c.settings.snakeHighScore = score
                }
                break
            }
            snake = listOf(next) + body
            if (ate) {
                score++
                feedback.dial()
                var f: Pair<Int, Int>
                do {
                    f = Pair(Random.nextInt(COLS), Random.nextInt(ROWS))
                } while (f in snake)
                food = f
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("OYUNLAR · YILAN", "SKOR $score  REKOR $high")
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .border(1.dp, Cd.Cyan.copy(alpha = 0.6f))
                .pointerInput(Unit) {
                    var acc = Offset.Zero
                    detectDragGestures(onDragStart = { acc = Offset.Zero }) { change, drag ->
                        change.consume()
                        acc += drag
                        if (abs(acc.x) > 40f || abs(acc.y) > 40f) {
                            turn(if (abs(acc.x) > abs(acc.y)) (if (acc.x > 0) Dir.Right else Dir.Left) else (if (acc.y > 0) Dir.Down else Dir.Up))
                            acc = Offset.Zero
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val cell = minOf(size.width / COLS, size.height / ROWS)
                val ox = (size.width - cell * COLS) / 2f
                val oy = (size.height - cell * ROWS) / 2f
                for (x in 0..COLS) drawLine(Cd.Cyan.copy(alpha = 0.07f), Offset(ox + x * cell, oy), Offset(ox + x * cell, oy + ROWS * cell), 1f)
                for (y in 0..ROWS) drawLine(Cd.Cyan.copy(alpha = 0.07f), Offset(ox, oy + y * cell), Offset(ox + COLS * cell, oy + y * cell), 1f)
                drawRoundRect(Cd.Red, Offset(ox + food.first * cell + 2, oy + food.second * cell + 2), Size(cell - 4, cell - 4), CornerRadius(cell / 2))
                snake.forEachIndexed { i, p ->
                    drawRoundRect(
                        if (i == 0) Cd.Amber else Cd.Green.copy(alpha = 0.9f - 0.5f * i / snake.size),
                        Offset(ox + p.first * cell + 1, oy + p.second * cell + 1), Size(cell - 2, cell - 2), CornerRadius(3f),
                    )
                }
            }
            if (state != GameState.Playing) {
                Text(
                    if (state == GameState.Over) "OYUN BİTTİ\nSKOR $score\nOK: TEKRAR" else "YILAN\nOK / BOŞLUK: BAŞLAT",
                    style = hudText(14, Cd.Amber, FontWeight.Bold, glow = 0.8f, mono = true), textAlign = TextAlign.Center,
                    modifier = Modifier.background(Color(0xE602060A), RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        KeyHint("D-Pad / ok tuşları / WASD / kaydır · ◀/ESC menü")
    }
}

