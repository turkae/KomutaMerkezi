package com.komuta.merkezi.ui.screens

import com.komuta.merkezi.ui.components.cyberdeck.motionFloat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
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
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Kontrollerin LED renk paleti (0 = kapalı). */
private val LedNames = listOf("KAPALI", "KEHRİBAR", "CYAN", "YEŞİL", "KIRMIZI", "MOR", "BEYAZ")
private val LedColors = listOf(Color.Transparent, Cd.Amber, Cd.Cyan, Cd.Green, Cd.Red, Color(0xFFB36BFF), Color(0xFFF2F6FF))

private data class Hold(val title: String, val sub: String, val cx: Float, val cy: Float)

/**
 * Klavyenin çevresindeki fiziksel kontroller. Referans görseldeki gerçek parçaların üstünde çalışır:
 * basılınca parça gerçekten yuvasına batar (aynı görselden kırpılan parça küçülür, çevresinde gölge/iç gölge oluşur),
 * bırakınca yay gibi geri döner; mekanik ses ve titreşim eşlik eder.
 *
 *  - Sol büyük topuz: klavye ışığı kademesi (her basışta +1: kapalı · 1 · 2 · 3 tam parlak · 4 rengarenk)
 *  - Ortadaki iki topuz: ekran teması (sol = önceki, sağ = sonraki; 5 tema)
 *  - Sağ küçük topuz: klavye ışık modu (sabit / nefes / reaktif / gizlilik)
 *  - Sağ anahtar: uygulama seslerini aç/kapat (gerçek çevirmeli anahtar gibi yatar)
 *  - Sol dört çelik direk: her biri kendi LED rengi (dokun = sonraki renk)
 *  - İz topu: sürükle = yön, dokun = OK, uzun bas = halka LED rengi
 */
@Composable
fun ArtControls(g: StageGeo, running: Boolean, onZoom: () -> String) {
    val c = LocalContainer.current
    val vm = LocalDeck.current
    val feedback = LocalFeedback.current
    val s = c.settings
    val img = LocalDeckImage.current
    val level by s.kbLevel.collectAsState()
    val themeIdx by s.deckTheme.collectAsState()
    val soundOn by s.soundOn.collectAsState()
    val mode by s.lightMode.collectAsState()
    val ledSel by s.ledColors.collectAsState()
    val theme = DeckTheme.of(themeIdx)

    // Açıklama yalnızca parmak kontrolün üstünde basılı tutulurken görünür (dokunup bırakınca çıkmaz).
    var hold by remember { mutableStateOf<Hold?>(null) }
    var pending by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun startHint(make: () -> Hold) {
        pending?.cancel()
        pending = scope.launch { delay(380); hold = make() }
    }
    fun endHint() { pending?.cancel(); hold = null }

    // ---- sol büyük topuz: klavye ışığı kademesi ----
    val levelText = listOf("KAPALI", "KADEME 1/3", "KADEME 2/3", "KADEME 3/3 · TAM", "RENKLİ · RGB")
    CapControl(
        g, img, 169f, 834f, hitR = 34f, capR = 28f, accent = Cd.Amber,
        onDown = { feedback.pressDown(); startHint { Hold("KLAVYE IŞIĞI · ${levelText[level]}", "bas: +1 kademe · uzun bas: −1", 169f, 834f) } },
        onUp = { endHint() },
        onTap = {
            val n = (level + 1) % 5
            s.setKbLevel(n)
            feedback.knobTick(); feedback.lightLevel(n == 4)
        },
        onLong = {
            val n = (level + 4) % 5
            s.setKbLevel(n); feedback.knobTick(); feedback.lightLevel(false)
        },
        glow = { if (level == 4) null else if (level == 0) Cd.Amber.copy(alpha = 0.25f) else Cd.Amber },
        glowStrength = level / 3f,
        rainbowGlow = level == 4,
    ) { p -> knobPointer(p, level / 4f, Cd.Amber, rainbow = level == 4) }

    // ---- orta iki topuz: tema ----
    val themeFrac = themeIdx / 5f
    for ((i, cx) in listOf(757f, 815f).withIndex()) {
        val step = if (i == 0) -1 else 1
        CapControl(
            g, img, cx, 760f, hitR = 24f, capR = 18f, accent = theme.accent,
            onDown = { feedback.pressDown(); startHint { Hold("EKRAN TEMASI · ${theme.label}", if (step < 0) "bas: önceki tema" else "bas: sonraki tema", cx, 760f) } },
            onUp = { endHint() },
            onTap = {
                val n = ((themeIdx + step) % 6 + 6) % 6
                s.setDeckTheme(n)
                feedback.knobTick(); feedback.themeSwap()
            },
            glow = { theme.accent }, glowStrength = 0.6f,
        ) { p -> knobPointer(p, themeFrac, theme.accent, rainbow = false) }
    }

    // ---- sağ küçük topuz: ışık modu ----
    CapControl(
        g, img, 966f, 840f, hitR = 23f, capR = 18f, accent = Cd.Cyan,
        onDown = { feedback.pressDown(); startHint { Hold("IŞIK MODU · ${mode.label}", "bas: sabit / nefes / reaktif / gizlilik", 966f, 840f) } },
        onUp = { endHint() },
        onTap = {
            val n = mode.next(1)
            s.setLightMode(n)
            feedback.knobTick(); feedback.toggle()
        },
        glow = { Cd.Cyan }, glowStrength = 0.5f,
    ) { p -> knobPointer(p, mode.ordinal / 3f, Cd.Cyan, rainbow = false) }

    // ---- anahtar: ses ----
    ToggleSwitch(g, img, 916f, 858f, on = soundOn, onHint = { startHint { Hold("SES · ${if (soundOn) "AÇIK" else "KAPALI"}", "bas: uygulama seslerini aç/kapat", 916f, 838f) } }, onUp = { endHint() }) {
        feedback.toggle()
        s.setSoundOn(!soundOn)
    }

    // ---- dört direk ----
    val posts = listOf(130f to 890f, 173f to 887f, 117f to 955f, 160f to 953f)
    for ((i, p) in posts.withIndex()) {
        val idx = ledSel[i]
        CapControl(
            g, img, p.first, p.second, hitR = 21f, capR = 14f, accent = LedColors[idx.coerceAtLeast(1)],
            onDown = { feedback.pressDown(); startHint { Hold("LED ${i + 1} · ${LedNames[idx]}", "bas: sonraki renk", p.first, p.second) } },
            onUp = { endHint() },
            onTap = {
                val n = (idx + 1) % 7
                s.setLedColor(i, n)
                feedback.postClick()
            },
            glow = { if (idx == 0) null else LedColors[idx] }, glowStrength = 1f,
            tipUp = true,
        ) { }
    }

    // ---- iz topu ----
    Trackball(g, img, 964f, 955.5f, 26f, running, vm::press, LedColors[ledSel[4]], onUse = { endHint() }, onHint = { startHint { Hold("JOYSTİK · LED ${LedNames[ledSel[4]]}", "eğ: yön (tekrarlı) · dokun: OK · uzun bas: LED", 964f, 955.5f) } }, onUp = { endHint() }, onColor = {
        val n = (ledSel[4] + 1) % 7
        s.setLedColor(4, n)
        feedback.postClick()
    })

    // ---- basılı tutma açıklaması: küçük, sabit genişlikte, ekran sınırları içinde ----
    hold?.let { h ->
        val w = 176f
        val x = (h.cx - w / 2f).coerceIn(10f, 1125f - w - 10f)
        val y = (h.cy - 74f).coerceAtLeast(10f)
        Box(
            Modifier.offset(g.x(x), g.y(y)).width(g.x(w))
                .background(Color(0xF00A0F16), RoundedCornerShape(4.dp))
                .border(0.8.dp, Cd.Amber.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
                .padding(horizontal = 5.dp, vertical = 3.dp),
        ) {
            androidx.compose.foundation.layout.Column {
                Text(h.title, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = 7.sp, lineHeight = 9.sp, color = Cd.Amber, maxLines = 1)
                Text(h.sub, fontFamily = Mono, fontSize = 6.sp, lineHeight = 8.sp, color = Color(0xFFB8C7D4), maxLines = 2)
            }
        }
    }
}

// -------------------------------------------------------------------------------------------------
// Çizim yardımcıları
// -------------------------------------------------------------------------------------------------

private const val KREF = 1296f / ART_W

/** Referans görselden kırpılan parçayı, yuvasına batmış gibi çizer. [s]: ölçek (1 = yerinde), [down]: 0..1 basılma derinliği. */
private fun DrawScope.drawSunkCap(
    img: ImageBitmap, cxRef: Float, cyRef: Float, capR: Float, boxR: Float,
    s: Float, down: Float, accent: Color, shift: Offset = Offset.Zero, flipY: Float = 1f, grow: Float = 1f,
) {
    val p = size.width / (2f * boxR)          // piksel / referans birimi
    val c = center
    val capPx = capR * p
    val sc = (s * grow)
    // yuva gölgesi
    drawCircle(Color(0xFF020305).copy(alpha = 0.82f * down.coerceIn(0f, 1f) + 0.0f), capPx * 1.07f, c)
    val src = IntOffset(((cxRef - capR) * KREF).toInt(), ((cyRef - capR) * KREF).toInt())
    val srcSize = IntSize((2f * capR * KREF).toInt(), (2f * capR * KREF).toInt())
    val r = capPx * sc
    val clip = Path().apply { addOval(Rect(c.x - r, c.y - r, c.x + r, c.y + r)) }
    clipPath(clip) {
        withTransform({
            translate(shift.x, shift.y)
            if (flipY != 1f) scale(1f, flipY, pivot = c)
        }) {
            drawImage(
                img, src, srcSize,
                IntOffset((c.x - r).toInt(), (c.y - r).toInt()), IntSize((2f * r).toInt(), (2f * r).toInt()),
                filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
            )
        }
        // basılınca yüzey kararır, kenarlarda iç gölge
        drawCircle(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.5f * down)), c, r), r, c)
    }
    // üst-sol iç gölge hilali (ışık sol üstten): çökme derinliği
    drawArc(Color.Black.copy(alpha = 0.6f * down), 125f, 190f, false, c - Offset(r, r), Size(2 * r, 2 * r), style = Stroke(capPx * 0.12f * down + 0.01f))
    // alt-sağ ince parlak kenar (kenar ışığı)
    drawArc(Color.White.copy(alpha = 0.28f * down), -55f, 170f, false, c - Offset(r * 1.04f, r * 1.04f), Size(2.08f * r, 2.08f * r), style = Stroke(capPx * 0.05f))
    drawCircle(accent.copy(alpha = 0.55f * down), r * 1.03f, c, style = Stroke(capPx * 0.07f), blendMode = BlendMode.Plus)
}

/** Topuz üstündeki gösterge çizgisi (çizilen parça kırpımının üstüne). */
private fun DrawScope.knobPointer(p: Float, frac: Float, color: Color, rainbow: Boolean) {
    val c = center
    val k = size.minDimension / 2f / 1.3f
    val ang = Math.toRadians(-225.0 + 270.0 * frac)
    val dir = Offset(cos(ang).toFloat(), -sin(ang).toFloat())
    drawLine(if (rainbow) Color.White else color.copy(alpha = 0.95f), c + dir * (k * 0.22f), c + dir * (k * 0.78f), k * 0.12f, StrokeCap.Round)
    drawLine(Color.White.copy(alpha = 0.45f), c + dir * (k * 0.22f), c + dir * (k * 0.78f), k * 0.04f, StrokeCap.Round)
}

/** Basılabilir kontrol: kırpılmış parça batar, altından renkli ışık yanar. */
@Composable
private fun CapControl(
    g: StageGeo, img: ImageBitmap, cx: Float, cy: Float, hitR: Float, capR: Float, accent: Color,
    onDown: () -> Unit = {}, onUp: () -> Unit = {}, onTap: () -> Unit, onLong: (() -> Unit)? = null,
    glow: () -> Color?, glowStrength: Float, rainbowGlow: Boolean = false, tipUp: Boolean = false,
    extra: DrawScope.(Float) -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val down by animateFloatAsState(if (pressed) 1f else 0f, tween(if (pressed) 40 else 170), label = "capDown")
    val sc by animateFloatAsState(
        if (pressed) 0.88f else 1f,
        if (pressed) tween(45) else spring(dampingRatio = 0.38f, stiffness = Spring.StiffnessMediumLow), label = "capScale",
    )
    val boxR = hitR * 1.3f
    val upDown by rememberUpdatedState(onDown)
    val upUp by rememberUpdatedState(onUp)
    val upTap by rememberUpdatedState(onTap)
    val upLong by rememberUpdatedState(onLong)
    val feedback = LocalFeedback.current
    val hue = if (rainbowGlow) {
        val tr = androidx.compose.animation.core.rememberInfiniteTransition(label = "hue")
        tr.motionFloat(0f, 360f, androidx.compose.animation.core.infiniteRepeatable(tween(3000, easing = androidx.compose.animation.core.LinearEasing)), label = "h", still = 200f).value
    } else 0f
    Box(
        Modifier.disc(g, cx, cy, boxR).pointerInput(Unit) {
            detectTapGestures(
                onPress = {
                    pressed = true
                    upDown()
                    val ok = tryAwaitRelease()
                    pressed = false
                    upUp()
                    if (ok) feedback.pressUp()
                },
                onTap = { upTap() },
                onLongPress = { upLong?.invoke() },
            )
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c0 = if (tipUp) center + Offset(0f, -size.width * 0.12f) else center
            val col = if (rainbowGlow) Color.hsv(hue, 1f, 1f) else glow()
            val pr = size.width / 2f / 1.3f
            if (col != null) {
                val a = (0.12f + 0.38f * glowStrength.coerceIn(0f, 1f)) + 0.35f * down
                drawCircle(Brush.radialGradient(listOf(col.copy(alpha = a.coerceIn(0f, 1f)), Color.Transparent), c0, pr * 2.0f), pr * 2.0f, c0, blendMode = BlendMode.Plus)
            }
            if (down > 0.01f || abs(sc - 1f) > 0.004f) drawSunkCap(img, cx, cy, capR, boxR, sc, down, accent, grow = 1f)
            extra(1f)
        }
    }
}

/**
 * Çevirmeli anahtar: kol gerçekten yatar. Kolun aynı görselden kırpılan resmi, menteşe noktasında dikey ölçeklenip çevrilir;
 * eski kolun yerine yanındaki levha dokusu yamanır. Yaylı sıçramayla oturur.
 */
@Composable
private fun ToggleSwitch(g: StageGeo, img: ImageBitmap, cx: Float, pivotY: Float, on: Boolean, onHint: () -> Unit, onUp: () -> Unit, onToggle: () -> Unit) {
    val hint by rememberUpdatedState(onHint)
    val up by rememberUpdatedState(onUp)
    val flip = remember { Animatable(if (on) 1f else -0.55f) }
    LaunchedEffect(on) { flip.animateTo(if (on) 1f else -0.55f, spring(dampingRatio = 0.4f, stiffness = 650f)) }
    var pressed by remember { mutableStateOf(false) }
    val down by animateFloatAsState(if (pressed) 1f else 0f, tween(50), label = "swDown")
    val tap by rememberUpdatedState(onToggle)
    val boxR = 56f
    val cyBox = pivotY - 4f
    // çizim katmanı (dokunmaya kapalı) + dar dokunma alanı
    Canvas(Modifier.disc(g, cx, cyBox, boxR)) {
        val p = size.width / (2f * boxR)
        val py = size.height / (2f * boxR)
        val c = center
        fun px(x: Float, y: Float) = Offset(c.x + (x - cx) * p, c.y + (y - cyBox) * py)
        val hw = 8f; val top = 812f; val patchEnd = 843f
        val pv = px(cx, pivotY - 6f)
        if (flip.value < 0.985f) {
            // eski kolun yerine plaka dokusu (yalnız kolun üst kısmı; yuva halkası korunur)
            val srcP = IntOffset((887f * KREF).toInt(), (top * KREF).toInt())
            val srcS = IntSize((2 * hw * KREF).toInt(), ((patchEnd - top) * KREF).toInt())
            val d0 = px(cx - hw, top)
            drawImage(img, srcP, srcS, IntOffset(d0.x.toInt(), d0.y.toInt()), IntSize((2 * hw * p).toInt() + 1, ((patchEnd - top) * py).toInt() + 1), filterQuality = androidx.compose.ui.graphics.FilterQuality.High)
            // yuva boşluğu: kolun girdiği koyu açıklık
            drawOval(Brush.radialGradient(listOf(Color(0xFF05070A), Color(0xFF30353C)), pv, 9f * p), pv - Offset(8.5f * p, 3.6f * py), Size(17f * p, 7.2f * py))
            // kol: dönen metal çubuk (flip -1 = tam aşağı, 1 = tam yukarı); yukarıda uzun, aşağıda kısaltılmış
            val f = flip.value
            val len = 38f
            val tip = px(cx + (1f - f) * 1.2f, pivotY - 6f - f * len * (if (f >= 0f) 1f else 0.9f))
            val tw = 5.6f * p
            drawLine(Color.Black.copy(alpha = 0.35f), pv + Offset(2.5f * p, 2f * py), tip + Offset(2.5f * p, 2f * py), tw + 1.5f * p, StrokeCap.Round)
            drawLine(Brush.horizontalGradient(listOf(Color(0xFF6E5A36), Color(0xFFE8D6A8), Color(0xFF7A6540)), minOf(pv.x, tip.x) - tw / 2, maxOf(pv.x, tip.x) + tw / 2), pv, tip, tw, StrokeCap.Round)
            drawCircle(Color.White.copy(alpha = 0.55f), 1.2f * p, tip - Offset(0.8f * p, 1.0f * py + (if (f < 0f) 0f else 0f)))
            // yuva ön dudağı (kol üzerine biner)
            drawOval(Color(0xFF2A2E34), pv - Offset(8.5f * p, 3.6f * py), Size(17f * p, 7.2f * py), style = Stroke(1.6f * p))
        }
        // durum LED'i
        val led = if (on) Cd.Green else Cd.Red
        val lc = px(cx - 17f, pivotY + 9f)
        drawCircle(Brush.radialGradient(listOf(led.copy(alpha = 0.75f), Color.Transparent), lc, 11f * p), 11f * p, lc, blendMode = BlendMode.Plus)
        drawCircle(Color(0xFF0A0C10), 3.4f * p, lc)
        drawCircle(led, 2.5f * p, lc)
        drawCircle(Color.White.copy(alpha = 0.6f), 0.9f * p, lc - Offset(0.8f * p, 0.8f * p))
        if (down > 0f) drawCircle(Cd.Amber.copy(alpha = 0.25f * down), 24f * p, px(cx, pivotY), blendMode = BlendMode.Plus)
    }
    Box(
        Modifier.disc(g, cx, pivotY - 20f, 22f).pointerInput(Unit) {
            detectTapGestures(onPress = { pressed = true; hint(); tryAwaitRelease(); pressed = false; up() }, onTap = { tap() })
        },
    )
}

/**
 * Analog joystick: dokununca çubuk parmakla eğilir, bırakınca yaylı sıçramayla merkeze döner.
 * Eğim yönü yön tuşu üretir (ölü bölge dışında); eğim büyüdükçe tekrar hızı artar. Dokun = OK, uzun bas = halka LED rengi.
 * Resimdeki cam iz topunun yerine, aynı soket içinde gerçek bir joystick çizilir.
 */
@Composable
private fun Trackball(
    g: StageGeo, img: ImageBitmap, cx: Float, cy: Float, r: Float, running: Boolean, press: (DeckKey) -> Unit,
    ringColor: Color, onUse: () -> Unit, onHint: () -> Unit, onUp: () -> Unit, onColor: () -> Unit,
) {
    val feedback = LocalFeedback.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var down by remember { mutableStateOf(false) }
    val defl = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var raw by remember { mutableStateOf(Offset.Zero) }
    var dragging by remember { mutableStateOf(false) }
    val run by rememberUpdatedState(running)
    val pr by rememberUpdatedState(press)
    val use by rememberUpdatedState(onUse)
    val col by rememberUpdatedState(onColor)
    val hintCb by rememberUpdatedState(onHint)
    val upCb by rememberUpdatedState(onUp)
    val dn by animateFloatAsState(if (down) 1f else 0f, tween(if (down) 40 else 200), label = "joyDown")

    // yön ve tekrar: ölü bölgeyi aşınca hemen bir tuş, sonra eğime göre hızlanan tekrar
    val v = defl.value
    val mag = kotlin.math.hypot(v.x, v.y)
    val dir: DeckKey? = if (mag < 0.38f) null else if (abs(v.x) >= abs(v.y)) (if (v.x > 0) DeckKey.Right else DeckKey.Left) else (if (v.y > 0) DeckKey.Down else DeckKey.Up)
    val magState by rememberUpdatedState(mag)
    LaunchedEffect(dir) {
        if (dir == null) return@LaunchedEffect
        use()
        feedback.ballRoll(); if (run) pr(dir)
        delay(520)
        while (true) {
            feedback.ballRoll(); if (run) pr(dir)
            delay((380f - 190f * ((magState - 0.38f) / 0.62f).coerceIn(0f, 1f)).toLong())
        }
    }

    val boxR = r * 1.7f
    Box(
        Modifier.rect(g, cx - boxR, cy - boxR - 30f, cx + boxR, cy + boxR)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = { down = true; feedback.pressDown(); hintCb(); val ok = tryAwaitRelease(); down = false; upCb(); if (ok) feedback.pressUp() },
                    onDoubleTap = { use(); if (run) { feedback.pressUp(); pr(DeckKey.Ok) } },
                    onLongPress = { col() },
                )
            }
            .pointerInput(Unit) {
                val maxPx = 30.dp.toPx()
                var lock = 0 // 0 serbest, 1 yatay, 2 dikey
                fun follow(target: Offset) { scope.launch { defl.animateTo(target, spring(0.85f, 700f)) } }
                detectDragGestures(
                    onDragStart = { dragging = true; raw = Offset.Zero; lock = 0 },
                    onDragEnd = { dragging = false; raw = Offset.Zero; scope.launch { defl.animateTo(Offset.Zero, spring(0.30f, 300f)) } },
                    onDragCancel = { dragging = false; raw = Offset.Zero; scope.launch { defl.animateTo(Offset.Zero, spring(0.30f, 300f)) } },
                ) { ch, d ->
                    ch.consume()
                    // yavaş, hassas: parmak hareketinin yarısı kadar; tek eksende kilitlenir (yatay veya dikey)
                    raw += d * 0.55f
                    raw = Offset(raw.x.coerceIn(-maxPx, maxPx), raw.y.coerceIn(-maxPx, maxPx))
                    if (lock == 0) {
                        if (abs(raw.x) > 5.dp.toPx() || abs(raw.y) > 5.dp.toPx()) lock = if (abs(raw.x) >= abs(raw.y)) 1 else 2
                    } else if (abs(raw.x) < 0.18f * maxPx && abs(raw.y) < 0.18f * maxPx) lock = 0
                    val t = when (lock) {
                        1 -> Offset(raw.x / maxPx, 0f)
                        2 -> Offset(0f, raw.y / maxPx)
                        else -> Offset.Zero
                    }
                    follow(t)
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val p = size.width / (2f * boxR)
            val py = size.height / (2f * boxR + 30f)
            val d0 = defl.value
            val c = Offset(size.width / 2f, (boxR + 30f) * py)
            fun e(x: Float, y: Float) = Offset(c.x + x * p, c.y + y * py)
            fun sz(w: Float, h: Float) = Size(w * p, h * py)
            // halka LED: soket kenarında ince ışık çizgisi
            if (ringColor.alpha > 0f) {
                val tl = e(-39f, -27f); val s2 = sz(78f, 54f)
                drawOval(ringColor.copy(alpha = 0.16f + 0.16f * dn), tl, s2, style = Stroke(5.5f * p), blendMode = BlendMode.Plus)
                drawOval(ringColor.copy(alpha = 0.60f + 0.35f * dn), tl, s2, style = Stroke(1.5f * p), blendMode = BlendMode.Plus)
            }
            // yön LED'leri
            val dots = listOf(DeckKey.Up to Offset(0f, -33f), DeckKey.Down to Offset(0f, 33f), DeckKey.Left to Offset(-44f, 0f), DeckKey.Right to Offset(44f, 0f))
            for ((k, o) in dots) {
                val on = dir == k
                val pos = e(o.x, o.y)
                drawCircle(if (on) Cd.Amber else Color(0xFF2A2F36), 1.9f * p, pos)
                if (on) drawCircle(Cd.Amber.copy(alpha = 0.55f), 5f * p, pos, blendMode = BlendMode.Plus)
            }
            // resimdeki cam topu kapatan siyah gövde yuvası (kare taban + yuvarlak flanş, fotoğraftaki gibi)
            drawOval(Brush.radialGradient(listOf(Color(0xFF020304), Color(0xFF0B0E12)), c, 34f * p), e(-34f, -23.5f), sz(68f, 47f))
            drawOval(Color.White.copy(alpha = 0.06f), e(-34f, -23.5f), sz(68f, 47f), style = Stroke(1f * p))
            drawOval(Color(0xFF1B1F25), e(-27f, -18.5f), sz(54f, 37f), style = Stroke(2.2f * p))
            drawOval(Color.White.copy(alpha = 0.07f), e(-27f, -19.3f), sz(54f, 37f), style = Stroke(0.7f * p))
            val sink = dn * 3.0f
            val tilt = Offset(d0.x * 20f, d0.y * 22f)
            val baseC = e(0f, 2f)
            // kauçuk körük (koni): tabandan boyuna
            val neck = e(tilt.x * 0.22f, -7f + tilt.y * 0.22f + sink * 0.3f)
            val bl = baseC + Offset(-17f * p, 0f); val br = baseC + Offset(17f * p, 0f)
            val nl = neck + Offset(-6f * p, 0f); val nr = neck + Offset(6f * p, 0f)
            drawOval(Color(0xFF0C0E11), baseC - Offset(19f * p, 6.5f * py), sz(38f, 13f))
            val boot = Path().apply { moveTo(bl.x, bl.y); lineTo(nl.x, nl.y); lineTo(nr.x, nr.y); lineTo(br.x, br.y); close() }
            drawPath(boot, Brush.horizontalGradient(listOf(Color(0xFF16191E), Color(0xFF4A5059), Color(0xFF14171B)), bl.x, br.x))
            drawOval(Color(0xFF2A2E35), neck - Offset(6f * p, 2.2f * py), sz(12f, 4.4f))
            // gövde ekseni: tabandan tutamak ucuna
            val top = e(tilt.x * 1.0f, -60f + tilt.y * 1.0f + sink)
            val gBot = Offset(neck.x + (top.x - neck.x) * 0.46f, neck.y + (top.y - neck.y) * 0.46f)
            // tutamak gölgesi zemine
            drawOval(Color.Black.copy(alpha = 0.40f), e(tilt.x * 0.6f - 12f, 1f + tilt.y * 0.4f), sz(26f, 11f))
            // krom mil
            drawLine(Brush.horizontalGradient(listOf(Color(0xFF6A727C), Color(0xFFF2F5F8), Color(0xFF59616B)), neck.x - 2.6f * p, neck.x + 2.6f * p), neck, gBot, 5.2f * p, StrokeCap.Butt)
            // tutamak: tabanda dar, uçta geniş konik siyah kapak (fotoğraftaki gibi)
            val ax = top - gBot
            val len = hypot(ax.x, ax.y).coerceAtLeast(1f)
            val nx = -ax.y / len; val ny = ax.x / len
            val wB = 7.2f * p; val wT = 10.0f * p
            val q0 = Offset(gBot.x + nx * wB, gBot.y + ny * wB); val q1 = Offset(gBot.x - nx * wB, gBot.y - ny * wB)
            val q2 = Offset(top.x - nx * wT, top.y - ny * wT); val q3 = Offset(top.x + nx * wT, top.y + ny * wT)
            val grip = Path().apply { moveTo(q0.x, q0.y); lineTo(q3.x, q3.y); lineTo(q2.x, q2.y); lineTo(q1.x, q1.y); close() }
            drawPath(grip, Brush.linearGradient(listOf(Color(0xFF2E333A), Color(0xFF0B0D10), Color(0xFF050607)), q3, q2))
            // üst yuvarlak uç
            drawOval(Brush.radialGradient(listOf(Color(0xFF3D434B), Color(0xFF0A0C0F)), top - Offset(2.5f * p, 2.5f * py), 10f * p), top - Offset(wT, 4.3f * py), Size(wT * 2, 8.6f * py))
            // alt bilezik ve ışık vurgusu
            drawLine(Color.White.copy(alpha = 0.22f), Offset(q3.x - nx * 2.2f * p, q3.y - ny * 2.2f * p), Offset(top.x + nx * (wT - 2.4f * p), top.y + ny * (wT - 2.4f * p)), 1.3f * p, StrokeCap.Round, blendMode = BlendMode.Plus)
            val acc = ringColor.takeIf { it.alpha > 0f } ?: Cd.Amber
            drawLine(acc.copy(alpha = 0.8f), q0, q1, 1.4f * p, blendMode = BlendMode.Plus)
            drawOval(Color.White.copy(alpha = 0.18f), top - Offset(wT * 0.55f, 2.6f * py), Size(wT * 1.1f, 3.2f * py), blendMode = BlendMode.Plus)
        }
    }
}
