package com.komuta.merkezi.ui.inspect3d

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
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
enum class Tex { NONE, CARBON, LID_TOP, LID_INNER_SCREENS, LID_FRONT, BASE_FRONT, KEYDECK }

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
    /** Sol / sağ mandal: 0 = kilitli, 1 = açık (ileri doğru sallanmış) */
    val latchL: Float = 0f,
    val latchR: Float = 0f,
    /** Taşıma kulpu: 0 = aşağı sarkıyor, 1 = yukarı kalkmış */
    val handle: Float = 0f,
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
        tag: String? = null, parent: Int = -1,
    ) {
        fun v(x: Float, y: Float, z: Float) = xf(V3(x, y, z))
        fun f(name: String, out: V3, vararg q: V3) {
            if (name in skip) return
            quad(q.toList(), outXf(out), color, emissive = emissive, shine = shine, tag = tag, parent = parent)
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

    /** Altıgen kesitli esnek kablo: noktalardan geçer, uçları kapalıdır. */
    fun tube(pts: List<V3>, r: Float, color: Int, shine: Float = 0.35f, sides: Int = 6) {
        if (pts.size < 2) return
        val up = V3(0f, 1f, 0f); val alt = V3(1f, 0f, 0f)
        class Fr(val t: V3, val n1: V3, val n2: V3)
        val frames = pts.indices.map { i ->
            val a = pts[max(0, i - 1)]; val c = pts[min(pts.size - 1, i + 1)]
            val t = (c - a).norm()
            val ref = if (abs(t dot up) > 0.9f) alt else up
            val n1 = (t cross ref).norm(); val n2 = (t cross n1).norm()
            Fr(t, n1, n2)
        }
        fun ring(i: Int): List<V3> = (0 until sides).map { k ->
            val a = (2 * PI * k / sides).toFloat(); val f = frames[i]
            pts[i] + f.n1 * (cos(a) * r) + f.n2 * (sin(a) * r)
        }
        val rings = pts.indices.map { ring(it) }
        for (i in 0 until pts.size - 1) for (k in 0 until sides) {
            val k2 = (k + 1) % sides
            val am = (2 * PI * (k + 0.5) / sides).toFloat(); val f = frames[i]
            val out = f.n1 * cos(am) + f.n2 * sin(am)
            quad(listOf(rings[i][k], rings[i][k2], rings[i + 1][k2], rings[i + 1][k]), out, color, shine = shine)
        }
        quad(rings.first(), frames.first().t * -1f, color, shine = shine)
        quad(rings.last(), frames.last().t, color, shine = shine)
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

private fun bez(a: V3, b: V3, c: V3, d: V3, n: Int): List<V3> = (0..n).map { i ->
    val t = i / n.toFloat(); val u = 1f - t
    a * (u * u * u) + b * (3f * u * u * t) + c * (3f * u * t * t) + d * (t * t * t)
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
        val frontFace = b.quad(
            listOf(V3(-W2, 0f, D2), V3(W2, 0f, D2), V3(W2, HB, D2), V3(-W2, HB, D2)), V3(0f, 0f, 1f), base, Tex.BASE_FRONT,
            listOf(0f to 1f, 1f to 1f, 1f to 0f, 0f to 0f), shine = 0.2f, tag = "front",
        )
        // yanlar ve arka: karbon + çelik çerçeve
        b.carbonSurface(V3(W2, 0f, D2), V3(0f, 0f, -1f), V3(0f, 1f, 0f), D, HB, V3(1f, 0f, 0f))
        b.carbonSurface(V3(-W2, 0f, -D2), V3(0f, 0f, 1f), V3(0f, 1f, 0f), D, HB, V3(-1f, 0f, 0f))
        b.carbonSurface(V3(-W2, 0f, -D2), V3(1f, 0f, 0f), V3(0f, 1f, 0f), Dim.W, HB, V3(0f, 0f, -1f))
        // üst yüzey (kapak açıkken görünen iç): karbon taban
        b.quad(
            listOf(V3(-W2, HB, -D2), V3(-W2, HB, D2), V3(W2, HB, D2), V3(W2, HB, -D2)), V3(0f, 1f, 0f), 0xFF262C35.toInt(), shine = 0.25f, tag = "baseTop",
        ).let { top ->
            // klavye güvertesi: referans görsel (boru, topuz, klavye, güç tuşu, iz topu)
            val deckD = 23.0f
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
        // sol yan: G/Ç paneli (USB-C x2, HDMI, RJ45, USB-A, SD, 3.5 mm, güç düğmesi) + künye
        run {
            val xl = -W2
            val plate = 0xFF1B1F26.toInt(); val rim = Palette.STEEL; val hole = Palette.BLACK
            b.box(xl - 0.28f, 2.3f, 1.4f, xl, 10.8f, 12.0f, plate, shine = 0.4f, skip = setOf("+x"))
            // çelik çerçeve
            b.box(xl - 0.4f, 2.3f, 1.4f, xl - 0.28f, 10.8f, 1.7f, rim, shine = 0.6f, skip = setOf("+x"))
            b.box(xl - 0.4f, 2.3f, 11.7f, xl - 0.28f, 10.8f, 12.0f, rim, shine = 0.6f, skip = setOf("+x"))
            b.box(xl - 0.4f, 2.3f, 1.4f, xl - 0.28f, 2.6f, 12.0f, rim, shine = 0.6f, skip = setOf("+x"))
            b.box(xl - 0.4f, 10.5f, 1.4f, xl - 0.28f, 10.8f, 12.0f, rim, shine = 0.6f, skip = setOf("+x"))
            val xo = xl - 0.3f
            fun port(z0: Float, z1: Float, y0: Float, y1: Float, inner: Int, tongue: Boolean = true) {
                b.box(xo - 0.1f, y0 - 0.14f, z0 - 0.14f, xo, y1 + 0.14f, z1 + 0.14f, Palette.STEEL, shine = 0.8f, skip = setOf("+x"))
                b.quad(listOf(V3(xo - 0.11f, y0, z0), V3(xo - 0.11f, y0, z1), V3(xo - 0.11f, y1, z1), V3(xo - 0.11f, y1, z0)), V3(-1f, 0f, 0f), hole, shine = 0.1f)
                if (tongue) {
                    val ym = (y0 + y1) / 2f
                    b.quad(listOf(V3(xo - 0.12f, ym - 0.1f, z0 + (z1 - z0) * 0.14f), V3(xo - 0.12f, ym - 0.1f, z1 - (z1 - z0) * 0.14f), V3(xo - 0.12f, ym + 0.1f, z1 - (z1 - z0) * 0.14f), V3(xo - 0.12f, ym + 0.1f, z0 + (z1 - z0) * 0.14f)), V3(-1f, 0f, 0f), inner, shine = 0.5f)
                }
            }
            port(2.2f, 3.9f, 9.1f, 9.9f, 0xFFB9C1CA.toInt())     // USB-C #1
            port(4.6f, 6.3f, 9.1f, 9.9f, 0xFFB9C1CA.toInt())     // USB-C #2
            port(7.0f, 10.6f, 9.0f, 9.9f, 0xFF3A424C.toInt())    // HDMI
            port(2.2f, 4.6f, 6.7f, 8.0f, 0xFFB08A3E.toInt())     // RJ45
            port(5.4f, 7.4f, 7.1f, 7.9f, 0xFF2B6CC9.toInt())     // USB-A (mavi)
            port(8.2f, 10.8f, 7.1f, 7.7f, 0xFF0A0C0F.toInt(), false) // SD yuvası
            // 3.5 mm jak + güç düğmesi
            b.cylX(xo - 0.12f, xo, 4.6f, 3.4f, 0.62f, Palette.STEEL)
            b.cylX(xo - 0.18f, xo - 0.1f, 4.6f, 3.4f, 0.36f, hole)
            b.cylX(xo - 0.5f, xo, 4.6f, 6.6f, 0.78f, 0xFF2A2F36.toInt())
            b.cylX(xo - 0.58f, xo - 0.48f, 4.6f, 6.6f, 0.56f, 0xFF9AA3AD.toInt())
            // durum LED'leri
            for ((i, col) in listOf(Palette.GREEN, 0xFFFFB000.toInt(), 0xFF00E5FF.toInt()).withIndex())
                b.quad(listOf(V3(xo - 0.12f, 4.35f, 8.4f + i * 0.9f), V3(xo - 0.12f, 4.35f, 8.9f + i * 0.9f), V3(xo - 0.12f, 4.85f, 8.9f + i * 0.9f), V3(xo - 0.12f, 4.35f + 0.5f, 8.4f + i * 0.9f)), V3(-1f, 0f, 0f), col, emissive = 0.9f)
            // künye levhası (arka yarıda)
            b.box(xl - 0.25f, 3.6f, -11.0f, xl, 6.2f, -6.2f, Palette.BRASS, shine = 0.55f, skip = setOf("+x"))
            for (i in 0 until 3) b.box(xl - 0.3f, 4.1f + i * 0.65f, -10.4f, xl - 0.25f, 4.35f + i * 0.65f, -6.9f - i * 0.9f, 0xFF3A2A10.toInt(), shine = 0f, skip = setOf("+x"))
        }
        // arka: etiket levhası
        b.box(-6f, 4f, -D2 - 0.25f, 6f, 7f, -D2, Palette.BRASS, shine = 0.5f)
        // antenler
        val aTip1 = V3(16f, HB + 10f, -D2 + 3f); val aTip2 = V3(18.4f, HB + 9f, -D2 + 3f)
        b.box(15.8f, HB, -D2 + 2.8f, 16.4f, HB + 10f, -D2 + 3.4f, Palette.STEEL_DARK, shine = 0.4f, tag = "antenna")
        b.box(18.1f, HB, -D2 + 2.8f, 18.7f, HB + 9f, -D2 + 3.4f, Palette.STEEL_DARK, shine = 0.4f, tag = "antenna")
        @Suppress("UNUSED_VARIABLE") val unused = aTip1 to aTip2

        // ---------------------------------------------------------------- Portlar ve kablolar
        run {
            val steelP = Palette.STEEL; val blk = Palette.BLACK; val zb = -D2
            fun backPort(x0: Float, x1: Float, y0: Float, y1: Float, inner: Int) {
                b.box(x0 - 0.18f, y0 - 0.18f, zb - 0.22f, x1 + 0.18f, y1 + 0.18f, zb, steelP, shine = 0.7f, skip = setOf("+z"))
                b.quad(listOf(V3(x0, y0, zb - 0.23f), V3(x1, y0, zb - 0.23f), V3(x1, y1, zb - 0.23f), V3(x0, y1, zb - 0.23f)), V3(0f, 0f, -1f), blk, shine = 0.1f)
                b.quad(listOf(V3(x0 + (x1 - x0) * 0.15f, y0 + (y1 - y0) * 0.3f, zb - 0.24f), V3(x1 - (x1 - x0) * 0.15f, y0 + (y1 - y0) * 0.3f, zb - 0.24f),
                    V3(x1 - (x1 - x0) * 0.15f, y0 + (y1 - y0) * 0.55f, zb - 0.24f), V3(x0 + (x1 - x0) * 0.15f, y0 + (y1 - y0) * 0.55f, zb - 0.24f)), V3(0f, 0f, -1f), inner, shine = 0.3f)
            }
            // arka sıra: RJ45, 2x USB-A, HDMI, SD
            backPort(-5.4f, -3.4f, 8.1f, 9.5f, 0xFFB08A3E.toInt())
            backPort(-2.6f, -0.9f, 8.1f, 8.9f, 0xFF2B6CC9.toInt())
            backPort(-0.1f, 1.6f, 8.1f, 8.9f, 0xFF2B6CC9.toInt())
            backPort(2.4f, 4.4f, 8.1f, 8.8f, 0xFF0A0C0F.toInt())
            backPort(5.0f, 5.9f, 8.1f, 9.4f, 0xFF3A424C.toInt())
            // durum LED'leri
            for ((i, col) in listOf(Palette.GREEN, 0xFFFFB000.toInt(), 0xFF00E5FF.toInt()).withIndex())
                b.quad(listOf(V3(-5.5f + i * 0.7f, 7.3f, zb - 0.26f), V3(-5.0f + i * 0.7f, 7.3f, zb - 0.26f), V3(-5.0f + i * 0.7f, 7.7f, zb - 0.26f), V3(-5.5f + i * 0.7f, 7.7f, zb - 0.26f)), V3(0f, 0f, -1f), col, emissive = 0.9f)
            // DC güç fişi + kalın kablo (arka plakadaki DC jack'e takılı)
            b.box(15.0f, 4.1f, zb - 2.3f, 15.8f, 4.9f, zb - 0.6f, 0xFF0B0D10.toInt(), shine = 0.35f, skip = setOf("+z"))
            b.box(14.7f, 3.85f, zb - 3.9f, 16.1f, 5.15f, zb - 2.3f, 0xFF16191E.toInt(), shine = 0.3f, skip = setOf("+z"))
            b.tube(bez(V3(15.4f, 4.5f, zb - 3.9f), V3(15.4f, 4.5f, zb - 7f), V3(15.4f, 0.2f, zb - 5f), V3(13.5f, -0.55f, zb - 9f), 10) +
                bez(V3(13.5f, -0.55f, zb - 9f), V3(11f, -0.55f, zb - 13f), V3(4f, -0.55f, zb - 12f), V3(-1f, -0.55f, zb - 19f), 10).drop(1), 0.38f, 0xFF101216.toInt())
            // sağ yan: USB fişi + örgülü kablo
            val xr2 = W2
            b.box(xr2, 7.4f, -1.7f, xr2 + 1.7f, 8.2f, 1.7f, 0xFFA7AFB8.toInt(), shine = 0.85f, skip = setOf("-x"))
            b.box(xr2 + 1.7f, 7.0f, -2.1f, xr2 + 3.9f, 8.6f, 2.1f, 0xFF15181D.toInt(), shine = 0.3f, skip = setOf("-x"))
            b.tube(bez(V3(xr2 + 3.9f, 7.8f, 0f), V3(xr2 + 8f, 7.8f, 0f), V3(xr2 + 9f, 3f, 1f), V3(xr2 + 8f, -0.55f, 3f), 10) +
                bez(V3(xr2 + 8f, -0.55f, 3f), V3(xr2 + 7f, -0.55f, 10f), V3(xr2 + 11f, -0.55f, 14f), V3(xr2 + 6f, -0.55f, 24f), 10).drop(1), 0.34f, 0xFF1B1F25.toInt(), shine = 0.5f)
            // sağ yan ön bölge: USB-C x2 ve mini HDMI
            fun rport(z0: Float, z1: Float, y0: Float, y1: Float, tongue: Int) {
                b.box(xr2, y0 - 0.14f, z0 - 0.14f, xr2 + 0.1f, y1 + 0.14f, z1 + 0.14f, Palette.STEEL, shine = 0.8f, skip = setOf("-x"))
                b.quad(listOf(V3(xr2 + 0.11f, y0, z0), V3(xr2 + 0.11f, y0, z1), V3(xr2 + 0.11f, y1, z1), V3(xr2 + 0.11f, y1, z0)), V3(1f, 0f, 0f), Palette.BLACK)
                val ym = (y0 + y1) / 2f
                b.quad(listOf(V3(xr2 + 0.12f, ym - 0.1f, z0 + (z1 - z0) * 0.15f), V3(xr2 + 0.12f, ym - 0.1f, z1 - (z1 - z0) * 0.15f), V3(xr2 + 0.12f, ym + 0.1f, z1 - (z1 - z0) * 0.15f), V3(xr2 + 0.12f, ym + 0.1f, z0 + (z1 - z0) * 0.15f)), V3(1f, 0f, 0f), tongue, shine = 0.5f)
            }
            rport(8.9f, 10.6f, 9.0f, 9.8f, 0xFFB9C1CA.toInt())
            rport(8.9f, 10.6f, 7.5f, 8.3f, 0xFFB9C1CA.toInt())
            rport(8.7f, 10.8f, 5.6f, 6.4f, 0xFF3A424C.toInt())
            // sağ yan: SD yuvası ve 3.5 mm ses jakı
            b.quad(listOf(V3(xr2 + 0.04f, 7.5f, 4.4f), V3(xr2 + 0.04f, 7.5f, 8.2f), V3(xr2 + 0.04f, 8.0f, 8.2f), V3(xr2 + 0.04f, 8.0f, 4.4f)), V3(1f, 0f, 0f), Palette.BLACK)
            b.quad(listOf(V3(xr2 + 0.05f, 7.62f, 4.6f), V3(xr2 + 0.05f, 7.62f, 6.0f), V3(xr2 + 0.05f, 7.85f, 6.0f), V3(xr2 + 0.05f, 7.85f, 4.6f)), V3(1f, 0f, 0f), 0xFFB08A3E.toInt(), shine = 0.6f)
            b.cylX(xr2, xr2 + 0.2f, 4.6f, 6.4f, 0.62f, steelP)
            b.cylX(xr2 + 0.15f, xr2 + 0.22f, 4.6f, 6.4f, 0.36f, Palette.BLACK)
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
            listOf(lid(V3(-W2, 0f, 0f)), lid(V3(W2, 0f, 0f)), lid(V3(W2, 0f, D)), lid(V3(-W2, 0f, D))), lidDir(V3(0f, -1f, 0f)), 0xFF262C35.toInt(), shine = 0.25f, tag = "lidInner",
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
        // ---------------------------------------------------------------- Kapak iç yüzü: çerçeve, plakalar, ızgaralar
        // (önden bakınca boşluk/siyah alan kalmasın: ekranların çevresi gerçek bir kapak iç döşemesi gibi dolu)
        run {
            val rail = Palette.STEEL; val plate = 0xFF343B46.toInt(); val plateDk = 0xFF1B2027.toInt()
            fun lb(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, c: Int, sh: Float = 0.5f) =
                b.box(x0, y0, z0, x1, y1, z1, c, shine = sh, skip = setOf("+y"), xf = ::lid, outXf = ::lidDir)
            // yan raylar, üst ve alt (menteşe) şeritleri
            lb(-W2, -0.5f, 0f, -W2 + 1.4f, 0f, D, rail); lb(W2 - 1.4f, -0.5f, 0f, W2, 0f, D, rail)
            lb(-W2 + 1.4f, -0.5f, D - 1.5f, W2 - 1.4f, 0f, D, rail)
            lb(-W2 + 1.4f, -0.5f, 0f, W2 - 1.4f, 0f, 2.2f, rail)
            // ekranların üstündeki bant: iki fırçalı çelik plaka + havalandırma ızgarası, ortada fener yuvası
            val zt0 = zs1 + 0.25f; val zt1 = D - 1.7f
            for (sx in listOf(-1f, 1f)) {
                val xa = if (sx > 0) 3.4f else -W2 + 1.6f; val xb = if (sx > 0) W2 - 1.6f else -3.4f
                lb(xa, -0.25f, zt0, xb, 0f, zt1, plate, 0.45f)
                for (i in 0 until 9) {
                    val x = xa + 0.9f + i * ((xb - xa - 1.8f) / 9f)
                    b.box(x, -0.31f, zt0 + 0.6f, x + 0.55f, -0.25f, zt1 - 0.6f, Palette.BLACK, shine = 0f, skip = setOf("+y"), xf = ::lid, outXf = ::lidDir)
                }
                for (rz in listOf(zt0 + 0.1f, zt1 - 0.5f)) b.box(xa + 0.3f, -0.34f, rz, xa + 0.7f, -0.25f, rz + 0.4f, Palette.BRASS, shine = 0.7f, skip = setOf("+y"), xf = ::lid, outXf = ::lidDir)
            }
            // menteşe tarafındaki alt bant: koyu plaka + perçinler
            lb(-W2 + 1.6f, -0.2f, 2.2f, W2 - 1.6f, 0f, zs0 - 0.2f, plateDk, 0.3f)
            for (i in -6..6) b.box(i * 2.9f - 0.25f, -0.32f, 2.9f - 0.25f + 0f, i * 2.9f + 0.25f, -0.2f, 2.9f + 0.25f, Palette.BRASS, shine = 0.7f, skip = setOf("+y"), xf = ::lid, outXf = ::lidDir)
            // ekranlar arası dikey ayırıcı çubuklar (yan ekran / orta ekran)
            for (sx in listOf(-1f, 1f)) lb(sx * 13.55f - 0.35f, -0.4f, zs0, sx * 13.55f + 0.35f, -0.05f, zs1, rail)
            // iç köşe takviyeleri
            for (sx in listOf(-1f, 1f)) for (sz in listOf(0f, 1f)) {
                val xa = if (sx > 0) W2 - 3.2f else -W2; val xb = if (sx > 0) W2 else -W2 + 3.2f
                val za = if (sz > 0) D - 3.2f else 0f; val zb = if (sz > 0) D else 3.2f
                lb(xa, -0.8f, za, xb, 0f, zb, Palette.STEEL_DARK, 0.6f)
                b.box((xa + xb) / 2f - 0.3f, -0.95f, (za + zb) / 2f - 0.3f, (xa + xb) / 2f + 0.3f, -0.8f, (za + zb) / 2f + 0.3f, Palette.BRASS, shine = 0.8f, skip = setOf("+y"), xf = ::lid, outXf = ::lidDir)
            }
        }
        // ---------------------------------------------------------------- Taban üstü: arka şerit ve yan çıtalar
        run {
            val z1d = D2 - 0.3f; val z0d = z1d - 23.0f
            val plate = 0xFF343B46.toInt()
            // arka bant (menteşe ile klavye güvertesi arası): çelik plaka + perçin sırası
            b.box(-W2 + 0.4f, HB, -D2 + 0.4f, W2 - 0.4f, HB + 0.18f, z0d - 0.05f, plate, shine = 0.45f, skip = setOf("-y"))
            for (i in -6..6) b.box(i * 3f - 0.25f, HB + 0.18f, -D2 + 0.9f, i * 3f + 0.25f, HB + 0.38f, -D2 + 1.4f, Palette.BRASS, shine = 0.7f)
            // yan çıtalar (güverte ile yan duvar arasındaki boşluğu kapatır)
            for (sx in listOf(-1f, 1f)) {
                val xa = if (sx > 0) W2 - 0.4f else -W2; val xb = if (sx > 0) W2 else -W2 + 0.4f
                b.box(xa, HB, -D2, xb, HB + 0.45f, D2, Palette.STEEL, shine = 0.55f)
            }
            // ön kenar çıtası
            b.box(-W2, HB, z1d, W2, HB + 0.45f, D2, Palette.STEEL, shine = 0.55f)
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
        // ---------------------------------------------------------------- Ön: mandallar ve taşıma kulpu (elle oynar)
        fun rot(p: V3, piv: V3, ang: Float): V3 {
            val dy = p.y - piv.y; val dz = p.z - piv.z
            val c = cos(ang); val sn = sin(ang)
            return V3(p.x, piv.y + dy * c + dz * sn, piv.z + dz * c - dy * sn)
        }
        fun rotD(d: V3, ang: Float): V3 { val c = cos(ang); val sn = sin(ang); return V3(d.x, d.y * c + d.z * sn, d.z * c - d.y * sn) }
        val zf = D2
        for ((cx, open) in listOf(-12.6f to s.latchL, 12.2f to s.latchR)) {
            val piv = V3(cx, 7.9f, zf + 0.3f)
            val ang = -(open * 62f) * PI.toFloat() / 180f
            val xf = { p: V3 -> rot(p, piv, ang) }; val oxf = { d: V3 -> rotD(d, ang) }
            // sabit taban plakası + mafsal
            b.box(cx - 2.0f, 7.0f, zf, cx + 2.0f, 8.6f, zf + 0.22f, Palette.STEEL_DARK, shine = 0.5f, parent = frontFace)
            b.cylX(cx - 1.7f, cx + 1.7f, 7.9f, zf + 0.3f, 0.34f, Palette.STEEL)
            // kol: gövde + üst halka + kırmızı/yeşil LED
            b.box(cx - 1.5f, 7.9f, zf + 0.06f, cx + 1.5f, 12.5f, zf + 0.5f, Palette.STEEL, shine = 0.55f, xf = xf, outXf = oxf, parent = frontFace)
            b.box(cx - 1.1f, 8.4f, zf + 0.5f, cx + 1.1f, 10.0f, zf + 0.62f, Palette.STEEL_DARK, shine = 0.4f, xf = xf, outXf = oxf, parent = frontFace)
            b.box(cx - 1.25f, 11.7f, zf + 0.5f, cx + 1.25f, 12.3f, zf + 0.7f, Palette.STEEL_DARK, shine = 0.6f, xf = xf, outXf = oxf, parent = frontFace)
            val led = if (open > 0.5f) Palette.GREEN else Palette.RED
            b.quad(
                listOf(xf(V3(cx - 0.5f, 10.4f, zf + 0.63f)), xf(V3(cx + 0.5f, 10.4f, zf + 0.63f)), xf(V3(cx + 0.5f, 11.3f, zf + 0.63f)), xf(V3(cx - 0.5f, 11.3f, zf + 0.63f))),
                oxf(V3(0f, 0f, 1f)), led, emissive = 1f, shine = 0.1f, parent = frontFace, tag = "lockLed",
            )
        }
        run {
            val piv = V3(0f, 7.3f, zf + 0.5f)
            val ang = s.handle * 80f * PI.toFloat() / 180f
            val xf = { p: V3 -> rot(p, piv, ang) }; val oxf = { d: V3 -> rotD(d, ang) }
            val leather = 0xFF111316.toInt()
            for (cx in listOf(-8.1f, 8.1f)) {
                b.box(cx - 1.35f, 6.0f, zf, cx + 1.35f, 8.6f, zf + 0.7f, 0xFF8A6B30.toInt(), shine = 0.7f, parent = frontFace)
                b.cylX(cx - 1.5f, cx + 1.5f, 7.3f, zf + 0.5f, 0.55f, Palette.STEEL)
                b.box(cx - 0.85f, 2.2f, zf + 0.12f, cx + 0.85f, 7.3f, zf + 0.95f, leather, shine = 0.3f, xf = xf, outXf = oxf, parent = frontFace)
                b.box(cx - 0.95f, 6.2f, zf + 0.05f, cx + 0.95f, 7.5f, zf + 1.05f, Palette.STEEL, shine = 0.6f, xf = xf, outXf = oxf, parent = frontFace)
            }
            b.box(-8.95f, 0.8f, zf + 0.1f, 8.95f, 3.3f, zf + 1.25f, leather, shine = 0.3f, xf = xf, outXf = oxf, parent = frontFace)
            // dikiş çizgisi
            b.box(-7.8f, 2.0f, zf + 1.25f, 7.8f, 2.22f, zf + 1.3f, 0xFF3A3F47.toInt(), shine = 0.2f, xf = xf, outXf = oxf, parent = frontFace)
        }
        return b.faces
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        fun ch(shift: Int): Int = (((a shr shift) and 0xFF) * (1 - k) + ((b shr shift) and 0xFF) * k).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** Dünya koordinatında önemli noktalar (fener LED'i, elle oynayan parçalar). */
    fun anchors(s: SceneState): List<Anchor> {
        val a = (s.lidAngleDeg * PI / 180.0).toFloat()
        val ca = cos(a); val sa = sin(a)
        fun lid(p: V3) = V3(p.x, Dim.HINGE_Y + p.y * ca + p.z * sa, Dim.HINGE_Z + p.z * ca - p.y * sa)
        val sh = Dim.W / 2.2f
        val lampZ = (3f + sh + Dim.D) / 2f
        fun rot(p: V3, piv: V3, ang: Float): V3 {
            val dy = p.y - piv.y; val dz = p.z - piv.z
            return V3(p.x, piv.y + dy * cos(ang) + dz * sin(ang), piv.z + dz * cos(ang) - dy * sin(ang))
        }
        val zf = Dim.D / 2f
        val hp = rot(V3(0f, 2.05f, zf + 0.5f), V3(0f, 7.3f, zf + 0.5f), s.handle * 80f * PI.toFloat() / 180f)
        fun lp(cx: Float, open: Float) = rot(V3(cx, 10.2f, zf + 0.3f), V3(cx, 7.9f, zf + 0.3f), -(open * 62f) * PI.toFloat() / 180f)
        return listOf(
            Anchor("FENER LED", lid(V3(0f, -0.1f, lampZ))),
            Anchor("KULP", hp),
            Anchor("MANDAL_SOL", lp(-12.6f, s.latchL)),
            Anchor("MANDAL_SAG", lp(12.2f, s.latchR)),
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
class RenderFace(val src: Face, val sx: FloatArray, val sy: FloatArray, val shade: Float, val spec: Float, val depth: Float, val body: Boolean = false)

object Renderer {
    private val light = V3(-0.45f, 0.85f, 0.55f).norm()
    private val fill = V3(0.7f, 0.25f, 0.3f).norm()

    class Projected(val faces: List<RenderFace>, val project: (V3) -> Triple<Float, Float, Float>?)

    fun project(faces: List<Face>, cam: Camera, w: Float, h: Float, lidDeg: Float = 0f): Projected {
        val pos = cam.position()
        val f = (cam.target - pos).norm()
        val r = (f cross V3(0f, 1f, 0f)).norm()
        val u = r cross f
        val focal = min(w, h) * 1.05f
        fun proj(p: V3): Triple<Float, Float, Float>? {
            val d = p - pos
            val z = d dot f
            if (z < 0.5f) return null
            return Triple(w / 2f + (d dot r) / z * focal, h / 2f - (d dot u) / z * focal, z)
        }
        val out = ArrayList<RenderFace>(faces.size + 256)
        val keys = FloatArray(faces.size)
        val kept = BooleanArray(faces.size)
        for ((i, fc) in faces.withIndex()) {
            val p = fc.p
            val n = ((p[1] - p[0]) cross (p[2] - p[0])).norm()
            val cen = centroid(p)
            if ((n dot (cen - pos)) >= 0f) continue // arka yüz
            val area = if (p.size >= 3) ((p[1] - p[0]) cross (p[2] - p[0])).len() else 0f
            val isBody = fc.tex != Tex.NONE || area > 100f
            if (!isBody && hiddenBehindBody(pos, cen, lidDeg)) continue // gövdenin arkasında kalan ayrıntı
            val diff = max(0f, n dot light) * 0.62f + max(0f, n dot fill) * 0.16f
            val shade = 0.42f + diff
            val vdir = (pos - cen).norm()
            val refl = (n * (2f * (n dot light)) - light).norm()
            val spec = if (fc.shine > 0f) max(0f, refl dot vdir).pow(18f) * fc.shine else 0f
            // Uzun, dokusuz yüzeyler (raylar, nervürler) küçük parçalara bölünür: ressam sıralamasında
            // üstlerindeki perçin/ayrıntıyı yanlışlıkla örtmesinler (yandan bakınca detay kaybolması).
            var nu = 1; var nv = 1
            if (!isBody && p.size == 4) {
                nu = ceil(((p[1] - p[0]).len() / 4.5f).toDouble()).toInt().coerceIn(1, 10)
                nv = ceil(((p[3] - p[0]).len() / 4.5f).toDouble()).toInt().coerceIn(1, 10)
            }
            var zAll = 0f; var okAll = true
            for (v in p) { val pr = proj(v); if (pr == null) { okAll = false; break }; zAll += pr.third }
            if (okAll) { keys[i] = zAll / p.size; kept[i] = true }
            for (iu in 0 until nu) for (iv in 0 until nv) {
                val pts: List<V3> = if (nu == 1 && nv == 1) p else {
                    fun bil(u: Float, v: Float): V3 = p[0] * ((1 - u) * (1 - v)) + p[1] * (u * (1 - v)) + p[2] * (u * v) + p[3] * ((1 - u) * v)
                    val u0 = iu.toFloat() / nu; val u1 = (iu + 1f) / nu; val v0 = iv.toFloat() / nv; val v1 = (iv + 1f) / nv
                    listOf(bil(u0, v0), bil(u1, v0), bil(u1, v1), bil(u0, v1))
                }
                val sx = FloatArray(pts.size); val sy = FloatArray(pts.size)
                var ok = true; var zs = 0f
                for ((j, v) in pts.withIndex()) {
                    val pr = proj(v)
                    if (pr == null) { ok = false; break }
                    sx[j] = pr.first; sy[j] = pr.second; zs += pr.third
                }
                if (!ok) continue
                out += RenderFace(fc, sx, sy, shade, spec, zs / pts.size, isBody)
            }
        }
        // sıralama: uzaktan yakına; üstte duran ayrıntı ebeveynin hemen önünde
        val depthOf = HashMap<Face, Float>()
        for ((i, fc) in faces.withIndex()) if (kept[i]) depthOf[fc] = keys[i]
        // Önce gövde yüzeyleri (uzaktan yakına), sonra üstteki ayrıntılar: ayrıntı hiçbir zaman gövdenin altında kalmaz.
        val sorted = out.sortedWith(compareBy<RenderFace> { if (it.body) 0 else 1 }.thenByDescending { rf ->
            val pi = rf.src.parent
            val base = if (pi >= 0 && pi < faces.size) depthOf[faces[pi]] ?: rf.depth else rf.depth
            if (pi >= 0) base - 0.05f else base
        })
        return Projected(sorted, ::proj)
    }

    /** [q] noktası, kameradan bakınca taban/kapak kutusunun (hafif küçültülmüş) arkasında mı? */
    private fun hiddenBehindBody(cam: V3, q: V3, lidDeg: Float): Boolean {
        val W2 = Dim.W / 2f; val D2 = Dim.D / 2f; val m = 0.14f
        if (segHitsBox(cam, q, -W2 + m, m, -D2 + m, W2 - m, Dim.HB - m, D2 - m)) return true
        val a = Math.toRadians(lidDeg.toDouble()).toFloat()
        val ca = cos(a); val sa = sin(a)
        fun toLid(p: V3): V3 {
            val dy = p.y - Dim.HINGE_Y; val dz = p.z - Dim.HINGE_Z
            return V3(p.x, dy * ca - dz * sa, dy * sa + dz * ca)
        }
        val lc = toLid(cam); val lq = toLid(q)
        return segHitsBox(lc, lq, -W2 + m, m, m, W2 - m, Dim.HL - m, Dim.D - m)
    }

    private fun segHitsBox(a: V3, b: V3, x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float): Boolean {
        var t0 = 0f; var t1 = 1f
        fun slab(o: Float, d: Float, lo: Float, hi: Float): Boolean {
            if (abs(d) < 1e-6f) return o in lo..hi
            var ta = (lo - o) / d; var tb = (hi - o) / d
            if (ta > tb) { val t = ta; ta = tb; tb = t }
            t0 = max(t0, ta); t1 = min(t1, tb)
            return t0 <= t1
        }
        val d = b - a
        return slab(a.x, d.x, x0, x1) && slab(a.y, d.y, y0, y1) && slab(a.z, d.z, z0, z1) && t0 < 0.999f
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
