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

private const val SP_W = 200f
private const val SP_H = 260f
private const val SHIP_R = 7f
private const val SHIP_Y = SP_H - 18f
private const val ASTEROID_SPEED = 2.1f
private const val HIT_R = 8f
private const val MAX_BULLETS = 5

private data class Vec(val x: Float, val y: Float)

/** Uzay Aracı: ◀▶/AD/sürükle ile kaçın, OK/BOŞLUK ile ateş edip asteroidleri vurun. */
@Composable
fun SpaceGameScreen() {
    val c = LocalContainer.current
    val feedback = LocalFeedback.current
    var state by remember { mutableStateOf(GameState.Ready) }
    var shipX by remember { mutableFloatStateOf(SP_W / 2f) }
    var bullets by remember { mutableStateOf(listOf<Vec>()) }
    var asteroids by remember { mutableStateOf(listOf<Vec>()) }
    var score by remember { mutableIntStateOf(0) }
    var tickCount by remember { mutableIntStateOf(0) }
    var high by remember { mutableIntStateOf(c.settings.spaceHighScore) }

    fun reset() {
        shipX = SP_W / 2f
        bullets = emptyList()
        asteroids = emptyList()
        score = 0
        tickCount = 0
        state = GameState.Playing
    }

    fun moveShip(dx: Float) {
        if (state == GameState.Playing) shipX = (shipX + dx).coerceIn(SHIP_R, SP_W - SHIP_R)
    }

    fun fire() {
        if (state != GameState.Playing) { reset(); return }
        if (bullets.size < MAX_BULLETS) { bullets = bullets + Vec(shipX, SHIP_Y - 8f); feedback.dial() }
    }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Left -> moveShip(-14f)
            DeckKey.Right -> moveShip(14f)
            DeckKey.Ok, DeckKey.Enter -> fire()
            is DeckKey.Text -> when (key.value) {
                "a" -> moveShip(-14f)
                "d" -> moveShip(14f)
                " " -> fire()
            }
            else -> {}
        }
    }

    LaunchedEffect(state) {
        while (state == GameState.Playing) {
            delay(30L)
            tickCount++
            bullets = bullets.map { it.copy(y = it.y - 7f) }.filter { it.y > 0f }
            asteroids = asteroids.map { it.copy(y = it.y + ASTEROID_SPEED) }.filter { it.y < SP_H + 12f }
            val spawnEvery = (42 - score).coerceAtLeast(14)
            if (tickCount % spawnEvery == 0) asteroids = asteroids + Vec(Random.nextFloat() * (SP_W - 20f) + 10f, -10f)

            val hitAsteroids = mutableSetOf<Vec>()
            val hitBullets = mutableSetOf<Vec>()
            for (a in asteroids) {
                for (b in bullets) {
                    if (b in hitBullets) continue
                    if (abs(a.x - b.x) < HIT_R && abs(a.y - b.y) < HIT_R) {
                        hitAsteroids += a
                        hitBullets += b
                        break
                    }
                }
            }
            if (hitAsteroids.isNotEmpty()) { score += hitAsteroids.size; feedback.dial() }
            asteroids = asteroids.filter { it !in hitAsteroids }
            bullets = bullets.filter { it !in hitBullets }

            if (asteroids.any { abs(it.x - shipX) < SHIP_R + HIT_R && abs(it.y - SHIP_Y) < SHIP_R + HIT_R }) {
                state = GameState.Over
                feedback.reject()
                if (score > high) { high = score; c.settings.spaceHighScore = score }
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("OYUNLAR · UZAY ARACI", "SKOR $score  REKOR $high")
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .border(1.dp, Cd.Cyan.copy(alpha = 0.6f))
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        moveShip(drag.x / size.width * SP_W * 1.4f)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val sx = size.width / SP_W
                val sy = size.height / SP_H
                for (a in asteroids) {
                    drawRoundRect(
                        Cd.Red,
                        Offset((a.x - HIT_R / 1.4f) * sx, (a.y - HIT_R / 1.4f) * sy),
                        Size(HIT_R / 0.7f * sx, HIT_R / 0.7f * sy),
                        CornerRadius(4f),
                    )
                }
                for (b in bullets) {
                    drawRoundRect(
                        Cd.Cyan,
                        Offset((b.x - 1.2f) * sx, (b.y - 5f) * sy),
                        Size(2.4f * sx, 10f * sy),
                        CornerRadius(1f),
                    )
                }
                drawRoundRect(
                    Cd.Amber,
                    Offset((shipX - SHIP_R) * sx, (SHIP_Y - SHIP_R) * sy),
                    Size(SHIP_R * 2 * sx, SHIP_R * 2 * sy),
                    CornerRadius(3f),
                )
            }
            if (state != GameState.Playing) {
                Text(
                    if (state == GameState.Over) "OYUN BİTTİ\nSKOR $score\nOK: TEKRAR" else "UZAY ARACI\nOK / BOŞLUK: BAŞLAT / ATEŞ",
                    style = hudText(13, Cd.Amber, FontWeight.Bold, glow = 0.8f, mono = true), textAlign = TextAlign.Center,
                    modifier = Modifier.background(Color(0xE602060A), RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        KeyHint("◀▶ / AD / sürükle: kaç · OK/BOŞLUK: ateş · ◀ hareket, ESC: menü")
    }
}
