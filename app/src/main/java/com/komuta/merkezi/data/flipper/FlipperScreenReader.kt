package com.komuta.merkezi.data.flipper

import com.komuta.merkezi.flipper.FlipperRpc

/**
 * Ekranda bulunan bir yazı. [x], [y], [width], [height] 128x64 LCD pikselidir (mürekkep kutusu),
 * [baseline] yazının taban çizgisi satırıdır.
 */
data class ScreenText(
    val source: String,
    val turkish: String,
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val baseline: Int,
    /** Koyu zemin üstünde açık yazı: seçili satır ya da alt düğme. */
    val inverted: Boolean,
    val primary: Boolean,
    /** Alttaki yazılım düğmesiyse ona karşılık gelen Flipper tuşu. */
    val buttonKey: Int? = null,
)

/** Dokunulan yazıya gitmek için sıradaki adım. */
sealed interface NavStep {
    data class Press(val key: Int) : NavStep
    data object Confirm : NavStep
    data object Lost : NavStep
}

/**
 * Flipper ekran karesindeki bilinen yazıları, cihazın kendi yazı tipleriyle piksel piksel eşleştirerek
 * bulur. Tahmin yürütmez: yalnız birebir uyan satır çevrilir.
 */
object FlipperScreenReader {
    const val W = 128
    const val H = 64

    private class Template(val source: String, val turkish: String, val primary: Boolean, val columns: LongArray, val height: Int, val ascent: Int)

    private val templates: List<Template> by lazy {
        buildList {
            for ((en, tr) in FlipperSozluk.tr) {
                template(en, tr, true, FlipperFonts.primary)?.let(::add)
                template(en, tr, false, FlipperFonts.secondary)?.let(::add)
            }
        }.sortedByDescending { it.columns.size } // uzun yazı önce: "Read RAW", "Read"den önce tutulur
    }

    private fun template(source: String, turkish: String, primary: Boolean, font: List<FlipperFonts.Glyph>): Template? {
        val columns = HashMap<Int, Int>()
        var pen = 0
        for (ch in source) {
            val g = font.getOrNull(ch.code - 32) ?: return null
            g.columns.forEachIndexed { i, mask -> if (mask != 0) columns.merge(pen + g.left + i, mask, Int::or) }
            pen += g.advance
        }
        if (columns.isEmpty()) return null
        val first = columns.keys.min()
        val last = columns.keys.max()
        var all = 0
        for (m in columns.values) all = all or m
        val top = Integer.numberOfTrailingZeros(all)
        val height = 32 - Integer.numberOfLeadingZeros(all) - top
        val width = last - first + 1
        // Çok küçük desenler simgelerle karışabilir
        if (width < 8 || columns.values.sumOf { Integer.bitCount(it) } < 12) return null
        return Template(
            source, turkish, primary,
            LongArray(width) { ((columns[first + it] ?: 0) ushr top).toLong() },
            height, FlipperFonts.BASELINE_BIT - top,
        )
    }

    /** Akış karesini (dikey bayt sayfaları) ekranda görünen yöne göre piksel dizisine açar. */
    fun pixels(data: ByteArray, orientation: Int): BooleanArray {
        val out = BooleanArray(W * H)
        if (data.size < W * H / 8) return out
        val flip = orientation == 1
        for (y in 0 until H) for (x in 0 until W) {
            if ((data[(y shr 3) * W + x].toInt() shr (y and 7)) and 1 == 1) {
                out[if (flip) (H - 1 - y) * W + (W - 1 - x) else y * W + x] = true
            }
        }
        return out
    }

    fun read(pixels: BooleanArray): List<ScreenText> {
        val screen = LongArray(W) { x ->
            var bits = 0L
            for (y in 0 until H) if (pixels[y * W + x]) bits = bits or (1L shl y)
            bits
        }
        val found = ArrayList<ScreenText>()
        for (t in templates) {
            val w = t.columns.size
            val mask = (1L shl t.height) - 1
            for (y in 0..H - t.height) {
                for (x in 0..W - w) {
                    val head = (screen[x] ushr y) and mask
                    val inverted = when (head) {
                        t.columns[0] -> false
                        t.columns[0] xor mask -> true
                        else -> continue
                    }
                    val flip = if (inverted) mask else 0L
                    var i = 1
                    while (i < w && (screen[x + i] ushr y) and mask == (t.columns[i] xor flip)) i++
                    if (i < w) continue
                    // Kelime sınırı: iki yanda ikişer boş sütun (yoksa "Added" içinde "Add" bulunur)
                    if (!blank(screen, x - 2, y, mask, flip) || !blank(screen, x - 1, y, mask, flip) ||
                        !blank(screen, x + w, y, mask, flip) || !blank(screen, x + w + 1, y, mask, flip)
                    ) continue
                    if (found.any { x < it.x + it.width + 2 && it.x < x + w + 2 && y < it.y + it.height && it.y < y + t.height }) continue
                    found += ScreenText(
                        t.source, t.turkish, x, y, w, t.height, y + t.ascent, inverted, t.primary,
                        buttonKey(screen, x, y, w, t.height, inverted),
                    )
                }
            }
        }
        return found.sortedWith(compareBy({ it.baseline }, { it.x }))
    }

    private fun blank(screen: LongArray, x: Int, y: Int, mask: Long, flip: Long): Boolean =
        x < 0 || x >= W || (screen[x] ushr y) and mask == flip

    /** Alt düğme kutusu en alt piksel satırına kadar doludur; liste seçimi oraya uzanmaz. */
    private fun buttonKey(screen: LongArray, x: Int, y: Int, w: Int, h: Int, inverted: Boolean): Int? {
        if (!inverted || y + h < 54) return null
        if ((x until x + w).any { (screen[it] ushr (H - 1)) and 1L == 0L }) return null
        val center = x + w / 2
        return when {
            center < 43 -> FlipperRpc.InputKey.LEFT
            center > 85 -> FlipperRpc.InputKey.RIGHT
            else -> FlipperRpc.InputKey.OK
        }
    }

    /** Menüde şu an seçili olan yazı: ters renkli satır; yoksa tek kalın satır (resmi ana menü). */
    fun selected(texts: List<ScreenText>): ScreenText? {
        val items = texts.filter { it.buttonKey == null }
        items.singleOrNull { it.inverted }?.let { return it }
        if (items.any { it.inverted }) return null
        return items.singleOrNull { it.primary && it.baseline > 16 }?.takeIf { items.count { t -> !t.primary } >= 1 }
    }

    /** Başlık satırı seçilemez. */
    fun isHeader(t: ScreenText): Boolean = t.primary && !t.inverted && t.baseline <= 12

    /** [target] yazısının üstüne gidip onaylamak için bir sonraki tuş. */
    fun nextStep(texts: List<ScreenText>, target: String): NavStep {
        val selected = selected(texts) ?: return NavStep.Lost
        if (selected.source == target) return NavStep.Confirm
        // Hedef kaydırmayla ekrandan çıktıysa listede ilerlemeyi sürdür
        val goal = texts.firstOrNull { it.source == target && it.buttonKey == null }
            ?: return NavStep.Press(FlipperRpc.InputKey.DOWN)
        val dy = goal.baseline - selected.baseline
        val dx = (goal.x + goal.width / 2) - (selected.x + selected.width / 2)
        return NavStep.Press(
            when {
                dy > 4 -> FlipperRpc.InputKey.DOWN
                dy < -4 -> FlipperRpc.InputKey.UP
                dx > 0 -> FlipperRpc.InputKey.RIGHT
                else -> FlipperRpc.InputKey.LEFT
            },
        )
    }
}
