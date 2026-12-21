package com.komuta.merkezi.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.komuta.merkezi.data.settings.LightMode
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.Mono
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private data class Readout(val text: String, val cx: Float, val cy: Float, val id: Long)

/**
 * Klavyenin çevresindeki gerçek kumanda elemanları (referans görseldeki topuzlar, anahtar, iz topu, çelik direkler).
 * Hepsi bir işlev görür; kullanılırken altlarından kehribar ışık yanar ve küçük bir değer etiketi görünür.
 *
 *  - Sol büyük topuz: klavye arka ışık parlaklığı
 *  - Orta çift topuz: SES şiddeti · EKRAN parlaklığı
 *  - Sağ küçük topuz: ZOOM kademesi (dokun) 
 *  - Sağ anahtar: ses aç/kapat
 *  - İz topu: sürükle = yön, dokun = OK
 *  - Sol dört direk: klavye ışık modu (sabit · nefes · reaktif · gizlilik)
 */
@Composable
fun ArtControls(g: StageGeo, running: Boolean, onZoom: () -> String) {
    val c = LocalContainer.current
    val vm = LocalDeck.current
    val feedback = LocalFeedback.current
    val s = c.settings
    val volume by s.volume.collectAsState()
    val brightness by s.brightness.collectAsState()
    val glow by s.ledGlow.collectAsState()
    val soundOn by s.soundOn.collectAsState()
    val mode by s.lightMode.collectAsState()
    val zoomLevel by vm.zoomLevel.collectAsState()

    var readout by remember { mutableStateOf<Readout?>(null) }
    fun say(text: String, cx: Float, cy: Float) { readout = Readout(text, cx, cy, System.nanoTime()) }
    LaunchedEffect(readout?.id) { if (readout != null) { delay(1300); readout = null } }

    // ---- topuzlar ----
    Knob(g, 169f, 834f, 30f, glow, 0, 100, { v -> s.setLedGlow(v); say("KLAVYE IŞIĞI %$v", 169f, 834f) }, feedback::dial)
    Knob(g, 757f, 760f, 19f, volume, 0, 100, { v -> s.setVolume(v); say("SES %$v", 757f, 760f) }, feedback::dial)
    Knob(g, 815f, 760f, 19f, brightness, 20, 100, { v -> s.setBrightness(v); say("EKRAN %$v", 815f, 760f) }, feedback::dial)

    // ---- sağ küçük topuz: zoom ----
    PressZone(g, 966f, 840f, 22f, Cd.Cyan, active = zoomLevel > 0) {
        feedback.toggle()
        say(onZoom(), 966f, 840f)
    }
    // ---- anahtar: ses ----
    PressZone(g, 911f, 838f, 24f, if (soundOn) Cd.Green else Cd.Red, active = soundOn) {
        feedback.toggle()
        s.setSoundOn(!soundOn)
        say(if (!soundOn) "SES AÇIK" else "SES KAPALI", 911f, 838f)
    }
    // ---- dört direk: ışık modu ----
    val posts = listOf(130f to 890f, 173f to 887f, 117f to 955f, 160f to 953f)
    for ((i, p) in posts.withIndex()) {
        val m = LightMode.entries[i]
        PressZone(g, p.first, p.second, 21f, Cd.Amber, active = mode == m, tipUp = true) {
            feedback.toggle()
            s.setLightMode(m)
            say("IŞIK: ${m.label}", p.first, p.second)
        }
    }
    // ---- iz topu ----
    Trackball(g, 976f, 955f, 36f, running, vm::press) { say("İZ TOPU", 976f, 955f) }

    // ---- değer etiketi ----
    readout?.let { r ->
        val w = 132f
        val x = (r.cx - w / 2f).coerceIn(8f, 1125f - w - 8f)
        Box(
            Modifier.offset(g.x(x), g.y(r.cy - 78f))
                .background(Color(0xE60A0F16), RoundedCornerShape(5.dp))
                .border(1.dp, Cd.Amber.copy(alpha = 0.85f), RoundedCornerShape(5.dp))
                .padding(horizontal = 7.dp, vertical = 3.dp),
        ) { Text(r.text, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = 10.sp, color = Cd.Amber, maxLines = 1) }
    }
}

/** Döner topuz: dikey/dairesel sürükleme değeri değiştirir; üstte kehribar gösterge, altta ışık. */
@Composable
private fun Knob(
    g: StageGeo, cx: Float, cy: Float, r: Float, value: Int, min: Int, max: Int,
    onValue: (Int) -> Unit, tick: () -> Unit,
) {
    var active by remember { mutableStateOf(false) }
    var acc by remember { mutableFloatStateOf(0f) }
    val v by rememberUpdatedState(value)
    val set by rememberUpdatedState(onValue)
    val tk by rememberUpdatedState(tick)
    val frac = ((value - min).toFloat() / (max - min)).coerceIn(0f, 1f)
    val rr = r * 1.25f
    Box(
        Modifier.disc(g, cx, cy, rr).pointerInput(Unit) {
            detectDragGestures(
                onDragStart = { active = true; acc = v.toFloat() },
                onDragEnd = { active = false },
                onDragCancel = { active = false },
            ) { ch, d ->
                ch.consume()
                acc = (acc + (d.x - d.y) * 0.35f).coerceIn(min.toFloat(), max.toFloat())
                val nv = acc.toInt()
                if (nv != v) { if (abs(nv - v) >= 1) { if (nv % 4 == 0) tk() }; set(nv) }
            }
        }.pointerInput(Unit) {
            detectTapGestures(onPress = { active = true; tryAwaitRelease(); active = false })
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c0 = center
            val k = size.minDimension / 2f / 1.25f
            // altından ışık
            val a = (0.16f + 0.34f * frac) + if (active) 0.25f else 0f
            drawCircle(Brush.radialGradient(listOf(Cd.Amber.copy(alpha = a), Color.Transparent), c0, k * 1.9f), k * 1.9f, c0, blendMode = BlendMode.Plus)
            // gösterge çizgisi (topuz üstünde)
            val ang = Math.toRadians((-225.0 + 270.0 * frac))
            val dir = Offset(cos(ang).toFloat(), -sin(ang).toFloat())
            drawLine(Cd.Amber.copy(alpha = 0.95f), c0 + dir * (k * 0.25f), c0 + dir * (k * 0.78f), k * 0.12f, StrokeCap.Round)
            drawLine(Color.White.copy(alpha = 0.35f), c0 + dir * (k * 0.25f), c0 + dir * (k * 0.78f), k * 0.04f, StrokeCap.Round)
            // değer yayı
            drawArc(
                Cd.Amber.copy(alpha = 0.75f), 135f, 270f * frac, false, c0 - Offset(k * 1.12f, k * 1.12f),
                androidx.compose.ui.geometry.Size(k * 2.24f, k * 2.24f), style = Stroke(k * 0.1f, cap = StrokeCap.Round), blendMode = BlendMode.Plus,
            )
        }
    }
}

/** Dokunmayla çalışan düğme/anahtar/direk bölgesi: basılı iken ve etkinken altı ışıklanır. */
@Composable
private fun PressZone(g: StageGeo, cx: Float, cy: Float, r: Float, color: Color, active: Boolean, tipUp: Boolean = false, onTap: () -> Unit) {
    var down by remember { mutableStateOf(false) }
    Box(
        Modifier.disc(g, cx, cy, r).pointerInput(Unit) {
            detectTapGestures(onPress = { down = true; tryAwaitRelease(); down = false }, onTap = { onTap() })
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val k = size.minDimension / 2f
            val c0 = if (tipUp) center + Offset(0f, -k * 0.35f) else center
            val a = (if (active) 0.42f else 0.0f) + (if (down) 0.35f else 0f)
            if (a > 0f) drawCircle(Brush.radialGradient(listOf(color.copy(alpha = a), Color.Transparent), c0, k * 1.5f), k * 1.5f, c0, blendMode = BlendMode.Plus)
            if (active) drawCircle(color.copy(alpha = 0.9f), k * 0.16f, c0, blendMode = BlendMode.Plus)
        }
    }
}

/** İz topu: sürükleme yön tuşu üretir (her ~26 px'te bir adım), dokunma = OK. */
@Composable
private fun Trackball(g: StageGeo, cx: Float, cy: Float, r: Float, running: Boolean, press: (DeckKey) -> Unit, onUse: () -> Unit) {
    val feedback = LocalFeedback.current
    var down by remember { mutableStateOf(false) }
    var off by remember { mutableStateOf(Offset.Zero) }
    var accX by remember { mutableFloatStateOf(0f) }
    var accY by remember { mutableFloatStateOf(0f) }
    val run by rememberUpdatedState(running)
    val pr by rememberUpdatedState(press)
    Box(
        Modifier.disc(g, cx, cy, r * 1.15f)
            .pointerInput(Unit) {
                detectTapGestures(onPress = { down = true; tryAwaitRelease(); down = false; off = Offset.Zero }, onTap = {
                    feedback.button(); onUse(); if (run) pr(DeckKey.Ok)
                })
            }
            .pointerInput(Unit) {
                val step = 26.dp.toPx()
                detectDragGestures(onDragStart = { down = true; accX = 0f; accY = 0f }, onDragEnd = { down = false; off = Offset.Zero }, onDragCancel = { down = false; off = Offset.Zero }) { ch, d ->
                    ch.consume()
                    off = (off + d * 0.5f).let { o -> val m = size.width * 0.18f; Offset(o.x.coerceIn(-m, m), o.y.coerceIn(-m, m)) }
                    accX += d.x; accY += d.y
                    var key: DeckKey? = null
                    if (abs(accX) >= step && abs(accX) >= abs(accY)) { key = if (accX > 0) DeckKey.Right else DeckKey.Left; accX = 0f; accY = 0f }
                    else if (abs(accY) >= step) { key = if (accY > 0) DeckKey.Down else DeckKey.Up; accX = 0f; accY = 0f }
                    if (key != null) { feedback.dial(); onUse(); if (run) pr(key) }
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val k = size.minDimension / 2f / 1.15f
            val c0 = center
            val a = if (down) 0.55f else 0.14f
            drawCircle(Brush.radialGradient(listOf(Cd.Cyan.copy(alpha = a), Color.Transparent), c0, k * 1.6f), k * 1.6f, c0, blendMode = BlendMode.Plus)
            if (down) {
                // topun üstündeki kayan parlama
                val hl = c0 + off - Offset(k * 0.28f, k * 0.32f)
                drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f), Color.Transparent), hl, k * 0.5f), k * 0.5f, hl, blendMode = BlendMode.Plus)
                drawCircle(Cd.Cyan.copy(alpha = 0.8f), k * 1.02f, c0, style = Stroke(k * 0.05f), blendMode = BlendMode.Plus)
            }
        }
    }
}
