package com.komuta.merkezi.data.hardware

/** Vericiye verilecek dalga: taşıyıcı (Hz) ve mark/space süreleri (µs, ilk değer mark). */
class IrWave(val carrier: Int, val timings: IntArray)

/**
 * Flipper'ın "parsed" protokollerini telefonun vericisi için dalgaya çevirir. Süreler ve bit dizilimi resmi
 * firmware'in `lib/infrared` kodlayıcılarıyla aynıdır; adres/komut değerleri `.ir` dosyasındakiyle birebirdir.
 */
object IrEncoder {
    /** [toggle]: RC5/RC6'da her yeni basışta değişen bit. Bilinmeyen protokolde null. */
    fun encode(protocol: String, address: Int, command: Int, toggle: Boolean = false): IrWave? = when (protocol) {
        "NEC" -> nec(byteArrayOf(address.b(0), address.inv().b(0), command.b(0), command.inv().b(0)))
        "NECext" -> nec(byteArrayOf(address.b(0), address.b(1), command.b(0), command.b(1)))
        "Samsung32" -> IrWave(38_000, pdwm(4500, 4500, byteArrayOf(address.b(0), address.b(0), command.b(0), command.inv().b(0)), 550, 550, 1650))
        "Kaseikyo" -> kaseikyo(address, command)
        "SIRC" -> sirc((command and 0x7F) or ((address and 0x1F) shl 7), 12)
        "SIRC15" -> sirc((command and 0x7F) or ((address and 0xFF) shl 7), 15)
        "SIRC20" -> sirc((command and 0x7F) or ((address and 0x1FFF) shl 7), 20)
        "RC5" -> rc5(address, command, toggle)
        "RC6" -> rc6(address, command, toggle)
        else -> null
    }

    private fun Int.b(index: Int): Byte = (this ushr (index * 8)).toByte()

    private fun nec(data: ByteArray) = IrWave(38_000, pdwm(9000, 4500, data, 560, 560, 1690))

    /** Darbe mesafesi kodlaması (LSB önce): sabit mark, bit değerine göre boşluk, sonda durdurma mark'ı. */
    private fun pdwm(headMark: Int, headSpace: Int, data: ByteArray, mark: Int, zero: Int, one: Int): IntArray {
        val out = ArrayList<Int>()
        out += headMark
        out += headSpace
        for (byte in data) for (bit in 0 until 8) {
            out += mark
            out += if ((byte.toInt() ushr bit) and 1 == 1) one else zero
        }
        out += mark
        return out.toIntArray()
    }

    private fun kaseikyo(address: Int, command: Int): IrWave {
        val id = (address ushr 24) and 3
        val vendor = (address ushr 8) and 0xFFFF
        val genre1 = (address ushr 4) and 0xF
        val genre2 = address and 0xF
        val low = vendor and 0xFF
        val high = vendor ushr 8
        var parity = low xor high
        parity = (parity and 0xF) xor (parity ushr 4)
        val d2 = (parity and 0xF) or (genre1 shl 4)
        val d3 = genre2 or ((command and 0xF) shl 4)
        val d4 = (id shl 6) or ((command ushr 4) and 0x3F)
        val data = intArrayOf(low, high, d2, d3, d4, d2 xor d3 xor d4)
        val unit = 432
        return IrWave(38_000, pdwm(8 * unit, 4 * unit, ByteArray(6) { data[it].toByte() }, unit, unit, 3 * unit))
    }

    /** Sony SIRC: darbe genişliği kodlaması; alıcı en az 3 çerçeve (45 ms aralıkla) bekler. */
    private fun sirc(data: Int, bits: Int): IrWave {
        val frame = ArrayList<Int>()
        frame += 2400
        frame += 600
        for (bit in 0 until bits) {
            frame += if ((data ushr bit) and 1 == 1) 1200 else 600
            if (bit < bits - 1) frame += 600
        }
        val gap = 45_000 - frame.sum()
        val out = ArrayList<Int>()
        repeat(3) { n ->
            if (n > 0) out += gap
            out += frame
        }
        return IrWave(40_000, out.toIntArray())
    }

    /** RC5: iki başlangıç biti, toggle, 5 adres, 6 komut (MSB önce); 1 = boşluk→mark. */
    private fun rc5(address: Int, command: Int, toggle: Boolean): IrWave {
        val halves = ArrayList<Pair<Boolean, Int>>()
        fun bit(one: Boolean) {
            halves += !one to 888
            halves += one to 888
        }
        bit(true)
        bit(command and 0x40 == 0) // RC5X: ikinci başlangıç biti komutun 7. bitinin tersidir
        bit(toggle)
        for (i in 4 downTo 0) bit((address ushr i) and 1 == 1)
        for (i in 5 downTo 0) bit((command ushr i) and 1 == 1)
        return IrWave(36_000, merge(halves))
    }

    /** RC6 mod 0: başlık, başlangıç biti, 3 mod biti, çift genişlikli toggle, 8 adres, 8 komut; 1 = mark→boşluk. */
    private fun rc6(address: Int, command: Int, toggle: Boolean): IrWave {
        val halves = arrayListOf(true to 2666, false to 889)
        fun bit(one: Boolean, half: Int = 444) {
            halves += one to half
            halves += !one to half
        }
        bit(true)
        repeat(3) { bit(false) }
        bit(toggle, 888)
        for (i in 7 downTo 0) bit((address ushr i) and 1 == 1)
        for (i in 7 downTo 0) bit((command ushr i) and 1 == 1)
        return IrWave(36_000, merge(halves))
    }

    /** Aynı seviyedeki komşu yarımları birleştirir; baştaki ve sondaki boşluk dalgaya girmez. */
    private fun merge(halves: List<Pair<Boolean, Int>>): IntArray {
        val out = ArrayList<Int>()
        var last = false
        for ((mark, us) in halves) {
            if (out.isEmpty() && !mark) continue
            if (out.isNotEmpty() && mark == last) out[out.lastIndex] += us else out += us
            last = mark
        }
        if (out.size % 2 == 0) out.removeAt(out.lastIndex)
        return out.toIntArray()
    }
}
