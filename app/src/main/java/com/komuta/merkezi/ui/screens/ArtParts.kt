package com.komuta.merkezi.ui.screens

import com.komuta.merkezi.ui.components.cyberdeck.motionFloat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.drawText
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.komuta.merkezi.data.settings.LightMode
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.Mono
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.hypot

/** Referans görsellerin koordinat uzayı (1125 x 2000). Bütün etkileşim bölgeleri bu uzayda tanımlıdır. */
const val ART_W = 1125f
const val ART_H = 2000f

class StageGeo(val w: Dp, val h: Dp) {
    fun x(v: Float): Dp = w * (v / ART_W)
    fun y(v: Float): Dp = h * (v / ART_H)
}

fun Modifier.rect(g: StageGeo, l: Float, t: Float, r: Float, b: Float): Modifier =
    this.offset(g.x(l), g.y(t)).size(g.x(r - l), g.y(b - t))

fun Modifier.disc(g: StageGeo, cx: Float, cy: Float, rad: Float): Modifier = rect(g, cx - rad, cy - rad, cx + rad, cy + rad)

/** Referans cihaz görseli (kırpılarak "batan tuş" efektlerinde kullanılır); tek kopya. */
val LocalDeckImage = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.ui.graphics.ImageBitmap> { error("Cihaz görseli sağlanmadı") }

/** Kasa animasyon durumu: kapak açıklığı, mandal, neon titreşim, alarm. */
class CaseAnim(initiallyOpen: Boolean) {
    /** 0 = kapak kapalı, 1 = tamamen kalkmış. */
    val lid = Animatable(if (initiallyOpen) 1f else 0f)
    /** 0 = mandallar kilitli, 1 = açık. */
    val latch = Animatable(if (initiallyOpen) 1f else 0f)
    val pulse = Animatable(0f)
    val alarm = Animatable(0f)
}

/** Klavye arka ışık durumu (ışık motoru girdisi). */
data class KeyboardLight(
    /** Soldan sağa: x < litUpTo olan bölge yanar (açılış dalgası); >1 = hepsi. */
    val litUpTo: Float = 2f,
    /** x < darkFrom olan bölge söner (kapanışta sıralı sönme). */
    val darkFrom: Float = -1f,
    /** 0..1: sıcak kızıl kor rengine geçiş (kapanış). */
    val ember: Float = 0f,
    val mode: LightMode = LightMode.Reactive,
    /** 0..1 kullanıcı parlaklığı. */
    val brightness: Float = 0.8f,
    /** 4. kademe: tuş ışıkları rengarenk karışık akar. */
    val rainbow: Boolean = false,
)

private val WhiteCyan = Color(0xFFD9FDFF)
private val EmberRed = Color(0xFFB3200F)
private val KeyDark = Color(0xFF05070A)

// ---------------------------------------------------------------------------------------------
// Klavye: görsel referanstaki klavyenin üstünde şeffaf, gerçek tuş bölgeleri + reaktif ışık
// ---------------------------------------------------------------------------------------------

private val TR = Locale("tr", "TR")

/** Işık katmanının kapsadığı klavye bölgesi (referans uzayı). */
const val KB_L = 232f
const val KB_R = 890f

// Referans klavyedeki her tuş: (kimlik, merkez-x, satır, genişlik). Piksel değerleri klavye kırpımında ölçüldü (1.728x).
private data class KeyHit(val id: String, val px: Float, val row: Int, val pw: Float = 60f)

private val KB_ROW_Y = floatArrayOf(62f, 118f, 172f, 225f, 276f, 335f)
private val KB_ROW_H = floatArrayOf(52f, 52f, 52f, 52f, 52f, 58f)

private val keyHits: List<KeyHit> = buildList {
    fun row(r: Int, vararg k: Triple<String, Float, Float>) = k.forEach { add(KeyHit(it.first, it.second, r, it.third)) }
    row(0, Triple("ESC", 112f, 70f), Triple("F1", 232f, 60f), Triple("F2", 297f, 60f), Triple("F3", 362f, 60f), Triple("F4", 427f, 60f),
        Triple("F5", 519f, 60f), Triple("F6", 585f, 60f), Triple("F7", 650f, 60f), Triple("F8", 716f, 60f),
        Triple("F9", 820f, 60f), Triple("F10", 887f, 60f), Triple("F11", 952f, 60f), Triple("F12", 1017f, 60f), Triple("DEL", 1085f, 60f))
    row(1, Triple("`", 92f, 60f), Triple("1", 160f, 60f), Triple("2", 225f, 60f), Triple("3", 292f, 60f), Triple("4", 358f, 60f),
        Triple("5", 425f, 60f), Triple("6", 492f, 60f), Triple("7", 560f, 60f), Triple("8", 627f, 60f), Triple("9", 693f, 60f),
        Triple("0", 760f, 60f), Triple("-", 828f, 60f), Triple("=", 893f, 60f), Triple("BKSP", 998f, 120f), Triple("HOME", 1100f, 60f))
    row(2, Triple("TAB", 100f, 90f), Triple("q", 185f, 60f), Triple("w", 253f, 60f), Triple("e", 320f, 60f), Triple("r", 388f, 60f),
        Triple("t", 457f, 60f), Triple("y", 525f, 60f), Triple("u", 593f, 60f), Triple("i", 662f, 60f), Triple("o", 730f, 60f),
        Triple("p", 800f, 60f), Triple("[", 868f, 60f), Triple("]", 937f, 60f), Triple("\\", 1035f, 100f), Triple("PGUP", 1112f, 60f))
    row(3, Triple("CAPS", 98f, 100f), Triple("a", 192f, 60f), Triple("s", 262f, 60f), Triple("d", 332f, 60f), Triple("f", 402f, 60f),
        Triple("g", 472f, 60f), Triple("h", 542f, 60f), Triple("j", 612f, 60f), Triple("k", 682f, 60f), Triple("l", 752f, 60f),
        Triple(";", 822f, 60f), Triple("'", 892f, 60f), Triple("ENTER", 1010f, 140f), Triple("PGDN", 1112f, 60f))
    row(4, Triple("SHIFT", 105f, 140f), Triple("z", 222f, 60f), Triple("x", 293f, 60f), Triple("c", 365f, 60f), Triple("v", 437f, 60f),
        Triple("b", 508f, 60f), Triple("n", 578f, 60f), Triple("m", 648f, 60f), Triple(",", 720f, 60f), Triple(".", 790f, 60f),
        Triple("/", 862f, 60f), Triple("SHIFT", 960f, 110f), Triple("UP", 1057f, 60f), Triple("END", 1130f, 60f))
    row(5, Triple("CTRL", 58f, 70f), Triple("WIN", 152f, 70f), Triple("ALT", 242f, 70f), Triple("SPACE", 515f, 430f), Triple("ALT", 778f, 70f),
        Triple("FN", 850f, 60f), Triple("CTRL", 922f, 66f), Triple("LEFT", 998f, 60f), Triple("DOWN", 1070f, 60f), Triple("RIGHT", 1143f, 60f))
}

/** Türkçe Q yerleşimi: (normal, shift). Tuş kapakları İngilizce basılı olsa da yazılan karakter Türkçe Q'dur. */
private val trMap: Map<String, Pair<String, String>> = mapOf(
    "`" to ("\"" to "é"), "1" to ("1" to "!"), "2" to ("2" to "'"), "3" to ("3" to "^"), "4" to ("4" to "+"), "5" to ("5" to "%"),
    "6" to ("6" to "&"), "7" to ("7" to "/"), "8" to ("8" to "("), "9" to ("9" to ")"), "0" to ("0" to "="),
    "-" to ("*" to "?"), "=" to ("-" to "_"),
    "[" to ("ğ" to "Ğ"), "]" to ("ü" to "Ü"), ";" to ("ş" to "Ş"), "'" to ("i" to "İ"), "," to ("ö" to "Ö"), "." to ("ç" to "Ç"),
    "/" to ("." to ":"), "\\" to ("," to ";"), "i" to ("ı" to "I"),
)

/** Klavye yerleşiminin ekran koordinatı (referans uzayı). */
private fun kbX(px: Float) = 200f + px / 1.728f
private fun kbY(py: Float) = 790f + py / 1.728f

/**
 * Referans klavyenin her tuşunun üzerinde gerçek tuş bölgesi. Basılan tuş neyse o çalışır:
 * harfler/rakamlar (Türkçe Q), Shift/Caps/Ctrl/Alt değiştiriciler, F1-F12, ok tuşları, Enter, Backspace,
 * Del, Tab, Home/End/PgUp/PgDn, Win (ana menü), Esc.
 */
@Composable
fun ArtKeyboard(g: StageGeo, light: KeyboardLight, onKey: (DeckKey) -> Unit) {
    val feedback = LocalFeedback.current
    var shift by remember { mutableStateOf(false) }
    var caps by remember { mutableStateOf(false) }
    var ctrl by remember { mutableStateOf(false) }
    var alt by remember { mutableStateOf(false) }

    fun clearMods() { shift = false; ctrl = false; alt = false }

    fun emitChar(id: String) {
        val isLetter = id.length == 1 && id[0].isLetter()
        val tr = trMap[id]
        if (ctrl && id.length == 1 && id[0].isLetter()) { onKey(DeckKey.Chord(id)); clearMods(); return }
        val text = when {
            tr != null -> {
                val upper = if (id == "i") (shift xor caps) else shift
                if (upper) tr.second else tr.first
            }
            isLetter -> if (shift xor caps) id.uppercase(TR) else id
            else -> id
        }
        onKey(DeckKey.Text(text)); clearMods()
    }

    fun press(id: String) {
        when {
            id == "SPACE" -> feedback.spaceTap()
            id in setOf("SHIFT", "CAPS", "CTRL", "ALT", "FN") -> feedback.button()
            else -> feedback.keyTap()
        }
        when (id) {
            "SHIFT" -> shift = !shift
            "CAPS" -> caps = !caps
            "CTRL" -> ctrl = !ctrl
            "ALT" -> alt = !alt
            "FN" -> {}
            "ESC" -> { onKey(DeckKey.Esc); clearMods() }
            "ENTER" -> { onKey(DeckKey.Enter); clearMods() }
            "BKSP" -> { onKey(DeckKey.Backspace); clearMods() }
            "SPACE" -> { onKey(DeckKey.Text(" ")); clearMods() }
            "UP" -> { onKey(DeckKey.Up); clearMods() }
            "DOWN" -> { onKey(DeckKey.Down); clearMods() }
            "LEFT" -> { onKey(DeckKey.Left); clearMods() }
            "RIGHT" -> { onKey(DeckKey.Right); clearMods() }
            "WIN" -> { onKey(DeckKey.Home); clearMods() }
            "TAB" -> { onKey(if (alt) DeckKey.Special("ALTTAB") else DeckKey.Special("TAB")); clearMods() }
            "DEL", "HOME", "END", "PGUP", "PGDN" -> { onKey(DeckKey.Special(id)); clearMods() }
            else -> if (id.length >= 2 && id[0] == 'F' && id.drop(1).all { it.isDigit() }) {
                onKey(if (alt && id == "F4") DeckKey.Special("ALTF4") else DeckKey.Fn(id.drop(1).toInt())); clearMods()
            } else emitChar(id)
        }
    }

    for (k in keyHits) {
        val cy = KB_ROW_Y[k.row]
        val hh = KB_ROW_H[k.row]
        val l = kbX(k.px - k.pw / 2f + 2f); val r = kbX(k.px + k.pw / 2f - 2f)
        val t = kbY(cy - hh / 2f + 2f); val b = kbY(cy + hh / 2f - 2f)
        val held = when (k.id) {
            "SHIFT" -> shift
            "CAPS" -> caps
            "CTRL" -> ctrl
            "ALT" -> alt
            else -> false
        }
        GlassKey(held, light, Modifier.rect(g, l, t, r, b), k.id, l, t, r, b) { press(k.id) }
    }
}

@Composable
private fun GlassKey(
    held: Boolean, light: KeyboardLight, modifier: Modifier,
    id: String, l: Float, t: Float, r: Float, b: Float, onPress: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val flash = remember { Animatable(0f) }
    var pressed by remember { mutableStateOf(false) }
    val down by animateFloatAsState(if (pressed) 1f else 0f, tween(if (pressed) 35 else 150), label = "keyDown")
    val sc by animateFloatAsState(
        if (pressed) 0.90f else 1f,
        if (pressed) tween(40) else androidx.compose.animation.core.spring(dampingRatio = 0.42f, stiffness = 900f), label = "keyScale",
    )
    val scale = when (light.mode) { LightMode.Reactive -> 1f; LightMode.Stealth -> 0f; else -> 0.7f }
    val f = flash.value * scale
    val tm = androidx.compose.ui.text.rememberTextMeasurer()
    Box(
        modifier
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressed = true
                    scope.launch { flash.snapTo(1f); flash.animateTo(0f, tween(650)) }
                    onPress()
                    try { tryAwaitRelease() } finally { pressed = false }
                })
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val kx = size.width / (r - l); val ky = size.height / (b - t)
            // yuva gölgesi (tuş indikçe belirir)
            val pad = 1.5f * kx
            val cr = CornerRadius(3.4f * kx)
            if (down > 0.01f) drawRoundRect(Color(0xFF020305).copy(alpha = 0.9f * down), Offset(-pad, -pad), Size(size.width + 2 * pad, size.height + 2 * pad), cr)
            val w = (size.width + 2 * pad) * sc; val h = (size.height + 2 * pad) * sc
            val x0 = (size.width - w) / 2f; val y0 = (size.height - h) / 2f + size.height * 0.04f * down
            val o = Offset(x0, y0); val sz = Size(w, h)
            val isEsc = id == "ESC"
            val special = id in setOf("TAB", "CAPS", "ENTER", "SHIFT", "CTRL", "ALT", "DEL", "BKSP", "WIN", "FN", "HOME", "END", "PGUP", "PGDN")
            val top = when {
                held -> Color(0xFFD9962F); isEsc -> Color(0xFFE8672A); special -> Color(0xFF5C4733); else -> Color(0xFF30343B)
            }
            val bot = when {
                held -> Color(0xFF8A530F); isEsc -> Color(0xFFB8400F); special -> Color(0xFF2B2016); else -> Color(0xFF101216)
            }
            drawRoundRect(Brush.verticalGradient(listOf(top, bot), o.y, o.y + h), o, sz, cr)
            // üst kenar ışığı + alt kenar çizgisi
            drawRoundRect(Color.White.copy(alpha = if (held) 0.30f else 0.13f), o + Offset(1.2f * kx, 0.6f * kx), Size(w - 2.4f * kx, h * 0.5f), CornerRadius(3f * kx), style = Stroke(0.9f * kx))
            drawRoundRect(Color.Black.copy(alpha = 0.55f), o, sz, cr, style = Stroke(1.1f * kx))
            if (held) drawRoundRect(Cd.Amber.copy(alpha = 0.7f), o, sz, cr, style = Stroke(1.5f * kx), blendMode = BlendMode.Plus)
            // etiket
            val ink = if (held) Color.White else if (isEsc) Color(0xFFFFE9D0) else if (special) Color(0xFFFFD99B) else Color(0xFFE6B15C)
            val lab = keyLabel(id)
            val cx = o.x + w / 2f
            when (lab.glyph) {
                Glyph.UP, Glyph.DOWN, Glyph.LEFT, Glyph.RIGHT -> {
                    val s2 = h * 0.17f
                    val c = Offset(cx, o.y + h / 2f)
                    val pa = Path().apply {
                        when (lab.glyph) {
                            Glyph.UP -> { moveTo(c.x, c.y - s2); lineTo(c.x + s2 * 1.15f, c.y + s2 * 0.8f); lineTo(c.x - s2 * 1.15f, c.y + s2 * 0.8f) }
                            Glyph.DOWN -> { moveTo(c.x, c.y + s2); lineTo(c.x + s2 * 1.15f, c.y - s2 * 0.8f); lineTo(c.x - s2 * 1.15f, c.y - s2 * 0.8f) }
                            Glyph.LEFT -> { moveTo(c.x - s2, c.y); lineTo(c.x + s2 * 0.8f, c.y - s2 * 1.15f); lineTo(c.x + s2 * 0.8f, c.y + s2 * 1.15f) }
                            else -> { moveTo(c.x + s2, c.y); lineTo(c.x - s2 * 0.8f, c.y - s2 * 1.15f); lineTo(c.x - s2 * 0.8f, c.y + s2 * 1.15f) }
                        }
                        close()
                    }
                    drawPath(pa, ink)
                }
                Glyph.WIN -> {
                    val q = h * 0.11f; val gp = h * 0.03f
                    val c = Offset(cx, o.y + h / 2f)
                    for (ix in 0..1) for (iy in 0..1) drawRect(ink, Offset(c.x + (if (ix == 0) -q - gp / 2f else gp / 2f), c.y + (if (iy == 0) -q - gp / 2f else gp / 2f)), Size(q, q))
                }
                Glyph.NONE -> if (lab.main.isNotEmpty()) {
                    val big = lab.main.length > 1
                    val fs = (if (lab.top != null) h * 0.40f else if (big) h * 0.30f else h * 0.42f)
                    val tl = tm.measure(lab.main, androidx.compose.ui.text.TextStyle(color = ink, fontSize = fs.toSp(), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
                    val my = if (lab.top != null) o.y + h * 0.40f else o.y + (h - tl.size.height) / 2f
                    drawText(tl, topLeft = Offset(cx - tl.size.width / 2f, my))
                    if (lab.top != null) {
                        val t2 = tm.measure(lab.top, androidx.compose.ui.text.TextStyle(color = ink.copy(alpha = 0.7f), fontSize = (h * 0.27f).toSp(), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
                        drawText(t2, topLeft = Offset(cx - t2.size.width / 2f, o.y + h * 0.07f))
                    }
                }
            }
            // basış parlaması (kapak şekliyle sınırlı)
            if (f > 0.01f) drawRoundRect(lerp(Cd.Amber, WhiteCyan, f.coerceIn(0f, 1f)).copy(alpha = (0.5f * f).coerceIn(0f, 0.5f)), o, sz, cr, blendMode = BlendMode.Plus)
        }
    }
}

private enum class Glyph { NONE, UP, DOWN, LEFT, RIGHT, WIN }
private data class KeyLabel(val main: String, val top: String? = null, val glyph: Glyph = Glyph.NONE)

/** Tuş kapağındaki basılı yazı: gerçek klavye gibi (Türkçe Q yerleşimi). */
private fun keyLabel(id: String): KeyLabel = when (id) {
    "ESC" -> KeyLabel("Esc"); "DEL" -> KeyLabel("Del"); "BKSP" -> KeyLabel("Backspace"); "HOME" -> KeyLabel("Home")
    "PGUP" -> KeyLabel("PgUp"); "PGDN" -> KeyLabel("PgDn"); "END" -> KeyLabel("End"); "TAB" -> KeyLabel("Tab")
    "CAPS" -> KeyLabel("Caps Lock"); "ENTER" -> KeyLabel("Enter"); "SHIFT" -> KeyLabel("Shift"); "CTRL" -> KeyLabel("Ctrl")
    "ALT" -> KeyLabel("Alt"); "FN" -> KeyLabel("Fn"); "SPACE" -> KeyLabel("")
    "WIN" -> KeyLabel("", glyph = Glyph.WIN)
    "UP" -> KeyLabel("", glyph = Glyph.UP); "DOWN" -> KeyLabel("", glyph = Glyph.DOWN)
    "LEFT" -> KeyLabel("", glyph = Glyph.LEFT); "RIGHT" -> KeyLabel("", glyph = Glyph.RIGHT)
    else -> {
        val tr = trMap[id]
        when {
            id.length >= 2 && id[0] == 'F' -> KeyLabel(id)
            tr != null && tr.first[0].isLetter() -> KeyLabel(tr.second)
            tr != null -> KeyLabel(tr.first, tr.second)
            else -> KeyLabel(id.uppercase(TR))
        }
    }
}

/** Klavye üzerine biner: açılış dalgası, mod/parlaklık karartması, kapanış kor rengi. */
@Composable
fun KeyboardLightOverlay(modifier: Modifier, light: KeyboardLight) {
    val t = rememberInfiniteTransition(label = "kbBreath")
    val breath by t.motionFloat(0f, 1f, infiniteRepeatable(tween(2300), RepeatMode.Reverse), label = "b", still = 0.7f)
    val hue by t.motionFloat(0f, 360f, infiniteRepeatable(tween(3600, easing = LinearEasing)), label = "hue", still = 200f)
    val b = light.brightness.coerceIn(0f, 1f)
    val base = (1f - b) * 0.42f
    val darkness = when (light.mode) {
        LightMode.Constant -> base
        LightMode.Breathing -> (base + (1f - breath) * 0.28f).coerceAtMost(0.62f)
        LightMode.Reactive -> (0.26f + base * 0.5f).coerceAtMost(0.62f)
        LightMode.Stealth -> 0.62f
    }
    Canvas(modifier) {
        // Işık yalnızca tuş sıralarının (ve alt ışık şeridinin) gerçek şekline uygulanır: çerçeveye taşma yok.
        val sc0 = size.width / (887f - 207f)
        val keyPath = androidx.compose.ui.graphics.Path().apply {
            for (r in 0..5) {
                val ks = keyHits.filter { it.row == r }
                val l = kbX(ks.minOf { it.px - it.pw / 2f } + 2f) - 1.4f
                val rt = kbX(ks.maxOf { it.px + it.pw / 2f } - 2f) + 1.4f
                val t = kbY(KB_ROW_Y[r] - KB_ROW_H[r] / 2f + 2f) - 1.3f
                var bt = kbY(KB_ROW_Y[r] + KB_ROW_H[r] / 2f - 2f) + 1.3f
                if (r == 5) bt = (1014f)
                addRoundRect(androidx.compose.ui.geometry.RoundRect(
                    (l - 207f) * sc0, (t - 811f) * sc0, (rt - 207f) * sc0, (bt - 811f) * sc0,
                    androidx.compose.ui.geometry.CornerRadius(2.6f * sc0),
                ))
            }
        }
        clipPath(keyPath) {
        fun gray(d: Float): Color { val g = (1f - d).coerceIn(0.06f, 1f); return Color(g, g, g, 1f) }
        val out = gray(0.72f)
        val lit = gray(darkness)
        if (light.darkFrom >= light.litUpTo || light.litUpTo <= 0f) {
            drawRect(out, blendMode = BlendMode.Multiply)
            return@Canvas
        }
        val p1 = light.darkFrom.coerceIn(0f, 1f)
        val p2 = light.litUpTo.coerceIn(0f, 1f)
        val p0 = (p1 - 0.05f).coerceIn(0f, p1)
        val p3 = (p2 + 0.06f).coerceIn(p2, 1f)
        drawRect(
            Brush.horizontalGradient(
                colorStops = arrayOf(0f to out, p0 to out, p1 to lit, p2 to lit, p3 to out, 1f to out),
            ),
            blendMode = BlendMode.Multiply,
        )
        if (light.ember > 0f) {
            val e = light.ember.coerceIn(0f, 1f)
            drawRect(Color(1f, 1f - 0.65f * e, 1f - 0.7f * e, 1f), blendMode = BlendMode.Multiply)
        }
        // 3. kademe: tam parlaklıkta sıcak ışık taşması
        if (b >= 0.95f && !light.rainbow && light.ember <= 0f) {
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Cd.Amber.copy(alpha = 0.10f))), blendMode = BlendMode.Plus)
        }
        // 4. kademe: her tuşun kendi rengi (tuş + altındaki ışık payı), renkler akarak karışır
        if (light.rainbow && light.ember <= 0f && lit.red > 0.2f) {
            val sc = size.width / (887f - 207f)
            val ox = 207f; val oy = 811f
            val pad = 1.6f
            val cr = androidx.compose.ui.geometry.CornerRadius(3.2f * sc)
            for (k in keyHits) {
                val l = kbX(k.px - k.pw / 2f + 2f) - pad; val r = kbX(k.px + k.pw / 2f - 2f) + pad
                val t = kbY(KB_ROW_Y[k.row] - KB_ROW_H[k.row] / 2f + 2f) - pad; val bt = kbY(KB_ROW_Y[k.row] + KB_ROW_H[k.row] / 2f - 2f) + pad
                val h = (hue + k.px / 1150f * 300f + k.row * 31f) % 360f
                val c = Color.hsv(h, 1f, 1f)
                drawRoundRect(c, Offset((l - ox) * sc, (t - oy) * sc), Size((r - l) * sc, (bt - t) * sc), cr, alpha = 0.95f, blendMode = BlendMode.Color)
                drawRoundRect(c, Offset((l - ox) * sc, (t - oy) * sc), Size((r - l) * sc, (bt - t) * sc), cr, alpha = 0.07f, blendMode = BlendMode.Plus)
            }
            // alt kenardaki ışık şeridi de aynı spektrumu taşır
            val by = (kbY(KB_ROW_Y[5] + KB_ROW_H[5] / 2f + 2f) - oy) * sc
            val cols = List(13) { Color.hsv((hue + it * 25f) % 360f, 1f, 1f) }
            drawRect(Brush.horizontalGradient(cols), Offset(0f, by), Size(size.width, size.height - by), alpha = 0.95f, blendMode = BlendMode.Color)
        }
        // dalga yüzü: cyan çizgi
        if (light.litUpTo in 0.02f..1.15f) {
            val cx = light.litUpTo * size.width
            drawRect(
                Brush.horizontalGradient(
                    listOf(Color.Transparent, Cd.Cyan.copy(alpha = 0.55f), Cd.Amber.copy(alpha = 0.25f), Color.Transparent),
                    cx - size.width * 0.12f, cx + size.width * 0.03f,
                ),
                blendMode = BlendMode.Plus,
            )
        }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Fiziksel kontrol paneli: referanstaki D-Pad / HOME / KİLİTLE / CİHAZI İNCELE üzerinde gerçek dokunuş bölgeleri
// ---------------------------------------------------------------------------------------------

private enum class Zone { Up, Down, Left, Right, Ok }

/** Ortası (340,1452), dış yarıçapı ~205 olan referans D-Pad'in üstünde 4 yön + OK. */
@Composable
fun ArtDPad(g: StageGeo, onKey: (DeckKey) -> Unit) {
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    var pressed by remember { mutableStateOf<Zone?>(null) }
    val rad = 205f
    Box(
        Modifier
            .disc(g, 340f, 1452f, rad)
            .pointerInput(Unit) {
                detectTapGestures(onPress = { pos ->
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val dx = pos.x - c.x
                    val dy = pos.y - c.y
                    val r = hypot(dx, dy) / (size.width / 2f)
                    val zone = when {
                        r < 0.36f -> Zone.Ok
                        else -> {
                            val a = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                            when {
                                a >= -135f && a < -45f -> Zone.Up
                                a >= -45f && a < 45f -> Zone.Right
                                a >= 45f && a < 135f -> Zone.Down
                                else -> Zone.Left
                            }
                        }
                    }
                    fun fire() = onKey(
                        when (zone) {
                            Zone.Up -> DeckKey.Up
                            Zone.Down -> DeckKey.Down
                            Zone.Left -> DeckKey.Left
                            Zone.Right -> DeckKey.Right
                            Zone.Ok -> DeckKey.Ok
                        },
                    )
                    pressed = zone
                    feedback.button()
                    fire()
                    val repeat = if (zone == Zone.Up || zone == Zone.Down) scope.launch {
                        delay(380)
                        while (true) { fire(); delay(110) }
                    } else null
                    try { tryAwaitRelease() } finally { repeat?.cancel(); pressed = null }
                })
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val z = pressed ?: return@Canvas
            val r = size.width / 2f
            val hot = Cd.Amber
            // basılan bölge belirgin olsun: diğer bölgeler kararır, basılan parlar
            drawCircle(Color.Black.copy(alpha = 0.42f), r * 0.98f, center)
            if (z == Zone.Ok) {
                drawCircle(hot.copy(alpha = 0.75f), r * 0.34f, center, blendMode = BlendMode.Plus)
                drawCircle(Color.White.copy(alpha = 0.55f), r * 0.34f, center, style = Stroke(r * 0.05f))
                drawCircle(Cd.Cyan.copy(alpha = 0.95f), r * 0.36f, center, style = Stroke(r * 0.045f))
            } else {
                val start = when (z) { Zone.Right -> -45f; Zone.Down -> 45f; Zone.Left -> 135f; else -> -135f }
                val mid = r * 0.70f
                drawArc(
                    hot.copy(alpha = 0.80f), start + 3f, 84f, false,
                    Offset(center.x - mid, center.y - mid), Size(mid * 2, mid * 2), style = Stroke(r * 0.56f), blendMode = BlendMode.Plus,
                )
                drawArc(
                    Cd.Cyan.copy(alpha = 1f), start + 4f, 82f, false,
                    Offset(center.x - r * 0.95f, center.y - r * 0.95f), Size(r * 1.90f, r * 1.90f), style = Stroke(r * 0.07f),
                )
            }
        }
    }
}

/** Yuvarlak/dikdörtgen referans düğmenin üstünde dokunma bölgesi + basılınca kenar ışığı. */
@Composable
fun ArtHit(modifier: Modifier, round: Boolean, glowOn: Boolean = true, onPress: () -> Unit) {
    val feedback = LocalFeedback.current
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier.pointerInput(Unit) {
            detectTapGestures(onPress = {
                pressed = true
                feedback.button()
                onPress()
                try { tryAwaitRelease() } finally { pressed = false }
            })
        },
    ) {
        if (pressed && glowOn) {
            Canvas(Modifier.fillMaxSize()) {
                if (round) {
                    val r = size.minDimension / 2f
                    drawCircle(Cd.Amber.copy(alpha = 0.30f), r * 1.12f, center)
                    drawCircle(Cd.Cyan.copy(alpha = 0.9f), r * 0.98f, center, style = Stroke(r * 0.06f))
                } else {
                    drawRoundRect(Cd.Amber.copy(alpha = 0.30f), Offset.Zero, size, CornerRadius(14f))
                    drawRoundRect(Cd.Cyan.copy(alpha = 0.9f), Offset.Zero, size, CornerRadius(14f), style = Stroke(4f))
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Kilitli kasa: referans görselin üstüne canlı ışıklar, OLED şerit, parmak izi ve PIN tuş takımı
// ---------------------------------------------------------------------------------------------

@Composable
fun LockedOverlay(
    g: StageGeo,
    state: CaseState,
    anim: CaseAnim,
    zoomed: Boolean,
    onZoom: (Boolean) -> Unit,
    onFingerprint: () -> Unit,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onEnter: () -> Unit,
) {
    val feedback = LocalFeedback.current
    val t = rememberInfiniteTransition(label = "locked")
    val breath by t.motionFloat(0.3f, 1f, infiniteRepeatable(tween(1900), RepeatMode.Reverse), label = "breath")
    val mix by t.motionFloat(0f, 1f, infiniteRepeatable(tween(4200), RepeatMode.Reverse), label = "mix", still = 0.5f)
    val scan by t.motionFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart), label = "scan", still = 0.5f)
    val pulse = anim.pulse.value
    val alarm = anim.alarm.value
    val latch = anim.latch.value
    val err = state.error || alarm > 0.2f

    Box(Modifier.fillMaxSize()) {
        // yakınlaştırılmışken boş bir yere dokunmak uzaklaştırır
        if (zoomed) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onZoom(false) } })

        Canvas(Modifier.fillMaxSize()) {
            val k = size.width / ART_W
            val ky = size.height / ART_H
            fun p(x: Float, y: Float) = Offset(x * k, y * ky)
            // Ay-Yıldız nefes alan kırmızı/amber parıltı; açılışta cyan
            val neon = lerp(lerp(Cd.Red, Cd.Amber, mix), Cd.Cyan, pulse)
            // kapak kalkmaya başlayınca amblem ışıması hemen söner (3B kapak yükselirken havada asılı kalmasın)
            val lidFade = (1f - anim.lid.value * 7f).coerceIn(0f, 1f)
            val ec = p(560f, 565f)
            drawCircle(
                Brush.radialGradient(listOf(neon.copy(alpha = (0.20f * breath + 0.45f * pulse).coerceAtMost(0.7f) * lidFade), Color.Transparent), ec, 380f * k),
                380f * k, ec, blendMode = BlendMode.Plus,
            )
            // mandal LED'leri: kilitliyken kırmızı, açılırken cyan
            val led = lerp(Cd.Red, Cd.Cyan, (latch * 3f).coerceIn(0f, 1f))
            for (lx in listOf(248f, 878f)) {
                drawCircle(led.copy(alpha = 0.45f), 26f * k, p(lx, 1006f))
                drawCircle(led, 11f * k, p(lx, 1006f))
                drawCircle(Color.White.copy(alpha = 0.6f), 3.5f * k, p(lx - 3f, 1003f))
            }
            // parmak izi halkası
            val ring = when {
                err -> Cd.Red
                pulse > 0.1f || state.scanning -> Cd.Cyan
                else -> Cd.Amber
            }
            val a = if (state.scanning || pulse > 0f) 1f else (0.45f + 0.55f * breath)
            val tl = p(432f, 1007f)
            val sz = Size(112f * k, 151f * ky)
            drawRoundRect(ring.copy(alpha = 0.18f * a), tl, sz, CornerRadius(56f * k))
            drawRoundRect(ring.copy(alpha = a), tl, sz, CornerRadius(56f * k), style = Stroke(5f * k))
            val sy = 1022f + scan * 120f
            drawLine(
                Brush.horizontalGradient(listOf(Color.Transparent, ring, Color.Transparent), 440f * k, 536f * k),
                p(440f, sy), p(536f, sy), (if (state.scanning) 4f else 2f) * k,
            )
            if (alarm > 0f) drawRect(Cd.Red.copy(alpha = 0.34f * alarm))
        }

        // OLED durum şeridi
        val stripColor = when {
            err -> Cd.Red
            pulse > 0.2f -> Cd.Cyan
            else -> Cd.Amber
        }
        Box(
            Modifier
                .rect(g, 352f, 884f, 772f, 926f)
                .background(Color(0xFF130B05), RoundedCornerShape(3.dp)),
            contentAlignment = Alignment.Center,
        ) {
            val text = if (state.entry.isNotEmpty()) {
                (0 until 8).joinToString(" ") { if (it < state.entry.length) "●" else "○" }
            } else state.message
            Text(
                text, color = stripColor, fontFamily = Mono, fontWeight = FontWeight.Bold,
                fontSize = 7.sp, maxLines = 1, softWrap = false, textAlign = TextAlign.Center,
                onTextLayout = {
                    if (it.hasVisualOverflow) com.komuta.merkezi.data.log.ErrorReporter.design(
                        "oled:$text", "KİLİT EKRANI", "OLED şeridinde metin taşıyor",
                        "Metin: \"$text\" — şerit genişliğine sığmıyor (7sp, tek satır). Mesajı kısaltın.",
                    )
                },
                style = androidx.compose.ui.text.TextStyle(
                    platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
                ),
            )
        }

        // parmak izi okuyucu: gerçek BiometricPrompt
        ArtHit(Modifier.rect(g, 430f, 1003f, 548f, 1162f), round = false, glowOn = false) {
            onZoom(false)
            onFingerprint()
        }

        // PIN tuş takımı (referanstaki tuşların üzerinde); yakınlaştırılmamışken dokunuş önce yakınlaştırır
        Box(Modifier.rect(g, 565f, 1001f, 698f, 1164f)) {
            Keypad(Modifier.fillMaxSize(), pulse > 0.2f, onDigit, onBackspace, onEnter)
            if (!zoomed) {
                Box(
                    Modifier.fillMaxSize().pointerInput(Unit) {
                        detectTapGestures(onTap = { feedback.button(); onZoom(true) })
                    },
                )
            }
        }
    }
}

private val padKeys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "↵")

@Composable
private fun Keypad(modifier: Modifier, cyan: Boolean, onDigit: (Char) -> Unit, onBackspace: () -> Unit, onEnter: () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(1.5.dp)) {
        for (row in 0 until 4) {
            Row(Modifier.weight(1f).fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(1.5.dp)) {
                for (col in 0 until 3) {
                    val label = padKeys[row * 3 + col]
                    PadKey(label, cyan, Modifier.weight(1f).fillMaxHeight()) {
                        when (label) {
                            "⌫" -> onBackspace()
                            "↵" -> onEnter()
                            else -> onDigit(label[0])
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PadKey(label: String, cyan: Boolean, modifier: Modifier, onPress: () -> Unit) {
    val feedback = LocalFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(2.dp)
    val isEnter = label == "↵"
    val isBack = label == "⌫"
    val lit = when {
        isEnter -> Cd.Green
        isBack -> Cd.Red
        cyan -> Cd.Cyan
        else -> Cd.Amber
    }
    Box(
        modifier
            .background(
                when {
                    pressed -> Color(0xFF3A2600)
                    isEnter -> Cd.Green.copy(alpha = 0.30f).compositeOver(Color(0xFF0A140E))
                    isBack -> Cd.Red.copy(alpha = 0.16f).compositeOver(Color(0xFF14090B))
                    else -> Color(0xFF0E1013)
                },
                shape,
            )
            .border(if (isEnter) 1.dp else 0.5.dp, if (pressed) Cd.Cyan else lit.copy(alpha = if (isEnter) 0.95f else 0.35f), shape)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressed = true
                    feedback.pinKey()
                    onPress()
                    try { tryAwaitRelease() } finally { pressed = false }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (pressed) Cd.Cyan else lit, fontSize = if (isEnter) 9.sp else 7.sp, fontWeight = FontWeight.Bold, fontFamily = Mono,
            style = androidx.compose.ui.text.TextStyle(
                platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
                    alignment = androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
                    trim = androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
                ),
            ),
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Gövdeye gömülü beyaz LED lamba (fener): kapak üst çerçevesinde, gerçek flaşla birlikte yanar
// ---------------------------------------------------------------------------------------------

/** [glow] 0..1: lambanın anlık parlaklığı (gerçek flaş durumundan, hızlı yükselen yavaş sönen). */
@Composable
fun TorchLamp(g: StageGeo, glow: Float) {
    val l = 528f; val t = 181f; val r = 596f; val b = 205f
    Box(Modifier.rect(g, l, t, r, b)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            // gövdeye gömülü metal yuva
            drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF6C737C), Color(0xFF1B2027), Color(0xFF3A414A))), Offset.Zero, size, CornerRadius(h * 0.28f))
            drawRoundRect(Color(0xFF05070A), Offset(w * 0.04f, h * 0.10f), Size(w * 0.92f, h * 0.80f), CornerRadius(h * 0.22f))
            // perçinler
            for (x in listOf(0.065f, 0.935f)) drawCircle(Color(0xFF8A8F96), h * 0.07f, Offset(w * x, h * 0.5f))
            // mercek (cam) — kapalıyken koyu, dumanlı
            val lensTL = Offset(w * 0.11f, h * 0.20f)
            val lensSize = Size(w * 0.78f, h * 0.60f)
            val off = Brush.verticalGradient(listOf(Color(0xFF39414B), Color(0xFF12171D), Color(0xFF222A33)))
            drawRoundRect(off, lensTL, lensSize, CornerRadius(h * 0.14f))
            if (glow > 0.01f) {
                val a = glow.coerceIn(0f, 1f)
                drawRoundRect(Color(0xFFF2F8FF).copy(alpha = a), lensTL, lensSize, CornerRadius(h * 0.14f))
                drawRoundRect(Color.White.copy(alpha = a), Offset(w * 0.20f, h * 0.30f), Size(w * 0.60f, h * 0.40f), CornerRadius(h * 0.1f))
            }
            // cam yansıması
            drawRoundRect(Color.White.copy(alpha = 0.16f * (1f - glow)), Offset(w * 0.14f, h * 0.24f), Size(w * 0.36f, h * 0.14f), CornerRadius(h * 0.07f))
        }
    }
    if (glow > 0.01f) {
        Canvas(Modifier.fillMaxSize()) {
            val k = size.width / ART_W
            val c = Offset(562f * k, 193f * (size.height / ART_H))
            val a = glow.coerceIn(0f, 1f)
            // yakın hale
            drawCircle(
                Brush.radialGradient(listOf(Color.White.copy(alpha = 0.9f * a), Color(0xFFCFE8FF).copy(alpha = 0.40f * a), Color.Transparent), c, 190f * k),
                190f * k, c, blendMode = BlendMode.Plus,
            )
            // geniş yumuşak ışıma
            drawCircle(
                Brush.radialGradient(listOf(Color(0xFFBFDFFF).copy(alpha = 0.30f * a), Color.Transparent), c, 520f * k),
                520f * k, c, blendMode = BlendMode.Plus,
            )
            // yatay mercek ışıması
            drawRect(
                Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.55f * a), Color.Transparent), c.x - 330f * k, c.x + 330f * k),
                Offset(c.x - 330f * k, c.y - 3f * k), Size(660f * k, 6f * k), blendMode = BlendMode.Plus,
            )
            // yukarı doğru ışık huzmesi
            val beam = androidx.compose.ui.graphics.Path().apply {
                moveTo(c.x - 22f * k, c.y); lineTo(c.x - 210f * k, 0f); lineTo(c.x + 210f * k, 0f); lineTo(c.x + 22f * k, c.y); close()
            }
            drawPath(beam, Brush.verticalGradient(listOf(Color.Transparent, Color(0xFFDDEEFF).copy(alpha = 0.35f * a)), 0f, c.y), blendMode = BlendMode.Plus)
        }
    }
}


/** GERİ tuşu: HOME ve KİLİTLE'nin üstünde, aynı hizada; diğer tuşlar gibi altında etiketi var. */
@Composable
fun ArtBackButton(g: StageGeo, onClick: () -> Unit) {
    Text(
        "GERİ", color = Color(0xFFE8ECEF), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, fontSize = g.x(24f).value.sp,
        modifier = Modifier.rect(g, 722f, 1305f, 882f, 1350f),
    )
    val feedback = LocalFeedback.current
    var down by remember { mutableStateOf(false) }
    val press by animateFloatAsState(if (down) 1f else 0f, tween(if (down) 40 else 140), label = "backPress")
    Box(
        Modifier
            .disc(g, 802f, 1255f, 44f)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    down = true
                    feedback.button()
                    onClick()
                    tryAwaitRelease()
                    down = false
                })
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            val c = center
            drawCircle(Color(0xFF0A0C10), r, c)
            drawCircle(Brush.linearGradient(listOf(Color(0xFFE8C77A), Color(0xFF8A6A2C), Color(0xFFD9B565)), Offset(0f, 0f), Offset(size.width, size.height)), r * 0.96f, c, style = Stroke(r * 0.16f))
            val inner = r * (0.74f - 0.03f * press)
            drawCircle(Brush.radialGradient(listOf(Color(0xFF2A2F37), Color(0xFF0E1116)), c - Offset(0f, r * 0.2f), inner * 1.2f), inner, c)
            drawCircle(Cd.Amber.copy(alpha = 0.25f + 0.45f * press), inner, c, style = Stroke(1.5f), blendMode = BlendMode.Plus)
            // geri oku
            val a = Cd.Amber.copy(alpha = 0.95f)
            val sw = r * 0.14f
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(c.x - r * 0.28f, c.y - r * 0.22f)
                lineTo(c.x + r * 0.16f, c.y - r * 0.22f)
                cubicTo(c.x + r * 0.42f, c.y - r * 0.22f, c.x + r * 0.42f, c.y + r * 0.26f, c.x + r * 0.16f, c.y + r * 0.26f)
                lineTo(c.x - r * 0.12f, c.y + r * 0.26f)
            }
            drawPath(path, a, style = Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            val head = androidx.compose.ui.graphics.Path().apply {
                moveTo(c.x - r * 0.40f, c.y - r * 0.22f)
                lineTo(c.x - r * 0.14f, c.y - r * 0.44f)
                lineTo(c.x - r * 0.14f, c.y)
                close()
            }
            drawPath(head, a)
        }
    }
}
