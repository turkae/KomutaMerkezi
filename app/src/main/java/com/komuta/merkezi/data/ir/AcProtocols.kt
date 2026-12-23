package com.komuta.merkezi.data.ir

/*
 * Klima kumanda protokolleri. Bit düzeni, zamanlamalar ve sağlama toplamları IRremoteESP8266
 * (github.com/crankyoldgit/IRremoteESP8266, ir_Coolix / ir_Gree / ir_Kelvinator / ir_Vestel) kaynağına göre
 * yeniden yazıldı; birim testleri o projenin test vektörleriyle karşılaştırır. Gerçek klimada denenmedi.
 */

enum class AcMode(val label: String) { Cool("Soğutma"), Heat("Isıtma"), Dry("Nem alma"), Fan("Fan"), Auto("Otomatik") }

enum class AcFan(val label: String) { Auto("Otomatik"), Low("Düşük"), Medium("Orta"), High("Yüksek") }

data class AcState(
    val power: Boolean = true,
    val mode: AcMode = AcMode.Cool,
    val temp: Int = 24,
    val fan: AcFan = AcFan.Auto,
    val swing: Boolean = false,
)

enum class AcProtocol(val label: String, val brands: String, val minTemp: Int, val maxTemp: Int, val swingIsToggle: Boolean) {
    Coolix("Coolix", "Beko, Midea", 17, 30, true),
    Gree("Gree", "Gree, Amana, Cooper&Hunter, Green", 16, 30, false),
    Vestel("Vestel", "Vestel", 18, 30, false),
    ;

    fun clampTemp(t: Int) = t.coerceIn(minTemp, maxTemp)

    /** Gönderilecek ham sinyal (mark/space, µs; 38 kHz). */
    fun encode(state: AcState): IntArray = when (this) {
        Coolix -> CoolixAc.timings(CoolixAc.code(state))
        Gree -> GreeAc.timings(GreeAc.bytes(state))
        Vestel -> VestelAc.timings(VestelAc.code(state))
    }

    /** Salınımın durum değil "aç/kapa" komutu olduğu protokollerde ayrı gönderilen sinyal. */
    fun swingToggle(): IntArray? = if (this == Coolix) CoolixAc.timings(CoolixAc.SWING) else null
}

private class Pulses {
    private val list = ArrayList<Int>(256)
    fun pair(mark: Int, space: Int) { list += mark; list += space }
    /** [bits] bit, en düşük bit önce. */
    fun lsb(value: Long, bits: Int, mark: Int, one: Int, zero: Int) {
        for (i in 0 until bits) pair(mark, if ((value ushr i) and 1L == 1L) one else zero)
    }
    fun msb(value: Int, bits: Int, mark: Int, one: Int, zero: Int) {
        for (i in bits - 1 downTo 0) pair(mark, if ((value ushr i) and 1 == 1) one else zero)
    }
    /** Sondaki boşluk atılır: sinyal mark ile biter. */
    fun build(): IntArray = list.dropLast(1).toIntArray()
}

/** 24 bit; her bayt önce düz sonra tersi, MSB önce; mesaj iki kez. */
object CoolixAc {
    const val OFF = 0xB27BE0
    const val SWING = 0xB26BE0
    private val TEMP = intArrayOf(0x0, 0x1, 0x3, 0x2, 0x6, 0x7, 0x5, 0x4, 0xC, 0xD, 0x9, 0x8, 0xA, 0xB) // 17..30 °C
    private const val FAN_TEMP_CODE = 0xE

    fun code(s: AcState): Int {
        if (!s.power) return OFF
        val mode = when (s.mode) { AcMode.Cool -> 0; AcMode.Dry, AcMode.Fan -> 1; AcMode.Auto -> 2; AcMode.Heat -> 3 }
        val temp = if (s.mode == AcMode.Fan) FAN_TEMP_CODE else TEMP[AcProtocol.Coolix.clampTemp(s.temp) - 17]
        // Otomatik ve nem almada fan seçilemez (kaynakta "Auto0")
        val fan = if (s.mode == AcMode.Auto || s.mode == AcMode.Dry) 0 else when (s.fan) {
            AcFan.Auto -> 5; AcFan.Low -> 4; AcFan.Medium -> 2; AcFan.High -> 1
        }
        return 0xB20000 or (fan shl 13) or (0x1F shl 8) or (temp shl 4) or (mode shl 2)
    }

    fun timings(code: Int): IntArray {
        val p = Pulses()
        repeat(2) {
            p.pair(4692, 4416)
            for (shift in intArrayOf(16, 8, 0)) {
                val byte = (code ushr shift) and 0xFF
                p.msb(byte, 8, 552, 1656, 552)
                p.msb(byte xor 0xFF, 8, 552, 1656, 552)
            }
            p.pair(552, 5244)
        }
        return p.build()
    }
}

/** 8 bayt, iki blok; bloklar arasında 3 bitlik ara (010). YAW1F modeli. */
object GreeAc {
    fun bytes(s: AcState): IntArray {
        val mode = when (s.mode) { AcMode.Auto -> 0; AcMode.Cool -> 1; AcMode.Dry -> 2; AcMode.Fan -> 3; AcMode.Heat -> 4 }
        // Kaynaktaki kurallar: otomatik mod 25 °C'ye, nem alma fan 1'e kilitlenir
        val temp = if (s.mode == AcMode.Auto) 25 else AcProtocol.Gree.clampTemp(s.temp)
        val fan = if (s.mode == AcMode.Dry) 1 else when (s.fan) { AcFan.Auto -> 0; AcFan.Low -> 1; AcFan.Medium -> 2; AcFan.High -> 3 }
        val b = IntArray(8)
        b[0] = mode or (if (s.power) 0x08 else 0) or (fan shl 4) or (if (s.swing) 0x40 else 0)
        b[1] = temp - 16
        b[2] = 0x20 or (if (s.power) 0x40 else 0) // ışık + model biti
        b[3] = 0x50
        b[4] = if (s.swing) 1 else 0
        b[5] = 0x20
        b[7] = checksum(b) shl 4
        return b
    }

    /** Kelvinator blok sağlaması: ilk 4 baytın alt, sonraki 3 baytın üst yarıları + 10. */
    fun checksum(b: IntArray): Int {
        var sum = 10
        for (i in 0 until 4) sum += b[i] and 0x0F
        for (i in 4 until 7) sum += b[i] ushr 4
        return sum and 0x0F
    }

    fun timings(b: IntArray): IntArray {
        val p = Pulses()
        p.pair(9000, 4500)
        for (i in 0 until 4) p.lsb(b[i].toLong(), 8, 620, 1600, 540)
        p.lsb(0b010, 3, 620, 1600, 540)
        p.pair(620, 19980)
        for (i in 4 until 8) p.lsb(b[i].toLong(), 8, 620, 1600, 540)
        p.pair(620, 19980)
        return p.build()
    }
}

/** 56 bit, LSB önce. Sağlama: bit 20..63'teki 1 sayısına göre. */
object VestelAc {
    private const val DEFAULT = 0x0F00D9001FEF201L

    fun code(s: AcState): Long {
        var v = DEFAULT
        fun set(shift: Int, width: Int, value: Int) {
            val mask = ((1L shl width) - 1) shl shift
            v = (v and mask.inv()) or ((value.toLong() shl shift) and mask)
        }
        val mode = when (s.mode) { AcMode.Auto -> 0; AcMode.Cool -> 1; AcMode.Dry -> 2; AcMode.Fan -> 3; AcMode.Heat -> 4 }
        val fan = when (s.fan) { AcFan.Auto -> 1; AcFan.Low -> 5; AcFan.Medium -> 9; AcFan.High -> 0xB }
        set(20, 4, if (s.swing) 0xA else 0xF)
        set(36, 4, AcProtocol.Vestel.clampTemp(s.temp) - 16)
        set(40, 4, fan)
        set(44, 3, mode)
        set(52, 2, if (s.power) 3 else 0)
        set(12, 8, checksum(v))
        return v
    }

    fun checksum(state: Long): Int = (0xFF - (java.lang.Long.bitCount(state ushr 20) + 2)) and 0xFF

    fun timings(code: Long): IntArray {
        val p = Pulses()
        p.pair(3110, 9066)
        p.lsb(code, 56, 520, 1535, 480)
        p.pair(520, 100_000)
        return p.build()
    }
}
