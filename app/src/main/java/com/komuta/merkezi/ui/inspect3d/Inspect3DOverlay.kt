package com.komuta.merkezi.ui.inspect3d

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.R
import com.komuta.merkezi.data.hardware.TorchMode
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

/** Dokular: referans görsellerden bir kez kırpılır (yarı çözünürlük). */
private class TextureSet(context: android.content.Context) {
    val bitmaps = HashMap<Tex, Bitmap>()

    init {
        val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
        val sources = HashMap<String, Bitmap?>()
        fun src(name: String): Bitmap? = sources.getOrPut(name) {
            val id = when (name) { TexRects.ART_LOCKED -> R.drawable.art_locked; else -> R.drawable.art_deck }
            BitmapFactory.decodeResource(context.resources, id, opts)
        }
        for (t in Tex.entries) {
            val r = TexRects.of(t) ?: continue
            val s = src(r.asset) ?: continue
            val k = s.width / 1125f
            val x = (r.l * k).toInt().coerceIn(0, s.width - 2); val y = (r.t * k).toInt().coerceIn(0, s.height - 2)
            val w = ((r.r - r.l) * k).toInt().coerceAtMost(s.width - x).coerceAtLeast(1)
            val h = ((r.b - r.t) * k).toInt().coerceAtMost(s.height - y).coerceAtLeast(1)
            bitmaps[t] = Bitmap.createBitmap(s, x, y, w, h)
        }
    }
}

/**
 * CİHAZI İNCELE: cihazın tam 3B modeli. Parmakla döndür, iki parmakla yaklaş/uzaklaş, çift dokun = sıfırla.
 * Kapak açılıp kapanır, beyaz fener LED'i gerçek flaşa bağlıdır, sabit noktalara dokununca gerçek veriler görünür.
 */
@Composable
fun Inspect3DOverlay() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val textures = remember { TextureSet(context) }

    var yaw by remember { mutableFloatStateOf(24f) }
    var pitch by remember { mutableFloatStateOf(24f) }
    var dist by remember { mutableFloatStateOf(64f) }
    var autoSpin by remember { mutableStateOf(false) }
    var selected by remember { mutableIntStateOf(-1) }
    val lid = remember { Animatable(100f) }
    val latch = remember { Animatable(1f) }
    var busy by remember { mutableStateOf(false) }

    val torch by c.torch.state.collectAsState()
    val lamp by animateFloatAsState(if (torch.lit) 1f else 0f, tween(if (torch.lit) 50 else 260), label = "lamp3d")
    val stats by deck.stats.collectAsState()
    val ble by c.bleRadar.state.collectAsState()
    val wifi by c.wifi.state.collectAsState()
    val nfc by c.nfc.state.collectAsState()
    val flipper by c.flipper.connection.collectAsState()
    val lightMode by c.settings.lightMode.collectAsState()
    val glowPct by c.settings.ledGlow.collectAsState()
    val bioOn by c.lock.biometricEnabled.collectAsState()
    var caps by remember { mutableStateOf(c.capabilities.snapshot()) }
    LaunchedEffect(Unit) { while (true) { caps = c.capabilities.snapshot(); delay(2000) } }

    LaunchedEffect(autoSpin) { while (autoSpin) { yaw += 0.35f; delay(16) } }

    fun toggleLid() {
        if (busy) return
        busy = true
        scope.launch {
            if (lid.value > 50f) {
                feedback.lidMotor()
                lid.animateTo(0f, tween(1300, easing = FastOutSlowInEasing))
                feedback.latchClose()
                latch.animateTo(0f, tween(260))
            } else {
                feedback.latchOpen()
                latch.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
                delay(120)
                feedback.lidMotor()
                lid.animateTo(100f, tween(1400, easing = FastOutSlowInEasing))
            }
            busy = false
        }
    }
    fun reset() { yaw = 24f; pitch = 24f; dist = 64f; selected = -1; autoSpin = false }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Left -> yaw -= 15f
            DeckKey.Right -> yaw += 15f
            DeckKey.Up -> pitch = (pitch + 8f).coerceAtMost(85f)
            DeckKey.Down -> pitch = (pitch - 8f).coerceAtLeast(-5f)
            DeckKey.Ok, DeckKey.Enter -> toggleLid()
            DeckKey.Esc -> deck.back()
            is DeckKey.Text -> when (key.value.lowercase()) {
                "r" -> reset()
                "f" -> c.torch.apply(if (torch.lit) TorchMode.OFF else TorchMode.ON)
                "o" -> autoSpin = !autoSpin
                "k" -> toggleLid()
                else -> {}
            }
            else -> {}
        }
    }

    val density = LocalDensity.current
    val matrix = remember { Matrix() }
    val fillPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL } }
    val bmpPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val path = remember { Path() }
    val anchorPx = remember { ArrayList<Triple<Int, Float, Float>>() }

    val state = SceneState(lid.value, lamp, latch.value.coerceIn(0f, 1f), latch.value < 0.5f)

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF05080D), Color(0xFF0B1420), Color(0xFF05080D))))) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        yaw += pan.x * 0.35f
                        pitch = (pitch + pan.y * 0.28f).coerceIn(-5f, 85f)
                        dist = (dist / zoom).coerceIn(28f, 130f)
                        autoSpin = false
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { reset(); feedback.button() },
                        onTap = { pos ->
                            val hit = anchorPx.minByOrNull { hypot(it.second - pos.x, it.third - pos.y) }
                            if (hit != null && hypot(hit.second - pos.x, hit.third - pos.y) < 56f * density.density) {
                                selected = if (selected == hit.first) -1 else hit.first
                                feedback.dial()
                            } else selected = -1
                        },
                    )
                },
        ) {
            val w = size.width; val h = size.height
            val cam = Camera(yaw, pitch, dist)
            val faces = CyberdeckModel.build(state)
            val proj = Renderer.project(faces, cam, w, h)

            // zemin: siber ızgara
            for (i in -8..8) {
                val a = proj.project(V3(i * 8f, -0.9f, -64f)); val b = proj.project(V3(i * 8f, -0.9f, 64f))
                val c2 = proj.project(V3(-64f, -0.9f, i * 8f)); val d = proj.project(V3(64f, -0.9f, i * 8f))
                val col = Cd.Cyan.copy(alpha = if (i == 0) 0.22f else 0.08f)
                if (a != null && b != null) drawLine(col, Offset(a.first, a.second), Offset(b.first, b.second), 1f)
                if (c2 != null && d != null) drawLine(col, Offset(c2.first, c2.second), Offset(d.first, d.second), 1f)
            }
            // gölge
            val sh = listOf(V3(-24f, -0.85f, -16f), V3(24f, -0.85f, -16f), V3(24f, -0.85f, 36f), V3(-24f, -0.85f, 36f)).map { proj.project(it) }
            if (sh.all { it != null }) {
                drawIntoPath(sh.map { Offset(it!!.first, it.second) }) { p -> drawPath(p, Color.Black.copy(alpha = 0.45f)) }
            }

            withNative { cv ->
                for (rf in proj.faces) {
                    val f = rf.src
                    path.reset()
                    path.moveTo(rf.sx[0], rf.sy[0])
                    for (i in 1 until rf.sx.size) path.lineTo(rf.sx[i], rf.sy[i])
                    path.close()
                    val bmp = textures.bitmaps[f.tex]
                    if (bmp != null && f.uv != null && rf.sx.size == 4) {
                        val src = FloatArray(8) { if (it % 2 == 0) f.uv[it] * bmp.width else f.uv[it] * bmp.height }
                        val dst = floatArrayOf(rf.sx[0], rf.sy[0], rf.sx[1], rf.sy[1], rf.sx[2], rf.sy[2], rf.sx[3], rf.sy[3])
                        if (matrix.setPolyToPoly(src, 0, dst, 0, 4)) {
                            cv.save()
                            cv.clipPath(path)
                            cv.concat(matrix)
                            cv.drawBitmap(bmp, 0f, 0f, bmpPaint)
                            cv.restore()
                        }
                        val dark = ((1f - rf.shade) * 0.5f * (1f - f.emissive)).coerceIn(0f, 1f)
                        if (dark > 0.01f) { fillPaint.color = android.graphics.Color.argb((dark * 255).toInt(), 0, 0, 0); cv.drawPath(path, fillPaint) }
                        if (rf.spec > 0.02f) { fillPaint.color = android.graphics.Color.argb((rf.spec * 120).toInt().coerceIn(0, 255), 255, 255, 255); cv.drawPath(path, fillPaint) }
                    } else {
                        fillPaint.color = Renderer.litColor(rf)
                        cv.drawPath(path, fillPaint)
                    }
                }
            }

            // beyaz fener LED'inin ışıması: lamba merkezinden kapağın dış normali yönünde huzme + hale
            if (lamp > 0.01f) {
                val anchors = CyberdeckModel.anchors(state)
                val lampA = anchors.first { it.name == "FENER LED" }
                val p0 = proj.project(lampA.p)
                val a = (state.lidAngleDeg * Math.PI / 180.0).toFloat()
                val nrm = V3(0f, -kotlin.math.cos(a), kotlin.math.sin(a))
                val p1 = proj.project(lampA.p + nrm * 24f)
                if (p0 != null) {
                    val c0 = Offset(p0.first, p0.second)
                    val r0 = (min(w, h) * 0.12f) * (60f / p0.third).coerceIn(0.4f, 2.4f)
                    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.9f * lamp), Color(0xFFBFDFFF).copy(alpha = 0.35f * lamp), Color.Transparent), c0, r0), r0, c0, blendMode = BlendMode.Plus)
                    drawCircle(Brush.radialGradient(listOf(Color(0xFFBFDFFF).copy(alpha = 0.22f * lamp), Color.Transparent), c0, r0 * 3.4f), r0 * 3.4f, c0, blendMode = BlendMode.Plus)
                    if (p1 != null) {
                        val dx = p1.first - p0.first; val dy = p1.second - p0.second
                        val len = hypot(dx, dy).coerceAtLeast(1f)
                        val nx = -dy / len; val ny = dx / len
                        val wn = r0 * 0.25f; val wf = r0 * 1.9f
                        val beam = androidx.compose.ui.graphics.Path().apply {
                            moveTo(c0.x + nx * wn, c0.y + ny * wn); lineTo(p1.first + nx * wf, p1.second + ny * wf)
                            lineTo(p1.first - nx * wf, p1.second - ny * wf); lineTo(c0.x - nx * wn, c0.y - ny * wn); close()
                        }
                        drawPath(beam, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.45f * lamp), Color.Transparent), c0, Offset(p1.first, p1.second)), blendMode = BlendMode.Plus)
                    }
                }
            }

            // ilgi noktaları
            anchorPx.clear()
            for ((i, an) in CyberdeckModel.anchors(state).withIndex()) {
                val p = proj.project(an.p) ?: continue
                anchorPx += Triple(i, p.first, p.second)
                val sel = i == selected
                val col = if (sel) Cd.Amber else Cd.Cyan
                val r = 9.dp.toPx()
                drawCircle(col.copy(alpha = 0.18f), r * 1.9f, Offset(p.first, p.second))
                drawCircle(col, r, Offset(p.first, p.second), style = Stroke(2f))
                drawCircle(col, r * 0.28f, Offset(p.first, p.second))
            }
        }

        // ---- HUD ----
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("CİHAZ İNCELEME // 3B", style = hudText(15, Cd.Amber, FontWeight.Bold, mono = true))
                    Text("sürükle: döndür · iki parmak: yakınlaş · çift dokun: sıfırla", style = hudText(9, Cd.TextDim, mono = true))
                }
                HudButton("ÇIK", Cd.Red) { deck.back() }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val info = infoFor(selected, caps, stats, ble.scanning, wifi.scanning, nfc.reading, flipper.status.name, lightMode.name, glowPct, torch.lit, state.lidAngleDeg, if (bioOn) "ETKİN (parmak izi + PIN)" else "KAPALI (yalnız PIN)")
                if (info != null) {
                    Column(
                        Modifier.fillMaxWidth().background(Color(0xE6070D14), RoundedCornerShape(8.dp)).border(1.dp, Cd.Amber.copy(alpha = 0.7f), RoundedCornerShape(8.dp)).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(info.first, style = hudText(13, Cd.Amber, FontWeight.Bold, mono = true))
                        for (line in info.second) Text(line, style = hudText(11, Cd.Text, mono = true))
                    }
                } else {
                    Telemetry(caps, stats, ble.scanning, wifi.scanning, nfc.reading, flipper.status.name)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HudButton(if (lid.value > 50f) "KAPAĞI KAPAT" else "KAPAĞI AÇ", Cd.Cyan, Modifier.weight(1.3f), enabled = !busy) { toggleLid() }
                    HudButton(if (torch.lit) "FENER: AÇIK" else "FENER: KAPALI", if (torch.lit) Cd.Green else Cd.Amber, Modifier.weight(1.2f)) {
                        feedback.toggle(); c.torch.apply(if (torch.lit) TorchMode.OFF else TorchMode.ON)
                    }
                    HudButton(if (autoSpin) "OTO ✓" else "OTO", Cd.Cyan, Modifier.weight(0.7f)) { autoSpin = !autoSpin; feedback.button() }
                    HudButton("SIFIRLA", Cd.Amber, Modifier.weight(0.9f)) { reset(); feedback.button() }
                }
            }
        }
    }
}

private fun min(a: Float, b: Float) = if (a < b) a else b

private inline fun androidx.compose.ui.graphics.drawscope.DrawScope.drawIntoPath(pts: List<Offset>, block: (androidx.compose.ui.graphics.Path) -> Unit) {
    val p = androidx.compose.ui.graphics.Path()
    p.moveTo(pts[0].x, pts[0].y)
    for (i in 1 until pts.size) p.lineTo(pts[i].x, pts[i].y)
    p.close()
    block(p)
}

private inline fun androidx.compose.ui.graphics.drawscope.DrawScope.withNative(block: (android.graphics.Canvas) -> Unit) {
    drawContext.canvas.nativeCanvas.let(block)
}

@Composable
private fun HudButton(label: String, color: Color, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier
            .background(color.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
            .border(1.dp, color.copy(alpha = if (enabled) 0.85f else 0.3f), RoundedCornerShape(6.dp))
            .clickable(remember { MutableInteractionSource() }, null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = hudText(11, if (enabled) color else Cd.TextDim, FontWeight.Bold, mono = true), maxLines = 1) }
}

@Composable
private fun Telemetry(
    caps: com.komuta.merkezi.data.hardware.Capabilities, stats: com.komuta.merkezi.data.hardware.SystemStats?,
    bleScan: Boolean, wifiScan: Boolean, nfcRead: Boolean, flipper: String,
) {
    Column(
        Modifier.fillMaxWidth().background(Color(0xCC070D14), RoundedCornerShape(8.dp)).border(1.dp, Cd.Cyan.copy(alpha = 0.4f), RoundedCornerShape(8.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("${caps.model.uppercase()} · ANDROID ${caps.androidVersion} · API ${caps.sdk}", style = hudText(10, Cd.Amber, FontWeight.Bold, mono = true), maxLines = 1)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Dot("BLE", if (!caps.hasBle) 0 else if (bleScan) 2 else if (caps.bluetoothOn) 1 else 3)
            Dot("NFC", if (!caps.hasNfc) 0 else if (nfcRead) 2 else if (caps.nfcOn) 1 else 3)
            Dot("WiFi", if (!caps.hasWifi) 0 else if (wifiScan) 2 else if (stats?.wifiRssi != null) 1 else 3)
            Dot("IR", if (caps.hasIr) 1 else 0)
            Dot("FLAŞ", if (caps.hasFlash) 1 else 0)
            Dot("FLP", if (flipper == "READY") 1 else 3)
        }
        Text(
            "CPU %${"%.0f".format(stats?.appCpuPercent ?: 0f)} · RAM %${stats?.ramUsedPercent ?: 0} · PİL %${stats?.batteryPercent ?: 0}${if (stats?.charging == true) " ⚡" else ""} · ${"%.1f".format(stats?.batteryTempC ?: 0f)}°C",
            style = hudText(10, Cd.Cyan, mono = true), maxLines = 1,
        )
        Text("Noktalara dokunarak parçaların gerçek durumunu gör", style = hudText(9, Cd.TextDim, mono = true))
    }
}

/** durum: 0 yok, 1 hazır/açık, 2 etkin (yanıp söner), 3 kapalı/uyarı */
@Composable
private fun Dot(label: String, st: Int) {
    val color = when (st) { 0 -> Cd.Red; 1 -> Cd.Green; 2 -> Cd.Cyan; else -> Cd.Amber }
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "dot")
    val a by t.animateFloat(0.15f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(420), androidx.compose.animation.core.RepeatMode.Reverse), label = "a")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(8.dp).background(color.copy(alpha = if (st == 2) a else 1f), CircleShape))
        Text(label, style = hudText(9, Cd.Text, mono = true))
    }
}

private fun infoFor(
    idx: Int, caps: com.komuta.merkezi.data.hardware.Capabilities, stats: com.komuta.merkezi.data.hardware.SystemStats?,
    bleScan: Boolean, wifiScan: Boolean, nfcRead: Boolean, flipper: String, light: String, glow: Int, torchLit: Boolean, lid: Float, bio: String,
): Pair<String, List<String>>? {
    val names = CyberdeckModel.anchors(SceneState())
    if (idx !in names.indices) return null
    fun onoff(b: Boolean) = if (b) "AÇIK" else "KAPALI"
    return when (names[idx].name) {
        "EKRANLAR" -> "EKRANLAR" to listOf("3 OLED panel: orta ana ekran + iki yan kısayol paneli", "Ekran parlaklığı ve tarama çizgileri Ayarlar'dan değişir")
        "KLAVYE" -> "MEKANİK KLAVYE" to listOf("84 tuşlu, her tuş gerçek ve işlevsel (Türkçe Q)", "Arka ışık modu: $light · parlaklık %$glow")
        "FENER LED" -> "BEYAZ FENER LED" to listOf(
            "Durum: ${if (torchLit) "YANIYOR" else "SÖNÜK"}",
            if (caps.hasFlash) "Telefonun gerçek kamera flaşına bağlı (açık/strobe/SOS)" else "Bu telefonda flaş donanımı yok",
        )
        "MENTEŞE" -> "KAPAK MENTEŞESİ" to listOf("Kapak açıklığı: ${lid.toInt()}°", "Kapak açılırken mandallar önce serbest kalır")
        "PORT" -> "YAN PANEL" to listOf(
            "USB-C ve 3,5 mm bağlantı yuvaları",
            "Pil: %${stats?.batteryPercent ?: 0} ${if (stats?.charging == true) "(şarj oluyor)" else "(şarjda değil)"} · ${"%.1f".format(stats?.batteryTempC ?: 0f)}°C · ${"%.2f".format(stats?.batteryVoltageV ?: 0f)} V",
        )
        "ANTEN" -> "ANTENLER" to listOf(
            "Bluetooth LE: ${if (!caps.hasBle) "YOK" else if (bleScan) "TARIYOR" else onoff(caps.bluetoothOn)}",
            "WiFi: ${if (!caps.hasWifi) "YOK" else if (wifiScan) "TARIYOR" else if (stats?.wifiRssi != null) "${stats?.wifiRssi} dBm" else onoff(caps.wifiOn)}",
            "NFC: ${if (!caps.hasNfc) "YOK" else if (nfcRead) "OKUYOR" else onoff(caps.nfcOn)} · Flipper: $flipper",
        )
        "KONSOL" -> "KONTROL KONSOLU" to listOf("D-Pad, OK, HOME ve KİLİTLE: gerçek kumandalar", "Kızılötesi vericisi: ${if (caps.hasIr) "VAR" else "YOK"}")
        else -> "KİLİT SİSTEMİ" to listOf("Parmak izi + PIN (Android Keystore AES-256-GCM)", "Biyometri: $bio")
    }
}
