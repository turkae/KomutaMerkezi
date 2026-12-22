package com.komuta.merkezi.audio

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Uygulamada kullanılan tüm ses efektleri. */
enum class Sfx(val fileName: String) {
    KEY("key_mx_blue.wav"),
    KEY_SPACE("key_space.wav"),
    TOGGLE("toggle_switch.wav"),
    DIAL("dial_tick.wav"),
    RADAR("radar_ping.wav"),
    RELAY("relay_clack.wav"),
    POWER_UP("power_up.wav"),
    POWER_DOWN("power_down.wav"),
    CONFIRM("confirm.wav"),
    ERROR("error.wav"),
    BEEP("beep.wav"),
    LATCH_OPEN("latch_open.wav"),
    LATCH_CLOSE("latch_close.wav"),
    LID_MOTOR("lid_motor.wav"),
    LOCK_ERROR("lock_error.wav"),
    BIO_OK("bio_ok.wav"),
    BIO_FAIL("bio_fail.wav"),
    PIN_BEEP("pin_beep.wav"),
    KNOB_DETENT("knob_detent.wav"),
    BTN_DOWN("btn_down.wav"),
    BTN_UP("btn_up.wav"),
    POST_CLICK("post_click.wav"),
    BALL_ROLL("ball_roll.wav"),
    LIGHT_UP("light_up.wav"),
    LIGHT_RAINBOW("light_rainbow.wav"),
    THEME_SWAP("theme_swap.wav"),
    CASE_OPEN("case_open.wav"),
    CASE_CLOSE("case_close.wav"),
    CASE_UNLOCK("case_unlock.wav"),
    CASE_LOCK("case_lock.wav"),
    PWR_LATCH("pwr_latch.wav"),
    PWR_POP("pwr_pop.wav"),
}

/**
 * Harici ses dosyası kullanmadan, ses efektlerini matematiksel olarak sentezler.
 * Mekanik switch (Cherry MX Blue tarzı çift "klik" + gövde "thock"), metal toggle, röle vb.
 */
object SoundSynth {
    const val RATE = 32000

    private class Track(seconds: Float) {
        val data = FloatArray((seconds * RATE).toInt())

        fun tone(t0: Float, dur: Float, f0: Float, f1: Float, amp: Float, decay: Float) {
            val start = (t0 * RATE).toInt()
            val n = (dur * RATE).toInt()
            var phase = 0.0
            for (i in 0 until n) {
                val idx = start + i
                if (idx >= data.size) break
                val p = i / n.toFloat()
                val f = f0 + (f1 - f0) * p
                phase += 2 * PI * f / RATE
                data[idx] += (sin(phase) * amp * exp(-decay * i / RATE.toFloat())).toFloat()
            }
        }

        fun noise(t0: Float, dur: Float, amp: Float, decay: Float, seed: Int, highPass: Boolean) {
            val rnd = Random(seed)
            val start = (t0 * RATE).toInt()
            val n = (dur * RATE).toInt()
            var prev = 0f
            for (i in 0 until n) {
                val idx = start + i
                if (idx >= data.size) break
                val x = rnd.nextFloat() * 2f - 1f
                val y = if (highPass) x - prev else x
                prev = x
                data[idx] += y * amp * exp(-decay * i / RATE.toFloat())
            }
        }

        /** Alçak geçiren gürültü: fan/hava akışı. [rise]/[fall] zarf süreleri (sn). */
        fun lowNoise(t0: Float, dur: Float, amp: Float, alpha: Float, rise: Float, fall: Float, seed: Int) {
            val rnd = Random(seed)
            val start = (t0 * RATE).toInt()
            val n = (dur * RATE).toInt()
            var y = 0f
            for (i in 0 until n) {
                val idx = start + i
                if (idx >= data.size) break
                val t = i / RATE.toFloat()
                val env = (minOf(1f, t / rise) * minOf(1f, (dur - t) / fall)).coerceAtLeast(0f)
                y += ((rnd.nextFloat() * 2f - 1f) - y) * alpha
                data[idx] += y * amp * env
            }
        }


        /** Bant geçiren gürültü patlaması: [lo]..[hi] Hz arası, [attack] sn yükselme, [decay] üstel sönme. */
        fun band(t0: Float, dur: Float, amp: Float, lo: Float, hi: Float, attack: Float, decay: Float, seed: Int) {
            val rnd = Random(seed)
            val start = (t0 * RATE).toInt()
            val n = (dur * RATE).toInt()
            val aHi = 1f - exp(-2f * PI.toFloat() * hi / RATE)
            val aLo = 1f - exp(-2f * PI.toFloat() * lo / RATE)
            var yh = 0f; var yl = 0f
            for (i in 0 until n) {
                val idx = start + i
                if (idx >= data.size) break
                val t = i / RATE.toFloat()
                val x = rnd.nextFloat() * 2f - 1f
                yh += (x - yh) * aHi
                yl += (x - yl) * aLo
                val env = (if (attack > 0f) minOf(1f, t / attack) else 1f) * exp(-decay * t)
                data[idx] += (yh - yl) * amp * env * 1.6f
            }
        }

        /** Metal yankı: birkaç uyumsuz (inharmonik) kiriş modu; sert vuruşta tınlayan metal. */
        fun ping(t0: Float, f: Float, decay: Float, amp: Float) {
            tone(t0, 6f / decay, f, f, amp, decay)
            tone(t0, 4f / decay, f * 2.76f, f * 2.76f, amp * 0.45f, decay * 1.5f)
            tone(t0, 3f / decay, f * 5.4f, f * 5.4f, amp * 0.2f, decay * 2.2f)
        }

        /** Tek bir mandal/kilit "tık"ı: keskin klik + metal tınısı + gövde vuruşu. */
        fun snap(t0: Float, pitch: Float, amp: Float, heavy: Float, seed: Int) {
            band(t0, 0.006f, amp, 2200f, 11000f, 0f, 750f, seed)
            ping(t0, 2300f * pitch, 140f, amp * 0.10f)
            ping(t0 + 0.0008f, 3900f * pitch, 200f, amp * 0.06f)
            tone(t0, 0.045f, 190f * pitch, 100f * pitch, amp * (0.55f + 0.4f * heavy), 70f)
            band(t0 + 0.004f, 0.05f, amp * 0.14f, 700f, 3200f, 0f, 70f, seed + 1)
        }


        /** Kapak kalkışı parçaları ([o] sn ofsetle): conta "pfft", menteşe gıcırtısı, sınırda yumuşak "tok". */
        fun openPieces(o: Float) {
            band(o + 0.000f, 0.26f, 0.34f, 600f, 3600f, 0.035f, 10f, 31)
            tone(o + 0.000f, 0.09f, 130f, 80f, 0.40f, 32f)
            lowNoise(o + 0.10f, 1.20f, 0.10f, 0.12f, 0.2f, 0.25f, 32)
            creak(o + 0.12f, o + 1.25f, 0.10f, 33)
            band(o + 1.30f, 0.05f, 0.7f, 90f, 1900f, 0f, 110f, 34)
            tone(o + 1.30f, 0.20f, 105f, 52f, 1.0f, 24f)
            tone(o + 1.30f, 0.09f, 240f, 130f, 0.5f, 55f)
            band(o + 1.31f, 0.03f, 0.12f, 800f, 3000f, 0f, 90f, 38)
        }

        /** Kapak kapanışı parçaları ([o] sn ofsetle): gıcırtı, hava sıkışması, ağır "tok", conta. */
        fun closePieces(o: Float) {
            lowNoise(o + 0.02f, 1.05f, 0.09f, 0.12f, 0.15f, 0.25f, 51)
            creak(o + 0.05f, o + 0.95f, 0.09f, 52)
            lowNoise(o + 0.82f, 0.36f, 0.34f, 0.07f, 0.28f, 0.02f, 53)
            band(o + 1.12f, 0.035f, 0.85f, 70f, 1700f, 0f, 150f, 54)
            tone(o + 1.12f, 0.24f, 88f, 40f, 1.0f, 20f)
            tone(o + 1.12f, 0.10f, 215f, 120f, 0.65f, 48f)
            tone(o + 1.12f, 0.35f, 56f, 38f, 0.55f, 11f)
            band(o + 1.125f, 0.14f, 0.28f, 250f, 1500f, 0.004f, 30f, 55)
            band(o + 1.135f, 0.03f, 0.12f, 800f, 3000f, 0f, 90f, 39)
        }

        /**
         * Menteşe sürtünmesi: yalnızca filtrelenmiş gürültü (sürtünme "rrrk"). Saf sinüs/ton YOK: tonlu parçalar
         * "ding-duu" gibi bip dizisi gibi duyulur, gerçek menteşe ise tonsuz hışırtı + hafif çıtırtıdır.
         */
        fun creak(t0: Float, t1: Float, amp: Float, seed: Int) {
            val rnd = Random(seed)
            var t = t0
            while (t < t1) {
                val d = 0.06f + rnd.nextFloat() * 0.12f
                val lo = 300f + rnd.nextFloat() * 300f
                val hi = lo + 500f + rnd.nextFloat() * 700f
                band(t, d, amp * (0.35f + rnd.nextFloat() * 0.65f), lo, hi, 0.018f, 9f, seed + (t * 1000).toInt())
                t += d * 0.7f + 0.02f + rnd.nextFloat() * 0.06f
            }
        }

        fun hum(t0: Float, dur: Float, base: Float, amp: Float) {
            val start = (t0 * RATE).toInt()
            val n = (dur * RATE).toInt()
            for (i in 0 until n) {
                val idx = start + i
                if (idx >= data.size) break
                val t = i / RATE.toFloat()
                val env = (minOf(1f, t / 0.25f) * minOf(1f, (dur - t) / 0.35f)).coerceAtLeast(0f)
                val v = sin(2 * PI * base * t) + 0.5 * sin(2 * PI * base * 2 * t) + 0.25 * sin(2 * PI * base * 3 * t)
                data[idx] += (v * amp * env).toFloat()
            }
        }

        fun toPcm(peak: Float): ShortArray {
            var max = 0.0001f
            for (v in data) max = maxOf(max, abs(v))
            val gain = peak / max
            return ShortArray(data.size) { (data[it] * gain * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort() }
        }
    }

    fun render(sfx: Sfx): ShortArray = when (sfx) {
        Sfx.KEY -> Track(0.13f).apply {
            noise(0.000f, 0.004f, 1.0f, 600f, 1, true)         // üst "klik"
            tone(0.000f, 0.012f, 3200f, 2600f, 0.5f, 220f)
            noise(0.009f, 0.004f, 0.8f, 600f, 2, true)         // alt "klik" (MX Blue çift tık)
            tone(0.012f, 0.040f, 210f, 120f, 0.9f, 55f)        // gövde "thock"
            tone(0.012f, 0.060f, 95f, 70f, 0.6f, 40f)
        }.toPcm(0.85f)
        Sfx.KEY_SPACE -> Track(0.16f).apply {
            noise(0.000f, 0.005f, 1.0f, 500f, 3, true)
            tone(0.010f, 0.070f, 150f, 80f, 1.0f, 35f)
            tone(0.010f, 0.090f, 70f, 55f, 0.7f, 30f)
            noise(0.012f, 0.050f, 0.15f, 90f, 4, false)
        }.toPcm(0.85f)
        Sfx.TOGGLE -> Track(0.16f).apply {
            tone(0.000f, 0.020f, 2800f, 2200f, 0.9f, 140f)
            noise(0.000f, 0.003f, 1.0f, 800f, 5, true)
            tone(0.060f, 0.030f, 1900f, 1400f, 0.8f, 110f)
            noise(0.060f, 0.003f, 0.9f, 800f, 6, true)
            tone(0.002f, 0.050f, 420f, 300f, 0.5f, 60f)
        }.toPcm(0.9f)
        Sfx.DIAL -> Track(0.05f).apply {
            tone(0f, 0.014f, 1500f, 1200f, 0.9f, 200f)
            noise(0f, 0.002f, 0.8f, 900f, 7, true)
            tone(0f, 0.025f, 260f, 200f, 0.5f, 90f)
        }.toPcm(0.7f)
        Sfx.RADAR -> Track(0.42f).apply {
            tone(0f, 0.12f, 1250f, 1250f, 1.0f, 20f)
            tone(0.16f, 0.2f, 1250f, 1250f, 0.25f, 14f)
        }.toPcm(0.55f)
        Sfx.RELAY -> Track(0.2f).apply {
            noise(0f, 0.006f, 1.0f, 500f, 8, true)
            tone(0f, 0.06f, 180f, 110f, 1.0f, 45f)
            noise(0.075f, 0.006f, 0.8f, 500f, 9, true)
            tone(0.075f, 0.05f, 240f, 140f, 0.7f, 50f)
        }.toPcm(0.9f)
        // Açılış: güç rölesi "klank" -> fanın dönmeye başlaması -> disk/ısınma tıkırtıları -> POST "bip"
        Sfx.POWER_UP -> Track(2.3f).apply {
            noise(0f, 0.006f, 1.0f, 500f, 10, true)
            tone(0f, 0.09f, 170f, 100f, 1.0f, 38f)
            noise(0.09f, 0.005f, 0.7f, 450f, 12, true)           // röle ikinci temas
            lowNoise(0.12f, 1.9f, 0.55f, 0.25f, 1.1f, 0.5f, 13)   // fan hava akışı (artarak)
            hum(0.15f, 1.9f, 62f, 0.12f)
            tone(0.15f, 1.3f, 40f, 150f, 0.10f, 1.0f)            // fan motoru devri
            for (i in 0 until 5) noise(0.75f + i * 0.13f + (i % 2) * 0.03f, 0.004f, 0.35f, 500f, 40 + i, true)   // disk/ısıtıcı tıkırtısı
            tone(1.72f, 0.12f, 1000f, 1000f, 0.45f, 9f)          // POST bip
            tone(1.72f, 0.12f, 2000f, 2000f, 0.12f, 9f)
        }.toPcm(0.8f)
        // Kapanış: fan yavaşlar, kapasitör boşalır, röle "tık"
        Sfx.POWER_DOWN -> Track(1.9f).apply {
            tone(0f, 0.05f, 700f, 500f, 0.25f, 40f)
            lowNoise(0f, 1.45f, 0.45f, 0.22f, 0.02f, 1.2f, 14)
            tone(0f, 1.4f, 150f, 35f, 0.12f, 1.6f)
            hum(0f, 1.3f, 58f, 0.10f)
        }.toPcm(0.8f)
        // Güç tuşu içeri basılıp kilitlenir: yay + kilit + hafif gövde "thock"
        Sfx.PWR_LATCH -> Track(0.22f).apply {
            tone(0f, 0.025f, 700f, 450f, 0.5f, 90f)
            noise(0f, 0.004f, 0.8f, 500f, 50, true)
            tone(0.03f, 0.07f, 130f, 70f, 1.0f, 42f)
            noise(0.045f, 0.004f, 1.0f, 450f, 51, true)
            tone(0.045f, 0.10f, 2100f, 1700f, 0.35f, 60f)
        }.toPcm(0.9f)
        // Güç tuşu serbest kalır: yay boşalır, tuş yukarı fırlar
        Sfx.PWR_POP -> Track(0.2f).apply {
            tone(0f, 0.03f, 300f, 520f, 0.5f, 80f)
            noise(0.012f, 0.004f, 0.9f, 500f, 52, true)
            tone(0.015f, 0.06f, 220f, 120f, 0.9f, 45f)
            tone(0.02f, 0.1f, 1500f, 1300f, 0.25f, 55f)
        }.toPcm(0.85f)
        Sfx.CONFIRM -> Track(0.25f).apply {
            tone(0f, 0.09f, 880f, 880f, 0.7f, 18f)
            tone(0.09f, 0.14f, 1320f, 1320f, 0.7f, 16f)
        }.toPcm(0.6f)
        Sfx.ERROR -> Track(0.3f).apply {
            tone(0f, 0.12f, 220f, 200f, 0.8f, 8f)
            tone(0.14f, 0.14f, 165f, 150f, 0.8f, 8f)
        }.toPcm(0.6f)
        // Çanta mandalı açılır: yaylı iki "tak-tık" (önce sol, sonra sağ mandal)
        Sfx.LATCH_OPEN -> Track(0.5f).apply {
            snap(0.000f, 1.00f, 1.0f, 0.2f, 21)
            snap(0.095f, 1.12f, 0.9f, 0.2f, 23)
            band(0.02f, 0.06f, 0.10f, 900f, 3800f, 0.005f, 45f, 25)   // yay boşalması
        }.toPcm(0.92f)
        // Mandal kapanır: sürgü kayar, ağır metal "çak" ile oturur (iki mandal)
        Sfx.LATCH_CLOSE -> Track(0.6f).apply {
            band(0.000f, 0.05f, 0.10f, 600f, 2600f, 0.04f, 25f, 41)
            snap(0.055f, 0.82f, 1.0f, 0.9f, 42)
            band(0.110f, 0.05f, 0.10f, 600f, 2600f, 0.04f, 25f, 43)
            snap(0.165f, 0.90f, 0.95f, 0.9f, 44)
        }.toPcm(0.95f)
        Sfx.LID_MOTOR -> Track(1.2f).apply {
            hum(0f, 1.1f, 90f, 0.35f)
            tone(0f, 1.1f, 160f, 420f, 0.25f, 1.6f)
            noise(0f, 1.1f, 0.05f, 2f, 24, false)
        }.toPcm(0.55f)
        // Çanta kapağı açılırken: lastik conta "pşşt" + menteşe gıcırtısı + sınırda yumuşak dayanma
        // Çanta kapağı açılır: conta "pfft" -> menteşe gıcırtısı -> sınırda yumuşak, dolgun "tok"
        Sfx.CASE_OPEN -> Track(1.9f).apply {
            band(0.000f, 0.26f, 0.34f, 600f, 3600f, 0.035f, 10f, 31)           // conta havası
            tone(0.000f, 0.09f, 130f, 80f, 0.40f, 32f)
            lowNoise(0.10f, 1.20f, 0.10f, 0.12f, 0.2f, 0.25f, 32)              // sürtünme hışırtısı
            creak(0.12f, 1.25f, 0.10f, 33)
            band(1.30f, 0.05f, 0.7f, 90f, 1900f, 0f, 110f, 34)                  // dayanak "tok"
            tone(1.30f, 0.20f, 105f, 52f, 1.0f, 24f)
            tone(1.30f, 0.09f, 240f, 130f, 0.5f, 55f)
            ping(1.305f, 640f, 38f, 0.13f)
            band(1.33f, 0.04f, 0.16f, 1500f, 7000f, 0f, 120f, 35)              // mandal takımı tıkırtısı
            band(1.38f, 0.03f, 0.10f, 1500f, 7000f, 0f, 120f, 36)
            band(1.45f, 0.025f, 0.06f, 1500f, 7000f, 0f, 120f, 37)
        }.toPcm(0.92f)
        // Çanta kapağı kapanırken: yavaş gıcırtı + ağır "tok" kapanma + conta
        // Çanta kapağı kapanır: gıcırtı -> kapanırken hava sıkışması -> ağır, tok kapanma -> conta oturması
        // TEK PARÇA kilit açılışı: iki mandal neredeyse aynı anda "tak" -> kapak kalkar -> sınırda "tok" (araya ayrı ses girmez)
        Sfx.CASE_UNLOCK -> Track(2.7f).apply {
            snap(0.000f, 1.00f, 1.0f, 0.2f, 21)
            snap(0.035f, 1.12f, 0.85f, 0.2f, 23)
            openPieces(0.56f)
            band(1.89f, 0.04f, 0.16f, 1500f, 7000f, 0f, 120f, 35)
        }.toPcm(0.92f)
        // TEK PARÇA kilitlenme: kapak kapanır, ağır "tok", hemen ardından mandallar tek bir "klik" gibi oturur
        Sfx.CASE_LOCK -> Track(1.8f).apply {
            closePieces(0f)
            snap(1.19f, 0.85f, 0.75f, 0.8f, 42)
            snap(1.215f, 0.95f, 0.55f, 0.7f, 44)
        }.toPcm(0.95f)
        Sfx.CASE_CLOSE -> Track(1.9f).apply {
            lowNoise(0.02f, 1.05f, 0.09f, 0.12f, 0.15f, 0.25f, 51)
            creak(0.05f, 0.95f, 0.09f, 52)
            lowNoise(0.82f, 0.36f, 0.34f, 0.07f, 0.28f, 0.02f, 53)              // sıkışan hava "vuuf"
            band(1.12f, 0.035f, 0.85f, 70f, 1700f, 0f, 150f, 54)                // kapanma darbesi
            tone(1.12f, 0.24f, 88f, 40f, 1.0f, 20f)                             // ağır gövde "tok"
            tone(1.12f, 0.10f, 215f, 120f, 0.65f, 48f)
            tone(1.12f, 0.35f, 56f, 38f, 0.55f, 11f)                            // kasa içi boşluk uğultusu
            band(1.125f, 0.14f, 0.28f, 250f, 1500f, 0.004f, 30f, 55)            // conta "fup"
            ping(1.13f, 880f, 34f, 0.13f); ping(1.13f, 1710f, 50f, 0.08f)       // metal aksam titreşimi
            tone(1.235f, 0.07f, 95f, 55f, 0.20f, 40f)                           // küçük geri tepme
            band(1.24f, 0.03f, 0.10f, 1500f, 7000f, 0f, 130f, 56)
        }.toPcm(0.95f)
        // Kasa tuş takımı hata: iki kısa alçak vızıltı + kilit rölesi geri tepmesi
        Sfx.LOCK_ERROR -> Track(0.6f).apply {
            for (st in listOf(0f, 0.22f)) {
                tone(st, 0.16f, 150f, 150f, 0.9f, 3f); tone(st, 0.16f, 300f, 300f, 0.45f, 3f); tone(st, 0.16f, 450f, 450f, 0.25f, 3f)
            }
            noise(0.46f, 0.005f, 0.9f, 450f, 26, true)
            tone(0.46f, 0.08f, 140f, 90f, 0.8f, 40f)
        }.toPcm(0.8f)
        // Erişim onayı: elektronik kilit solenoidi tek bir kuru "tak" ile çeker (melodi/bip yok)
        Sfx.BIO_OK -> Track(0.16f).apply {
            snap(0f, 0.75f, 0.7f, 1.0f, 61)
            tone(0.002f, 0.05f, 120f, 80f, 0.5f, 60f)
        }.toPcm(0.7f)
        Sfx.BIO_FAIL -> Track(0.4f).apply {
            tone(0f, 0.14f, 392f, 392f, 0.8f, 9f)
            tone(0.17f, 0.2f, 247f, 247f, 0.8f, 7f)
        }.toPcm(0.6f)
        Sfx.PIN_BEEP -> Track(0.09f).apply {
            tone(0f, 0.06f, 1900f, 1900f, 0.7f, 30f)
            noise(0f, 0.003f, 0.6f, 700f, 27, true)
        }.toPcm(0.5f)
        Sfx.KNOB_DETENT -> Track(0.07f).apply {
            noise(0f, 0.003f, 1.0f, 800f, 31, true)
            tone(0f, 0.02f, 900f, 520f, 0.8f, 130f)             // dişli "tık"
            tone(0.004f, 0.04f, 180f, 110f, 0.8f, 70f)          // gövde
        }.toPcm(0.75f)
        Sfx.BTN_DOWN -> Track(0.1f).apply {
            noise(0f, 0.004f, 1.0f, 700f, 32, true)
            tone(0f, 0.05f, 240f, 120f, 1.0f, 55f)              // tuşun yuvaya inişi
            tone(0f, 0.025f, 1600f, 900f, 0.4f, 160f)
        }.toPcm(0.8f)
        Sfx.BTN_UP -> Track(0.08f).apply {
            noise(0f, 0.003f, 0.8f, 800f, 33, true)
            tone(0f, 0.03f, 420f, 260f, 0.6f, 80f)              // yay geri dönüşü
            tone(0f, 0.015f, 2100f, 1500f, 0.3f, 200f)
        }.toPcm(0.6f)
        Sfx.POST_CLICK -> Track(0.3f).apply {
            noise(0f, 0.003f, 1.0f, 700f, 34, true)
            tone(0f, 0.02f, 1800f, 1300f, 0.7f, 120f)
            tone(0.002f, 0.28f, 1250f, 1180f, 0.45f, 16f)       // krom direğin tınlaması
            tone(0.002f, 0.2f, 2480f, 2400f, 0.18f, 22f)
        }.toPcm(0.7f)
        Sfx.BALL_ROLL -> Track(0.09f).apply {
            noise(0f, 0.08f, 0.5f, 40f, 35, false)               // yuvarlanan top sürtünmesi
            tone(0f, 0.07f, 95f, 70f, 0.5f, 30f)
        }.toPcm(0.45f)
        Sfx.LIGHT_UP -> Track(0.3f).apply {
            noise(0f, 0.003f, 0.8f, 800f, 36, true)
            tone(0.01f, 0.22f, 520f, 1040f, 0.55f, 9f)          // yükselen balast / LED sürücü tonu
            tone(0.01f, 0.22f, 1040f, 2080f, 0.2f, 12f)
        }.toPcm(0.55f)
        Sfx.LIGHT_RAINBOW -> Track(0.6f).apply {
            val notes = floatArrayOf(784f, 988f, 1175f, 1568f, 1976f, 2349f)
            for ((i, f) in notes.withIndex()) tone(i * 0.07f, 0.16f, f, f, 0.5f, 14f)
            noise(0f, 0.004f, 0.7f, 700f, 37, true)
        }.toPcm(0.55f)
        Sfx.THEME_SWAP -> Track(0.35f).apply {
            noise(0f, 0.004f, 0.8f, 700f, 38, true)
            tone(0f, 0.28f, 300f, 1500f, 0.35f, 7f)
            tone(0.02f, 0.25f, 600f, 3000f, 0.15f, 9f)
            tone(0.16f, 0.1f, 1760f, 1760f, 0.4f, 25f)
        }.toPcm(0.55f)
        Sfx.BEEP -> Track(0.12f).apply { tone(0f, 0.08f, 1000f, 1000f, 0.8f, 14f) }.toPcm(0.5f)
    }

    fun toWav(pcm: ShortArray): ByteArray {
        val dataLen = pcm.size * 2
        val buf = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray()).putInt(36 + dataLen).put("WAVE".toByteArray())
        buf.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
        buf.put("data".toByteArray()).putInt(dataLen)
        pcm.forEach { buf.putShort(it) }
        return ByteArrayOutputStream().apply { write(buf.array()) }.toByteArray()
    }
}
