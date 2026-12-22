package com.komuta.merkezi.ui.inspect3d

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.positionChanged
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

/** Uygulama boyunca tek kopya (açılış animasyonu ve inceleme ekranı paylaşır). */
internal object DeckTextures {
    @Volatile private var set: TextureSet? = null
    fun get(context: android.content.Context): TextureSet =
        set ?: synchronized(this) { set ?: TextureSet(context.applicationContext).also { set = it } }
}

/** Dokular: referans görsellerden bir kez kırpılır (yarı çözünürlük). */
internal class TextureSet(context: android.content.Context) {
    val bitmaps = HashMap<Tex, Bitmap>()

    init {
        val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
        val sources = HashMap<String, Bitmap?>()
        fun src(name: String): Bitmap? = sources.getOrPut(name) {
            val id = when (name) { TexRects.ART_LOCKED -> R.drawable.art_locked; TexRects.ART_FRONT -> R.drawable.art_front; else -> R.drawable.art_deck }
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


/** Model yalnızca sahne durumu (kapak/mandal/kulp/fener) değişince yeniden kurulur; döndürürken tekrar kullanılır. */
internal object ModelCache {
    private var key: SceneState? = null
    private var faces: List<Face> = emptyList()
    fun get(state: SceneState): List<Face> {
        if (state != key) { faces = CyberdeckModel.build(state); key = state }
        return faces
    }
}

private object Gfx {
    val matrix = Matrix()
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    val bmp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val path = Path()
    val verts = FloatArray(15 * 15 * 2)
}

/** Modeli, dokuları ve fener ışımasını çizer. İnceleme ekranı ve kapak açılış animasyonu aynı çizimi kullanır. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.renderDeck(
    textures: TextureSet, state: SceneState, cam: Camera, grid: Boolean,
): Renderer.Projected {
    val w = size.width; val h = size.height
    val faces = ModelCache.get(state)
    val proj = Renderer.project(faces, cam, w, h, state.lidAngleDeg)
    val lamp = state.lamp
    val matrix = Gfx.matrix; val fillPaint = Gfx.fill; val bmpPaint = Gfx.bmp; val path = Gfx.path
            if (grid) {
            // zemin: siber ızgara (merkezden solarak)
            for (i in -8..8) {
                val a = proj.project(V3(i * 8f, -0.9f, -64f)); val b = proj.project(V3(i * 8f, -0.9f, 64f))
                val c2 = proj.project(V3(-64f, -0.9f, i * 8f)); val d = proj.project(V3(64f, -0.9f, i * 8f))
                val col = Cd.Cyan.copy(alpha = if (i == 0) 0.20f else 0.07f)
                if (a != null && b != null) drawLine(col, Offset(a.first, a.second), Offset(b.first, b.second), 1f)
                if (c2 != null && d != null) drawLine(col, Offset(c2.first, c2.second), Offset(d.first, d.second), 1f)
            }
            }
            // yumuşak zemin gölgesi: iç içe büyüyen yarı saydam dörtgenler
            for ((i, ex) in listOf(4f, 2.8f, 1.6f, 0.6f).withIndex()) {
                val sh = listOf(V3(-20f - ex, -0.85f, -13f - ex), V3(20f + ex, -0.85f, -13f - ex), V3(20f + ex, -0.85f, 33f + ex), V3(-20f - ex, -0.85f, 33f + ex)).map { proj.project(it) }
                if (sh.all { it != null }) drawIntoPath(sh.map { Offset(it!!.first, it.second) }) { p -> drawPath(p, Color.Black.copy(alpha = 0.16f + i * 0.02f)) }
            }

            // ekran ışığı zemine vurur: kapak açıldıkça önde yumuşak camgöbeği/amber yansıma (gerçekçi ışık sızması)
            if (grid) {
                val k = (state.lidAngleDeg / 100f).coerceIn(0f, 1f)
                val c = proj.project(V3(0f, -0.8f, 20f)); val e = proj.project(V3(30f, -0.8f, 20f))
                if (k > 0.05f && c != null && e != null) {
                    val rx = kotlin.math.abs(e.first - c.first)
                    scale(1f, 0.34f, Offset(c.first, c.second)) {
                        drawCircle(Brush.radialGradient(listOf(Cd.Cyan.copy(alpha = 0.16f * k), Cd.Amber.copy(alpha = 0.05f * k), Color.Transparent), Offset(c.first, c.second), rx), rx, Offset(c.first, c.second), blendMode = BlendMode.Plus)
                    }
                }
            }

            withNative { cv ->
                for (rf in proj.faces) {
                    val f = rf.src
                    path.reset()
                    path.moveTo(rf.sx[0], rf.sy[0])
                    for (i in 1 until rf.sx.size) path.lineTo(rf.sx[i], rf.sy[i])
                    path.close()
                    val bmp = textures.bitmaps[f.tex]
                    val uv = f.uv
                    if (bmp != null && uv != null && rf.sx.size == 4) {
                        var meshDone = false
                        if (f.tex != Tex.CARBON) {
                            // Android'in donanım tuvali perspektifli matrisi desteklemez: büyük dokulu yüzeyler,
                            // her ızgara noktası ayrı ayrı (perspektif doğru) izdüşürülen bir ağ ile çizilir.
                            val n = 14
                            val verts = Gfx.verts
                            var ok = true
                            var idx = 0
                            loop@ for (j in 0..n) for (i in 0..n) {
                                val u = i / n.toFloat(); val v = j / n.toFloat()
                                var px = 0f; var py = 0f; var pz = 0f
                                for (c in 0 until 4) {
                                    val wu = if (uv[c * 2] > 0.5f) u else 1f - u
                                    val wv = if (uv[c * 2 + 1] > 0.5f) v else 1f - v
                                    val wgt = wu * wv
                                    val q = f.p[c]
                                    px += q.x * wgt; py += q.y * wgt; pz += q.z * wgt
                                }
                                val pr = proj.project(V3(px, py, pz))
                                if (pr == null) { ok = false; break@loop }
                                verts[idx++] = pr.first; verts[idx++] = pr.second
                            }
                            if (ok) {
                                cv.drawBitmapMesh(bmp, n, n, verts, 0, null, 0, bmpPaint)
                                meshDone = true
                            }
                        }
                        if (!meshDone) {
                            val src = FloatArray(8) { if (it % 2 == 0) uv[it] * bmp.width else uv[it] * bmp.height }
                            val dst = floatArrayOf(rf.sx[0], rf.sy[0], rf.sx[1], rf.sy[1], rf.sx[2], rf.sy[2], rf.sx[3], rf.sy[3])
                            if (matrix.setPolyToPoly(src, 0, dst, 0, 4)) {
                                cv.save()
                                cv.clipPath(path)
                                cv.concat(matrix)
                                cv.drawBitmap(bmp, 0f, 0f, bmpPaint)
                                cv.restore()
                            }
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

            // beyaz fener LED'inin ışıması
            if (lamp > 0.01f) {
                val lampA = CyberdeckModel.anchors(state).first { it.name == "FENER LED" }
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

    return proj
}

/** Kamera animasyonu (hazır görünümler, bir noktaya odaklanma). */
private class ViewAnim(
    val yaw0: Float, val pitch0: Float, val dist0: Float, val tgt0: V3,
    val yaw1: Float, val pitch1: Float, val dist1: Float, val tgt1: V3, val dur: Float,
) { var t = 0f }

private val HOME_TGT = V3(0f, 8f, 0f)

/**
 * CİHAZI İNCELE: cihazın tam 3B modeli.
 * Tek parmak: döndür (bırakınca süzülerek durur) · iki parmak: yakınlaş + kaydır · çift dokun: sıfırla.
 */
@Composable
fun Inspect3DOverlay() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val textures = remember { DeckTextures.get(context) }

    var yaw by remember { mutableFloatStateOf(28f) }
    var pitch by remember { mutableFloatStateOf(24f) }
    var dist by remember { mutableFloatStateOf(58f) }
    var tgt by remember { mutableStateOf(HOME_TGT) }
    var autoSpin by remember { mutableStateOf(false) }
    var hudVisible by remember { mutableStateOf(true) }
    // OTO modu açılınca menüler kendiliğinden gizlenir: ekranda yalnızca çanta kalır
    LaunchedEffect(autoSpin) { if (autoSpin) hudVisible = false }
    val lid = remember { Animatable(100f) }
    val latchL = remember { Animatable(1f) }
    val latchR = remember { Animatable(1f) }
    val handle = remember { Animatable(0f) }
    var busy by remember { mutableStateOf(false) }
    var spinVel by remember { mutableFloatStateOf(0f) }
    var pitchVel by remember { mutableFloatStateOf(0f) }
    var interacting by remember { mutableStateOf(false) }
    var anim by remember { mutableStateOf<ViewAnim?>(null) }

    // Bu ekrandaki fener yalnızca modeldeki LED'dir; telefonun gerçek flaşı yanmaz.
    var lampOn by remember { mutableStateOf(false) }
    val lamp by animateFloatAsState(if (lampOn) 1f else 0f, tween(if (lampOn) 50 else 260), label = "lamp3d")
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

    fun goTo(y: Float, p: Float, d: Float, t: V3 = HOME_TGT, dur: Float = 0.55f) {
        spinVel = 0f; pitchVel = 0f; autoSpin = false
        // en kısa yönden dön
        var target = y
        while (target - yaw > 180f) target -= 360f
        while (target - yaw < -180f) target += 360f
        anim = ViewAnim(yaw, pitch, dist, tgt, target, p, d, t, dur)
    }
    fun reset() { goTo(28f, 24f, 58f) }

    // kare döngüsü: hazır görünüm animasyonu, süzülme (inertia), otomatik dönüş
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            val now = withFrameNanos { it }
            val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceAtMost(0.05f)
            last = now
            if (interacting) { anim = null; continue }
            val a = anim
            if (a != null) {
                a.t += dt / a.dur
                val k = a.t.coerceIn(0f, 1f)
                val e = k * k * (3f - 2f * k)
                yaw = a.yaw0 + (a.yaw1 - a.yaw0) * e
                pitch = a.pitch0 + (a.pitch1 - a.pitch0) * e
                dist = a.dist0 + (a.dist1 - a.dist0) * e
                tgt = V3(a.tgt0.x + (a.tgt1.x - a.tgt0.x) * e, a.tgt0.y + (a.tgt1.y - a.tgt0.y) * e, a.tgt0.z + (a.tgt1.z - a.tgt0.z) * e)
                if (a.t >= 1f) anim = null
            } else if (autoSpin) {
                yaw += 20f * dt
            } else if (abs(spinVel) > 0.6f || abs(pitchVel) > 0.6f) {
                yaw += spinVel * dt
                pitch = (pitch + pitchVel * dt).coerceIn(4f, 88f)
                val f = kotlin.math.exp(-3.4f * dt)
                spinVel *= f; pitchVel *= f
            } else { spinVel = 0f; pitchVel = 0f }
        }
    }

    fun toggleLid() {
        if (busy) return
        busy = true
        scope.launch {
            if (lid.value > 50f) {
                feedback.caseClose()
                lid.animateTo(0f, tween(1300, easing = FastOutSlowInEasing))
                feedback.latchClose()
                launch { latchL.animateTo(0f, spring(0.55f, 600f)) }
                latchR.animateTo(0f, spring(0.55f, 600f))
            } else {
                feedback.latchOpen()
                launch { latchL.animateTo(1f, spring(0.5f, 500f)) }
                launch { delay(70); latchR.animateTo(1f, spring(0.5f, 500f)) }
                delay(420)
                feedback.caseOpen()
                lid.animateTo(100f, tween(1400, easing = FastOutSlowInEasing))
            }
            busy = false
        }
    }
    fun flipLatch(a: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>) {
        val open = a.targetValue < 0.5f
        if (open) feedback.latchOpen() else feedback.latchClose()
        scope.launch { a.animateTo(if (open) 1f else 0f, spring(0.45f, 520f)) }
    }
    fun flipHandle() {
        val up = handle.targetValue < 0.5f
        feedback.button()
        scope.launch { handle.animateTo(if (up) 1f else 0f, spring(0.38f, 90f)) }
    }
    fun zoomBy(f: Float) { anim = null; dist = (dist * f).coerceIn(30f, 120f); feedback.dial() }

    // Yön tuşları bu ekranda kullanılmaz; yalnızca harf kısayolları ve Enter/OK.
    OnDeckKey { key ->
        when (key) {
            DeckKey.Ok, DeckKey.Enter -> toggleLid()
            is DeckKey.Text -> when (key.value.lowercase()) {
                "r" -> reset()
                "f" -> lampOn = !lampOn
                "o" -> autoSpin = !autoSpin
                "k" -> toggleLid()
                "+", "=" -> zoomBy(0.8f)
                "-" -> zoomBy(1.25f)
                else -> {}
            }
            else -> {}
        }
    }

    val density = LocalDensity.current
    val anchorPx = remember { ArrayList<Triple<Int, Float, Float>>() }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF05080D), Color(0xFF0C1622), Color(0xFF05080D))))) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { hudVisible = !hudVisible; feedback.button() },
                        onTap = { pos ->
                            val hit = anchorPx.minByOrNull { hypot(it.second - pos.x, it.third - pos.y) }
                            if (hit != null && hypot(hit.second - pos.x, hit.third - pos.y) < 44f * density.density) {
                                when (hit.first) {
                                    1 -> flipHandle()
                                    2 -> flipLatch(latchL)
                                    3 -> flipLatch(latchR)
                                    else -> {}
                                }
                            }
                        },
                    )
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val first = awaitFirstDown(requireUnconsumed = false)
                        // küçük parmak titremesi dokunmayı "sürükleme" yapıp çift dokunuşu bozmasın: eşik aşılana kadar olay tüketilmez
                        var slopPassed = false
                        interacting = true
                        spinVel = 0f; pitchVel = 0f; autoSpin = false
                        var vx = 0f; var vy = 0f
                        var lastMoveMs = 0L
                        var lastUp = 0L
                        do {
                            val ev = awaitPointerEvent()
                            lastUp = ev.changes.firstOrNull()?.uptimeMillis ?: lastUp
                            val down = ev.changes.filter { it.pressed }
                            if (down.size >= 2 || (down.size == 1 && (down[0].position - first.position).getDistance() > viewConfiguration.touchSlop)) slopPassed = true
                            if (down.size == 1) {
                                val ch = down[0]
                                val d = ch.position - ch.previousPosition
                                val dtS = ((ch.uptimeMillis - ch.previousUptimeMillis).coerceAtLeast(1L)) / 1000f
                                val k = 0.26f
                                yaw -= d.x * k
                                pitch = (pitch + d.y * k).coerceIn(4f, 88f)
                                vx = vx * 0.55f + (-d.x * k / dtS) * 0.45f
                                vy = vy * 0.55f + (d.y * k / dtS) * 0.45f
                                lastMoveMs = ch.uptimeMillis
                            } else if (down.size >= 2) {
                                val a = down[0]; val b = down[1]
                                val d0 = hypot(a.previousPosition.x - b.previousPosition.x, a.previousPosition.y - b.previousPosition.y)
                                val d1 = hypot(a.position.x - b.position.x, a.position.y - b.position.y)
                                if (d0 > 8f && d1 > 8f) dist = (dist * d0 / d1).coerceIn(30f, 120f)
                                val mid = (a.position + b.position) / 2f
                                val mid0 = (a.previousPosition + b.previousPosition) / 2f
                                val m = mid - mid0
                                val yr = Math.toRadians(yaw.toDouble())
                                val scale = dist * 0.0011f * (1080f / size.width)
                                val rx = kotlin.math.cos(yr).toFloat(); val rz = -kotlin.math.sin(yr).toFloat()
                                tgt = V3(
                                    (tgt.x - m.x * scale * rx).coerceIn(-24f, 24f),
                                    (tgt.y + m.y * scale).coerceIn(-2f, 26f),
                                    (tgt.z - m.x * scale * rz).coerceIn(-14f, 34f),
                                )
                                vx = 0f; vy = 0f
                            }
                            if (slopPassed) ev.changes.forEach { if (it.positionChanged()) it.consume() }
                        } while (ev.changes.any { it.pressed })
                        interacting = false
                        val fresh = lastUp - lastMoveMs < 90L
                        if (fresh) { spinVel = vx.coerceIn(-420f, 420f); pitchVel = vy.coerceIn(-300f, 300f) }
                    }
                },
        ) {
            val w = size.width; val h = size.height
            val state = SceneState(lid.value, lamp, latchL.value, latchR.value, handle.value)
            val cam = Camera(yaw, pitch, dist, tgt)
            val proj = renderDeck(textures, state, cam, grid = true)
            // dokunma noktaları (görünmez): kulp ve mandallar
            anchorPx.clear()
            for ((i, an) in CyberdeckModel.anchors(state).withIndex()) {
                val p = proj.project(an.p) ?: continue
                anchorPx += Triple(i, p.first, p.second)
            }
        }

        // ---- HUD (ekrana iki kez dokununca açılır/kapanır) ----
        androidx.compose.animation.AnimatedVisibility(hudVisible, enter = androidx.compose.animation.fadeIn(tween(220)), exit = androidx.compose.animation.fadeOut(tween(220))) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    HudButton("◀ GERİ", Cd.Amber, Modifier.width(96.dp)) { feedback.button(); deck.back() }
                    Text("CİHAZ İNCELEME 3B", style = hudText(14, Cd.Amber, FontWeight.Bold, mono = true))
                    HudButton("⌂ ANA", Cd.Cyan, Modifier.width(96.dp)) { feedback.button(); deck.home() }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HudButton("ÖN", Cd.Cyan, Modifier.weight(1f), small = true) { feedback.button(); goTo(0f, 20f, 56f) }
                    HudButton("ARKA", Cd.Cyan, Modifier.weight(1.2f), small = true) { feedback.button(); goTo(180f, 20f, 64f) }
                    HudButton("SOL", Cd.Cyan, Modifier.weight(1f), small = true) { feedback.button(); goTo(-90f, 18f, 66f) }
                    HudButton("SAĞ", Cd.Cyan, Modifier.weight(1f), small = true) { feedback.button(); goTo(90f, 18f, 66f) }
                    HudButton("ÜST", Cd.Cyan, Modifier.weight(1f), small = true) { feedback.button(); goTo(0f, 86f, 68f) }
                    HudButton("3/4", Cd.Amber, Modifier.weight(1f), small = true) { feedback.button(); reset() }
                }
                Text("tek parmak: döndür · iki parmak: yakınlaş/kaydır · çift dokun: menüleri gizle/göster · kulp ve mandallara dokun: oynat", style = hudText(9, Cd.TextDim, mono = true), maxLines = 1)
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp >= 560) Telemetry(caps, stats, ble.scanning, wifi.scanning, nfc.reading, flipper.status.name)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HudButton(if (lid.value > 50f) "KAPAĞI KAPAT" else "KAPAĞI AÇ", Cd.Cyan, Modifier.weight(1.4f), enabled = !busy) { toggleLid() }
                    HudButton(if (lampOn) "FENER ●" else "FENER ○", if (lampOn) Cd.Green else Cd.Amber, Modifier.weight(1f)) {
                        feedback.toggle(); lampOn = !lampOn
                    }
                    HudButton(if (autoSpin) "OTO ✓" else "OTO", Cd.Cyan, Modifier.weight(0.8f)) { autoSpin = !autoSpin; anim = null; feedback.button() }
                    HudButton("−", Cd.Cyan, Modifier.weight(0.55f)) { feedback.button(); zoomBy(1.25f) }
                    HudButton("+", Cd.Cyan, Modifier.weight(0.55f)) { feedback.button(); zoomBy(0.8f) }
                }
            }
        }
        }
    }
}

@Composable
private fun RoundBtn(label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp).background(Color(0xCC070D14), CircleShape).border(1.5.dp, Cd.Cyan.copy(alpha = 0.8f), CircleShape)
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = hudText(22, Cd.Cyan, FontWeight.Bold, mono = true)) }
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
private fun HudButton(label: String, color: Color, modifier: Modifier = Modifier, enabled: Boolean = true, small: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier
            .background(color.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
            .border(1.dp, color.copy(alpha = if (enabled) 0.85f else 0.3f), RoundedCornerShape(6.dp))
            .clickable(remember { MutableInteractionSource() }, null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = if (small) 7.dp else 11.dp),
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

/**
 * Kilit açılırken/kapanırken kapağın gerçek menteşe hareketi: yalnızca çanta 3B modelle çizilir
 * (kumanda tablası yok), mandallar önce bırakır, kapak arka menteşeden ön tarafa doğru kalkar.
 * Uçlarda referans görsellere yumuşak geçiş yapılır.
 */
@Composable
fun CaseOpening3D(lid: Float, latch: Float, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val textures = remember { DeckTextures.get(context) }
    val fade = minOf(1f, lid / 0.07f, (1f - lid) / 0.09f).coerceIn(0f, 1f)
    Canvas(modifier.graphicsLayer { alpha = fade }) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF070B11), Color(0xFF0E1621), Color(0xFF070B11))))
        val ang = (lid * 100f).coerceIn(0f, 100f)
        val e = lid.coerceIn(0f, 1f)
        val lt = latch.coerceIn(0f, 1f)
        val cam = Camera(0f, 24f - 4f * e, 56f, V3(0f, 8f + 4f * e, 0f))
        renderDeck(textures, SceneState(ang, 0f, lt, lt, 0f), cam, grid = false)
    }
}
