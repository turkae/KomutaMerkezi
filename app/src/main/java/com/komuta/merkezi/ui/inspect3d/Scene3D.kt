package com.komuta.merkezi.ui.inspect3d

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Cyberdeck'in gerçek boyutlu 3B modeli (santimetre). Android'den bağımsız saf Kotlin: geometri, kamera, ışık, derinlik sıralaması.
 * Çizim (Compose/Canvas) ayrı katmandadır; model tek kaynak olduğu için JVM testinde de aynen çizilip doğrulanır.
 *
 * Eksenler: x sağ, y yukarı, z izleyiciye doğru. Kasa orijinde: x ±20, z ±13, y 0..13. Kapak menteşesi arka-üst kenarda.
 */

data class V3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: V3) = V3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = V3(x * s, y * s, z * s)
    infix fun dot(o: V3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: V3) = V3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    fun len() = sqrt(x * x + y * y + z * z)
    fun norm(): V3 { val l = len(); return if (l < 1e-6f) this else V3(x / l, y / l, z / l) }
}

/** Dokular. CARBON_* karbon fiber parçası (döşenir), diğerleri referans görsellerden kırpılır. */
enum class Tex { NONE, CARBON, LID_TOP, LID_INNER_SCREENS, LID_FRONT, BASE_FRONT, KEYDECK, CONSOLE }

class Face(
    val p: List<V3>,
    val color: Int,
    val tex: Tex = Tex.NONE,
    /** Her köşe için (u,v) 0..1 */
    val uv: FloatArray? = null,
    /** 0..1: ışıktan bağımsız parlama payı */
    val emissive: Float = 0f,
    val shine: Float = 0f,
    /** Aynı yüzeyde üstte duran ayrıntı: sıralamada ebeveynin hemen önüne çizilir. */
    val parent: Int = -1,
    val tag: String? = null,
)

/** Sahne durumu: dış animasyonlar. */
data class SceneState(
    /** 0..105 derece */
    val lidAngleDeg: Float = 0f,
    /** Beyaz fener LED'i 0..1 */
    val lamp: Float = 0f,
    /** Mandal 0 = kilitli, 1 = açık */
    val latchOpen: Float = 0f,
    /** Kapalı kilidin kırmızı LED'i / açıkken yeşil */
    val lockedLedOn: Boolean = true,
)

object Palette {
    const val STEEL = 0xFF4A5059.toInt()
    const val STEEL_DARK = 0xFF2A2E35.toInt()
    const val CARBON = 0xFF14171C.toInt()
    const val BRASS = 0xFFB08A3E.toInt()
    const val COPPER = 0xFFA96B42.toInt()
    const val LEATHER = 0xFF15171A.toInt()
    const val RUBBER = 0xFF0C0D0F.toInt()
    const val BLACK = 0xFF05070A.toInt()
    const val RED = 0xFFFF2A4B.toInt()
    const val GREEN = 0xFF39FF88.toInt()
    const val WHITE = 0xFFF4FAFF.toInt()
}

object Dim {
    const val W = 40f
    const val D = 26f
    const val HB = 13f
    const val HL = 5f
    const val HINGE_Y = HB
    const val HINGE_Z = -D / 2f
    const val CON_Z0 = 13.8f
    const val CON_Z1 = 32.9f
    const val CON_H = 2.0f
}

/** İnşa yardımcıları. */
private class Builder {
    val faces = ArrayList<Face>()

    fun add(f: Face): Int { faces += f; return faces.size - 1 }

    /** Köşeleri, dış normal [out] yönüne bakacak şekilde (saat yönünün tersi) sıralar; uv ile birlikte. */
    fun quad(
        pts: List<V3>, out: V3, color: Int, tex: Tex = Tex.NONE, uv: List<Pair<Float, Float>>? = null,
        emissive: Float = 0f, shine: Float = 0f, parent: Int = -1, tag: String? = null,
    ): Int {
        var p = pts
        var t = uv
        val n = (p[1] - p[0]) cross (p[2] - p[0])
        if ((n dot out) < 0f) { p = p.reversed(); t = t?.reversed() }
        return add(Face(p, color, tex, t?.let { l -> FloatArray(l.size * 2) { if (it % 2 == 0) l[it / 2].first else l[it / 2].second } }, emissive, shine, parent, tag))
    }

    /** Dış yüzü dışarı bakan kutu. skip: atlanacak yönler ("+x","-x","+y","-y","+z","-z"). */
    fun box(
        x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, color: Int,
        emissive: Float = 0f, shine: Float = 0.2f, skip: Set<String> = emptySet(), xf: (V3) -> V3 = { it }, outXf: (V3) -> V3 = { it },
        tag: String? = null,
    ) {
        fun v(x: Float, y: Float, z: Float) = xf(V3(x, y, z))
        fun f(name: String, out: V3, vararg q: V3) {
            if (name in skip) return
            quad(q.toList(), outXf(out), color, emissive = emissive, shine = shine, tag = tag)
        }
        f("+x", V3(1f, 0f, 0f), v(x1, y0, z0), v(x1, y0, z1), v(x1, y1, z1), v(x1, y1, z0))
        f("-x", V3(-1f, 0f, 0f), v(x0, y0, z0), v(x0, y0, z1), v(x0, y1, z1), v(x0, y1, z0))
        f("+y", V3(0f, 1f, 0f), v(x0, y1, z0), v(x0, y1, z1), v(x1, y1, z1), v(x1, y1, z0))
        f("-y", V3(0f, -1f, 0f), v(x0, y0, z0), v(x0, y0, z1), v(x1, y0, z1), v(x1, y0, z0))
        f("+z", V3(0f, 0f, 1f), v(x0, y0, z1), v(x1, y0, z1), v(x1, y1, z1), v(x0, y1, z1))
        f("-z", V3(0f, 0f, -1f), v(x0, y0, z0), v(x1, y0, z0), v(x1, y1, z0), v(x0, y1, z0))
    }

    /** x ekseni boyunca 8 kenarlı silindir (menteşe/SMA). */
    fun cylX(x0: Float, x1: Float, cy: Float, cz: Float, r: Float, color: Int, xf: (V3) -> V3 = { it }, outXf: (V3) -> V3 = { it }) {
        val n = 8
        for (i in 0 until n) {
            val a0 = (2 * PI * i / n).toFloat(); val a1 = (2 * PI * (i + 1) / n).toFloat()
            val am = (a0 + a1) / 2f
            val p0 = xf(V3(x0, cy + r * sin(a0), cz + r * cos(a0)))
            val p1 = xf(V3(x1, cy + r * sin(a0), cz + r * cos(a0)))
            val p2 = xf(V3(x1, cy + r * sin(a1), cz + r * cos(a1)))
            val p3 = xf(V3(x0, cy + r * sin(a1), cz + r * cos(a1)))
            quad(listOf(p0, p1, p2, p3), outXf(V3(0f, sin(am), cos(am))), color, shine = 0.6f)
        }
        // kapaklar
        val capL = (0 until n).map { val a = (2 * PI * it / n).toFloat(); xf(V3(x0, cy + r * sin(a), cz + r * cos(a))) }
        val capR = (0 until n).map { val a = (2 * PI * it / n).toFloat(); xf(V3(x1, cy + r * sin(a), cz + r * cos(a))) }
        quad(capL, outXf(V3(-1f, 0f, 0f)), color, shine = 0.6f)
        quad(capR, outXf(V3(1f, 0f, 0f)), color, shine = 0.6f)
    }

    /** Karbon fiber döşemeli yüzey: büyük yüzeyi cm cinsinden küçük karolara böler (perspektifte doğru dokulu). */
    fun carbonSurface(origin: V3, du: V3, dv: V3, uLen: Float, vLen: Float, out: V3, tile: Float = 6.5f, xf: (V3) -> V3 = { it }, outXf: (V3) -> V3 = { it }) {
        val nu = max(1, (uLen / tile).toInt()); val nv = max(1, (vLen / tile).toInt())
        for (i in 0 until nu) for (j in 0 until nv) {
            val u0 = i * uLen / nu; val u1 = (i + 1) * uLen / nu; val v0 = j * vLen / nv; val v1 = (j + 1) * vLen / nv
            fun pt(u: Float, v: Float) = xf(origin + du * u + dv * v)
            quad(
                listOf(pt(u0, v0), pt(u1, v0), pt(u1, v1), pt(u0, v1)), outXf(out), Palette.CARBON, Tex.CARBON,
                listOf(0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f), shine = 0.25f,
            )
        }
    }
}

object CyberdeckModel {

    /** Kasa, kapak, konsol, ayrıntılar. */
    fun build(s: SceneState): List<Face> {
        val b = Builder()
        val W2 = Dim.W / 2f; val D2 = Dim.D / 2f; val HB = Dim.HB; val HL = Dim.HL; val D = Dim.D
        val a = (s.lidAngleDeg * PI / 180.0).toFloat()
        val ca = cos(a); val sa = sin(a)

        // kapak yerel -> dünya (menteşe etrafında dönüş)
        fun lid(p: V3) = V3(p.x, Dim.HINGE_Y + p.y * ca + p.z * sa, Dim.HINGE_Z + p.z * ca - p.y * sa)
        fun lidDir(d: V3) = V3(d.x, d.y * ca + d.z * sa, d.z * ca - d.y * sa)

        // ---------------------------------------------------------------- Taban gövde
        val base = Palette.STEEL_DARK
        b.box(-W2, 0f, -D2, W2, HB, D2, base, shine = 0.15f, skip = setOf("+z", "+x", "-x", "-z", "+y"))
        // ön yüz: kilit paneli, kulp, parmak izi, tuş takımı (referans görsel)
        b.quad(
            listOf(V3(-W2, 0f, D2), V3(W2, 0f, D2), V3(W2, HB, D2), V3(-W2, HB, D2)), V3(0f, 0f, 1f), base, Tex.BASE_FRONT,
            listOf(0f to 1f, 1f to 1f, 1f to 0f, 0f to 0f), shine = 0.2f, tag = "front",
        )
        // yanlar ve arka: karbon + çelik çerçeve
        b.carbonSurface(V3(W2, 0f, D2), V3(0f, 0f, -1f), V3(0f, 1f, 0f), D, HB, V3(1f, 0f, 0f))
        b.carbonSurface(V3(-W2, 0f, -D2), V3(0f, 0f, 1f), V3(0f, 1f, 0f), D, HB, V3(-1f, 0f, 0f))
        b.carbonSurface(V3(-W2, 0f, -D2), V3(1f, 0f, 0f), V3(0f, 1f, 0f), Dim.W, HB, V3(0f, 0f, -1f))
        // üst yüzey (kapak açıkken görünen iç): karbon taban
        b.quad(
            listOf(V3(-W2, HB, -D2), V3(-W2, HB, D2), V3(W2, HB, D2), V3(W2, HB, -D2)), V3(0f, 1f, 0f), 0xFF181C22.toInt(), shine = 0.2f, tag = "baseTop",
        ).let { top ->
            // klavye güvertesi: referans görsel (boru, topuz, klavye, güç tuşu, iz topu)
            val deckD = Dim.W / 2.78f
            val z1 = D2 - 0.3f; val z0 = z1 - deckD
            b.quad(
                listOf(V3(-W2 + 0.4f, HB + 0.02f, z0), V3(-W2 + 0.4f, HB + 0.02f, z1), V3(W2 - 0.4f, HB + 0.02f, z1), V3(W2 - 0.4f, HB + 0.02f, z0)),
                V3(0f, 1f, 0f), Palette.CARBON, Tex.KEYDECK, listOf(0f to 0f, 0f to 1f, 1f to 1f, 1f to 0f), shine = 0.35f, parent = top, tag = "deck",
            )
            // arka havalandırma ızgarası
            for (i in 0 until 9) {
                val x = -8f + i * 2f
                b.quad(
                    listOf(V3(x, HB + 0.03f, -D2 + 1.2f), V3(x, HB + 0.03f, -D2 + 3.2f), V3(x + 0.7f, HB + 0.03f, -D2 + 3.2f), V3(x + 0.7f, HB + 0.03f, -D2 + 1.2f)),
                    V3(0f, 1f, 0f), Palette.BLACK, parent = top,
                )
            }
        }
        // alt taban
        b.quad(
            listOf(V3(-W2, 0f, -D2), V3(W2, 0f, -D2), V3(W2, 0f, D2), V3(-W2, 0f, D2)), V3(0f, -1f, 0f), Palette.BLACK, shine = 0.05f,
        )
        // lastik ayaklar
        for (sx in listOf(-1f, 1f)) for (sz in listOf(-1f, 1f))
            b.box(sx * (W2 - 4.5f) - 1.4f, -0.8f, sz * (D2 - 3f) - 1.4f, sx * (W2 - 4.5f) + 1.4f, 0f, sz * (D2 - 3f) + 1.4f, Palette.RUBBER, shine = 0f)

        // taban köşe koruyucuları (çelik/bakır perçinli)
        for (sx in listOf(-1f, 1f)) for (sz in listOf(-1f, 1f)) {
            val x0 = if (sx > 0) W2 - 2.3f else -W2; val x1 = if (sx > 0) W2 else -W2 + 2.3f
            val z0 = if (sz > 0) D2 - 2.3f else -D2; val z1 = if (sz > 0) D2 else -D2 + 2.3f
            b.box(x0, 0f, z0, x1, 2.6f, z1, Palette.STEEL, shine = 0.5f)
        }

        // yan paneller: USB-C, 3.5 mm, havalandırma; sol: SMA anten girişleri
        val xr = W2 + 0.03f
        b.quad(listOf(V3(xr, 7.2f, -2.2f), V3(xr, 7.2f, 2.2f), V3(xr, 8.4f, 2.2f), V3(xr, 8.4f, -2.2f)), V3(1f, 0f, 0f), Palette.BLACK, tag = "port")
        b.quad(listOf(V3(xr, 7.35f, -1.9f), V3(xr, 7.35f, 1.9f), V3(xr, 8.25f, 1.9f), V3(xr, 8.25f, -1.9f)), V3(1f, 0f, 0f), 0xFF1D2229.toInt(), tag = "port")
        for (i in 0 until 6) {
            val z = -9f + i * 1.6f
            b.quad(listOf(V3(xr, 3f, z), V3(xr, 3f, z + 0.7f), V3(xr, 6f, z + 0.7f), V3(xr, 6f, z)), V3(1f, 0f, 0f), Palette.BLACK)
        }
        b.cylX(-W2 - 0.9f, -W2, 8.5f, -5f, 0.9f, Palette.BRASS)
        b.cylX(-W2 - 0.9f, -W2, 8.5f, 0f, 0.9f, Palette.BRASS)
        // arka: etiket levhası
        b.box(-6f, 4f, -D2 - 0.25f, 6f, 7f, -D2, Palette.BRASS, shine = 0.5f)
        // antenler
        val aTip1 = V3(16f, HB + 10f, -D2 + 3f); val aTip2 = V3(18.4f, HB + 9f, -D2 + 3f)
        b.box(15.8f, HB, -D2 + 2.8f, 16.4f, HB + 10f, -D2 + 3.4f, Palette.STEEL_DARK, shine = 0.4f, tag = "antenna")
        b.box(18.1f, HB, -D2 + 2.8f, 18.7f, HB + 9f, -D2 + 3.4f, Palette.STEEL_DARK, shine = 0.4f, tag = "antenna")
        @Suppress("UNUSED_VARIABLE") val unused = aTip1 to aTip2

        // ön: mandal LED'leri (referans dokudaki mandalların üstünde; kilitliyken kırmızı, açıkken yeşil)
        val open = s.latchOpen
        for (lx in listOf(-12.6f, 12.2f)) {
            val led = if (s.lockedLedOn) Palette.RED else Palette.GREEN
            b.quad(
                listOf(V3(lx - 0.5f, 10.9f, D2 + 0.05f), V3(lx + 0.5f, 10.9f, D2 + 0.05f), V3(lx + 0.5f, 11.8f, D2 + 0.05f), V3(lx - 0.5f, 11.8f, D2 + 0.05f)),
                V3(0f, 0f, 1f), led, emissive = if (s.lockedLedOn || open > 0.5f) 1f else 0.25f, shine = 0.1f, tag = "lockLed",
            )
        }

        // ---------------------------------------------------------------- Menteşeler (kapakla birlikte)
        for (sx in listOf(-12f, 12f)) {
            b.cylX(sx - 3.2f, sx + 3.2f, Dim.HINGE_Y, Dim.HINGE_Z - 0.2f, 1.1f, Palette.STEEL)
            b.box(sx - 3.2f, HB - 0.1f, -D2 - 0.9f, sx + 3.2f, HB + 0.3f, -D2 + 1.6f, Palette.STEEL, shine = 0.6f)
        }

        // ---------------------------------------------------------------- Kapak
        val lt = Palette.STEEL_DARK
        // üst (dış) yüz: Ay-Yıldız emblemi
        b.quad(
            listOf(lid(V3(-W2, HL, 0f)), lid(V3(-W2, HL, D)), lid(V3(W2, HL, D)), lid(V3(W2, HL, 0f))), lidDir(V3(0f, 1f, 0f)), lt, Tex.LID_TOP,
            listOf(0f to 0f, 0f to 1f, 1f to 1f, 1f to 0f), shine = 0.4f, tag = "lidTop",
        )
        // ön yüz: OLED şerit + mandal tutucuları
        b.quad(
            listOf(lid(V3(-W2, 0f, D)), lid(V3(W2, 0f, D)), lid(V3(W2, HL, D)), lid(V3(-W2, HL, D))), lidDir(V3(0f, 0f, 1f)), lt, Tex.LID_FRONT,
            listOf(0f to 1f, 1f to 1f, 1f to 0f, 0f to 0f), shine = 0.2f, tag = "lidFront",
        )
        // yanlar, arka
        b.carbonSurface(V3(W2, 0f, 0f), V3(0f, 0f, 1f), V3(0f, 1f, 0f), D, HL, V3(1f, 0f, 0f), tile = 8.5f, xf = ::lid, outXf = ::lidDir)
        b.carbonSurface(V3(-W2, 0f, D), V3(0f, 0f, -1f), V3(0f, 1f, 0f), D, HL, V3(-1f, 0f, 0f), tile = 8.5f, xf = ::lid, outXf = ::lidDir)
        b.quad(
            listOf(lid(V3(-W2, 0f, 0f)), lid(V3(W2, 0f, 0f)), lid(V3(W2, HL, 0f)), lid(V3(-W2, HL, 0f))), lidDir(V3(0f, 0f, -1f)), Palette.CARBON, shine = 0.2f,
        )
        // iç yüz: karbon + üç ekran
        val inner = b.quad(
            listOf(lid(V3(-W2, 0f, 0f)), lid(V3(W2, 0f, 0f)), lid(V3(W2, 0f, D)), lid(V3(-W2, 0f, D))), lidDir(V3(0f, -1f, 0f)), 0xFF181C22.toInt(), shine = 0.2f, tag = "lidInner",
        )
        val sh = Dim.W / 2.2f
        val zs0 = 3.0f; val zs1 = zs0 + sh
        b.quad(
            listOf(lid(V3(-W2 + 0.2f, -0.02f, zs0)), lid(V3(W2 - 0.2f, -0.02f, zs0)), lid(V3(W2 - 0.2f, -0.02f, zs1)), lid(V3(-W2 + 0.2f, -0.02f, zs1))),
            lidDir(V3(0f, -1f, 0f)), Palette.CARBON, Tex.LID_INNER_SCREENS,
            listOf(0f to 1f, 1f to 1f, 1f to 0f, 0f to 0f), emissive = 0.55f, shine = 0.5f, parent = inner, tag = "screens",
        )
        // beyaz fener LED'i: iç yüzün üst çerçevesinde, ekranların üstünde (kapak açıkken yukarı bakar)
        val lampZ = (zs1 + D) / 2f
        val housing = b.quad(
            listOf(lid(V3(-2.6f, -0.03f, lampZ - 0.9f)), lid(V3(2.6f, -0.03f, lampZ - 0.9f)), lid(V3(2.6f, -0.03f, lampZ + 0.9f)), lid(V3(-2.6f, -0.03f, lampZ + 0.9f))),
            lidDir(V3(0f, -1f, 0f)), 0xFF0B0E12.toInt(), shine = 0.6f, parent = inner, tag = "lampHousing",
        )
        val lampBase = 0xFF28303A.toInt()
        val lampColor = blend(lampBase, Palette.WHITE, s.lamp)
        b.quad(
            listOf(lid(V3(-2.1f, -0.05f, lampZ - 0.55f)), lid(V3(2.1f, -0.05f, lampZ - 0.55f)), lid(V3(2.1f, -0.05f, lampZ + 0.55f)), lid(V3(-2.1f, -0.05f, lampZ + 0.55f))),
            lidDir(V3(0f, -1f, 0f)), lampColor, emissive = s.lamp, shine = 0.8f, parent = housing, tag = "lamp",
        )
        // kapak köşe koruyucuları
        for (sx in listOf(-1f, 1f)) for (sz in listOf(0f, 1f)) {
            val x0 = if (sx > 0) W2 - 2.3f else -W2; val x1 = if (sx > 0) W2 else -W2 + 2.3f
            val z0 = if (sz > 0) D - 2.3f else 0f; val z1 = if (sz > 0) D else 2.3f
            b.box(x0, 0f, z0, x1, HL + 0.5f, z1, Palette.STEEL, shine = 0.5f, xf = ::lid, outXf = ::lidDir)
        }
        // ---------------------------------------------------------------- Canta ayrintilari (arka, yanlar, menteseler)
        val steel = Palette.STEEL; val steelD = Palette.STEEL_DARK; val brass = Palette.BRASS
        fun rivet(x: Float, y: Float, z: Float, axis: Char, dir: Float, xf: (V3) -> V3 = { it }, oxf: (V3) -> V3 = { it }) {
            val r = 0.28f; val t = 0.22f
            when (axis) {
                'z' -> b.box(x - r, y - r, if (dir < 0) z - t else z, x + r, y + r, if (dir < 0) z else z + t, brass, shine = 0.7f, xf = xf, outXf = oxf)
                else -> b.box(if (dir < 0) x - t else x, y - r, z - r, if (dir < 0) x else x + t, y + r, z + r, brass, shine = 0.7f, xf = xf, outXf = oxf)
            }
        }
        // taban arka: celik raylar, dikey nervurler, rivet sirasi
        b.box(-W2, HB - 1.5f, -D2 - 0.4f, W2, HB, -D2, steel, shine = 0.5f, skip = setOf("-y", "+z"))
        b.box(-W2, 0f, -D2 - 0.4f, W2, 1.5f, -D2, steel, shine = 0.5f, skip = setOf("-y", "+z"))
        for (rx in listOf(-9.5f, 9.5f)) b.box(rx - 0.4f, 1.5f, -D2 - 0.3f, rx + 0.4f, HB - 1.5f, -D2, steelD, shine = 0.45f, skip = setOf("+z"))
        for (i in -3..3) { rivet(i * 5.6f, HB - 0.75f, -D2 - 0.4f, 'z', -1f); rivet(i * 5.6f, 0.75f, -D2 - 0.4f, 'z', -1f) }
        // arka baglanti plakasi: 2x SMA, USB-C, DC jack
        b.box(10.2f, 3.0f, -D2 - 0.35f, 17.4f, 9.4f, -D2, 0xFF0A0C0F.toInt(), shine = 0.3f, skip = setOf("+z"))
        for (cx in listOf(12.2f, 15.4f)) b.box(cx - 0.7f, 6.6f, -D2 - 1.0f, cx + 0.7f, 8.0f, -D2 - 0.35f, brass, shine = 0.8f, skip = setOf("+z"))
        b.box(11.2f, 3.9f, -D2 - 0.5f, 13.6f, 4.9f, -D2 - 0.35f, 0xFF2B323B.toInt(), shine = 0.6f, skip = setOf("+z"))
        b.box(14.6f, 3.7f, -D2 - 0.6f, 16.2f, 5.3f, -D2 - 0.35f, steel, shine = 0.7f, skip = setOf("+z"))
        // arka havalandirma yuvalari
        for (i in 0 until 8) b.box(-17f + i * 1.4f, 3.4f, -D2 - 0.06f, -16.4f + i * 1.4f, 9.2f, -D2, Palette.BLACK, shine = 0f, skip = setOf("+z"))
        // yan raylar ve rivetler (taban)
        for (sx in listOf(-1f, 1f)) {
            val x0 = if (sx > 0) W2 else -W2 - 0.4f; val x1 = if (sx > 0) W2 + 0.4f else -W2
            b.box(x0, HB - 1.5f, -D2 + 2.3f, x1, HB, D2 - 2.3f, steel, shine = 0.5f, skip = setOf("-y"))
            b.box(x0, 0f, -D2 + 2.3f, x1, 1.5f, D2 - 2.3f, steel, shine = 0.5f, skip = setOf("-y"))
            b.box(x0 + (if (sx > 0) 0f else 0f), 1.5f, -0.4f, x1, HB - 1.5f, 0.4f, steelD, shine = 0.45f)
            for (zi in -2..2) {
                rivet(sx * W2, HB - 0.75f, zi * 4.2f, 'x', sx); rivet(sx * W2, 0.75f, zi * 4.2f, 'x', sx)
            }
        }
        // kapak arka: raylar, nervurler, rivetler
        b.box(-W2, 0f, -0.4f, W2, 1.0f, 0f, steel, shine = 0.5f, skip = setOf("+z"), xf = ::lid, outXf = ::lidDir)
        b.box(-W2, HL - 1.0f, -0.4f, W2, HL, 0f, steel, shine = 0.5f, skip = setOf("+z"), xf = ::lid, outXf = ::lidDir)
        for (rx in listOf(-9.5f, 0f, 9.5f)) b.box(rx - 0.4f, 1.0f, -0.3f, rx + 0.4f, HL - 1.0f, 0f, steelD, shine = 0.45f, skip = setOf("+z"), xf = ::lid, outXf = ::lidDir)
        for (i in -3..3) { rivet(i * 5.6f, 0.5f, -0.4f, 'z', -1f, ::lid, ::lidDir); rivet(i * 5.6f, HL - 0.5f, -0.4f, 'z', -1f, ::lid, ::lidDir) }
        // kapak yan raylar
        for (sx in listOf(-1f, 1f)) {
            val x0 = if (sx > 0) W2 else -W2 - 0.4f; val x1 = if (sx > 0) W2 + 0.4f else -W2
            b.box(x0, 0f, 2.3f, x1, 1.0f, D - 2.3f, steel, shine = 0.5f, skip = setOf("-y"), xf = ::lid, outXf = ::lidDir)
            b.box(x0, HL - 1.0f, 2.3f, x1, HL, D - 2.3f, steel, shine = 0.5f, skip = setOf("-y"), xf = ::lid, outXf = ::lidDir)
        }
        // surekli piyano mentese: pim + ek mafsallar
        b.cylX(-W2 + 1f, W2 - 1f, Dim.HINGE_Y, Dim.HINGE_Z - 0.2f, 0.45f, Palette.STEEL)
        for (kx in listOf(-17.5f, -4.5f, 4.5f, 17.5f)) b.cylX(kx - 1.6f, kx + 1.6f, Dim.HINGE_Y, Dim.HINGE_Z - 0.2f, 1.0f, Palette.STEEL)
        // lastik kapak tamponlari (kapak ust kenar)
        for (sx in listOf(-1f, 1f)) b.box(sx * (W2 - 6f) - 1.5f, HL, 3f, sx * (W2 - 6f) + 1.5f, HL + 0.35f, 4.5f, Palette.RUBBER, shine = 0f, xf = ::lid, outXf = ::lidDir)
        // ---------------------------------------------------------------- Konsol (D-Pad, HOME, KİLİTLE)
        val cz0 = Dim.CON_Z0; val cz1 = Dim.CON_Z1; val ch = Dim.CON_H
        b.box(-W2, 0f, cz0, W2, ch, cz1, Palette.STEEL_DARK, shine = 0.3f, skip = setOf("+y"))
        b.quad(
            listOf(V3(-W2, ch, cz0), V3(-W2, ch, cz1), V3(W2, ch, cz1), V3(W2, ch, cz0)), V3(0f, 1f, 0f), Palette.CARBON, Tex.CONSOLE,
            listOf(0f to 0f, 0f to 1f, 1f to 1f, 1f to 0f), shine = 0.4f, tag = "console",
        )
        // konsol cerceve raylari + lastik ayaklar
        b.box(-W2, ch, cz1 - 0.5f, W2, ch + 0.35f, cz1, Palette.STEEL, shine = 0.5f)
        b.box(-W2, ch, cz0, -W2 + 0.5f, ch + 0.35f, cz1, Palette.STEEL, shine = 0.5f)
        b.box(W2 - 0.5f, ch, cz0, W2, ch + 0.35f, cz1, Palette.STEEL, shine = 0.5f)
        // konsol kablosu
        for (i in 0 until 4) {
            val t = i / 3f
            val cz = cz0 - 0.2f + t * 0f
            b.box(-1.2f + (i - 1.5f) * 0.5f, 1.6f, cz - 0.8f, -0.8f + (i - 1.5f) * 0.5f, 2.2f, cz + 0.3f, Palette.RUBBER, shine = 0.2f)
        }
        return b.faces
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        fun ch(shift: Int): Int = (((a shr shift) and 0xFF) * (1 - k) + ((b shr shift) and 0xFF) * k).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** Dünya koordinatında ilgi noktası (hotspot) konumları. */
    fun anchors(s: SceneState): List<Anchor> {
        val a = (s.lidAngleDeg * PI / 180.0).toFloat()
        val ca = cos(a); val sa = sin(a)
        fun lid(p: V3) = V3(p.x, Dim.HINGE_Y + p.y * ca + p.z * sa, Dim.HINGE_Z + p.z * ca - p.y * sa)
        val sh = Dim.W / 2.2f
        val lampZ = (3f + sh + Dim.D) / 2f
        return listOf(
            Anchor("EKRANLAR", lid(V3(0f, 0f, 3f + sh / 2f))),
            Anchor("KLAVYE", V3(0f, Dim.HB, 3.5f)),
            Anchor("FENER LED", lid(V3(0f, -0.1f, lampZ))),
            Anchor("MENTEŞE", V3(12f, Dim.HB + 0.8f, Dim.HINGE_Z)),
            Anchor("PORT", V3(Dim.W / 2f, 7.8f, 0f)),
            Anchor("ANTEN", V3(16.1f, Dim.HB + 10f, -Dim.D / 2f + 3f)),
            Anchor("KONSOL", V3(-8.5f, Dim.CON_H, 21.0f)),
            Anchor("KİLİT", V3(0f, 6.5f, Dim.D / 2f + 0.3f)),
        )
    }
}

data class Anchor(val name: String, val p: V3)

/** Yörünge kamerası. */
class Camera(var yawDeg: Float = 28f, var pitchDeg: Float = 24f, var dist: Float = 64f, var target: V3 = V3(0f, 7f, 8f)) {
    fun position(): V3 {
        val yaw = Math.toRadians(yawDeg.toDouble()).toFloat(); val pit = Math.toRadians(pitchDeg.toDouble()).toFloat()
        return V3(target.x + dist * cos(pit) * sin(yaw), target.y + dist * sin(pit), target.z + dist * cos(pit) * cos(yaw))
    }
}

/** Ekrana izdüşürülmüş, ışıklandırılmış yüz. */
class RenderFace(val src: Face, val sx: FloatArray, val sy: FloatArray, val shade: Float, val spec: Float, val depth: Float)

object Renderer {
    private val light = V3(-0.45f, 0.85f, 0.55f).norm()
    private val fill = V3(0.7f, 0.25f, 0.3f).norm()

    class Projected(val faces: List<RenderFace>, val project: (V3) -> Triple<Float, Float, Float>?)

    fun project(faces: List<Face>, cam: Camera, w: Float, h: Float, lampGlow: Float = 0f): Projected {
        val pos = cam.position()
        val f = (cam.target - pos).norm()
        val r = (f cross V3(0f, 1f, 0f)).norm()
        val u = r cross f
        val focal = min(w, h) * 1.05f
        fun proj(p: V3): Triple<Float, Float, Float>? {
            val d = p - pos
            val z = d dot f
            if (z < 1f) return null
            return Triple(w / 2f + (d dot r) / z * focal, h / 2f - (d dot u) / z * focal, z)
        }
        val out = ArrayList<RenderFace>(faces.size)
        val keys = FloatArray(faces.size)
        val kept = BooleanArray(faces.size)
        for ((i, fc) in faces.withIndex()) {
            val p = fc.p
            val n = ((p[1] - p[0]) cross (p[2] - p[0])).norm()
            val cen = centroid(p)
            if ((n dot (cen - pos)) >= 0f) continue // arka yüz
            val sx = FloatArray(p.size); val sy = FloatArray(p.size)
            var ok = true; var zs = 0f
            for ((j, v) in p.withIndex()) {
                val pr = proj(v)
                if (pr == null) { ok = false; break }
                sx[j] = pr.first; sy[j] = pr.second; zs += pr.third
            }
            if (!ok) continue
            val diff = max(0f, n dot light) * 0.62f + max(0f, n dot fill) * 0.16f
            val shade = 0.42f + diff
            val vdir = (pos - cen).norm()
            val refl = (n * (2f * (n dot light)) - light).norm()
            val spec = if (fc.shine > 0f) max(0f, refl dot vdir).pow(18f) * fc.shine else 0f
            out += RenderFace(fc, sx, sy, shade, spec, zs / p.size)
            keys[i] = zs / p.size
            kept[i] = true
        }
        // sıralama: uzaktan yakına; üstte duran ayrıntı ebeveynin hemen önünde
        val depthOf = HashMap<Face, Float>()
        for ((i, fc) in faces.withIndex()) if (kept[i]) depthOf[fc] = keys[i]
        val sorted = out.sortedByDescending { rf ->
            val pi = rf.src.parent
            val base = if (pi >= 0 && pi < faces.size) depthOf[faces[pi]] ?: rf.depth else rf.depth
            if (pi >= 0) base - 0.05f else base
        }
        return Projected(sorted, ::proj)
    }

    private fun centroid(p: List<V3>): V3 {
        var x = 0f; var y = 0f; var z = 0f
        for (v in p) { x += v.x; y += v.y; z += v.z }
        val k = 1f / p.size
        return V3(x * k, y * k, z * k)
    }

    /** Işıklandırılmış yüzey rengi (doku yoksa). */
    fun litColor(rf: RenderFace): Int {
        val c = rf.src.color
        val sh = rf.shade * (1f - rf.src.emissive) + rf.src.emissive * 1.15f
        fun ch(shift: Int): Int {
            val base = (c shr shift) and 0xFF
            val v = base * sh + 255f * rf.spec * 0.55f
            return v.toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    @Suppress("unused") fun absf(x: Float) = abs(x)
}
