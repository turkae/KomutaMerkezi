package com.komuta.merkezi

import com.komuta.merkezi.data.ir.AcFan
import com.komuta.merkezi.data.ir.AcMode
import com.komuta.merkezi.data.ir.AcProtocol
import com.komuta.merkezi.data.ir.AcState
import com.komuta.merkezi.data.ir.CoolixAc
import com.komuta.merkezi.data.ir.GreeAc
import com.komuta.merkezi.data.ir.IrDeviceType
import com.komuta.merkezi.data.ir.IrFile
import com.komuta.merkezi.data.ir.IrFunction
import com.komuta.merkezi.data.ir.VestelAc
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** IR dosya biçimi ve klima kodlayıcıları. Beklenen klima değerleri IRremoteESP8266 birim testlerindendir. */
class IrDataTest {
    private val library = """
        Filetype: IR library file
        Version: 1
        #
        name: Power
        type: parsed
        protocol: SIRC
        address: 01 00 00 00
        command: 15 00 00 00
        #
        # açıklama satırı
        name: Vol_up
        type: raw
        frequency: 38000
        duty_cycle: 0.330000
        data: 9024 4512 564
    """.trimIndent().replace("\n", "\r\n")

    @Test
    fun evrenselKutuphaneAyristirilir() {
        val s = IrFile.parse(library)
        assertEquals(listOf("Power", "Vol_up"), s.map { it.name })
        assertEquals("type: parsed\nprotocol: SIRC\naddress: 01 00 00 00\ncommand: 15 00 00 00\n", s[0].body)
        assertTrue(s[1].body.startsWith("type: raw\n") && s[1].body.endsWith("data: 9024 4512 564\n"))
    }

    @Test
    fun kumandaDosyasiYenidenAdlandirilipUretilirVeGeriOkunur() {
        val s = IrFile.parse(library)
        val text = IrFile.build(s) { i, _ -> "S$i" }
        assertTrue(text.startsWith("Filetype: IR signals file\nVersion: 1\n#\nname: S0\n"))
        assertEquals(s.map { it.body }, IrFile.parse(text).map { it.body })
        assertEquals(listOf("S0", "S1"), IrFile.parse(text).map { it.name })
    }

    @Test
    fun hamSinyalMarkIleBiter() {
        assertTrue(IrFile.raw("AC", intArrayOf(1, 2, 3, 4)).body.endsWith("data: 1 2 3\n"))
    }

    @Test
    fun anahtarlarGeriCozulur() {
        assertEquals(IrDeviceType.Tv to IrFunction.Mute, IrDeviceType.parseKey(IrDeviceType.Tv.key(IrFunction.Mute)))
        assertNull(IrDeviceType.parseKey("bozuk"))
    }

    private fun coolix(mode: AcMode, temp: Int, fan: AcFan = AcFan.Auto) = CoolixAc.code(AcState(true, mode, temp, fan))

    @Test
    fun coolixKodlariKaynakVektorleriyleAyni() {
        assertEquals(0xB27BE0, CoolixAc.code(AcState(power = false)))
        assertEquals(0xB21F08, coolix(AcMode.Auto, 17))
        assertEquals(0xB21F18, coolix(AcMode.Auto, 18))
        assertEquals(0xB2BF10, coolix(AcMode.Cool, 18))
        assertEquals(0xB21F14, coolix(AcMode.Dry, 18))
        assertEquals(0xB2BF1C, coolix(AcMode.Heat, 18))
        assertEquals(0xB2BFE4, coolix(AcMode.Fan, 18))
        assertEquals(0xB29FE4, coolix(AcMode.Fan, 18, AcFan.Low))
        assertEquals(0xB25FE4, coolix(AcMode.Fan, 18, AcFan.Medium))
        assertEquals(0xB23FE4, coolix(AcMode.Fan, 18, AcFan.High))
    }

    @Test
    fun coolixDalgaBicimi() {
        val t = AcProtocol.Coolix.encode(AcState())
        // 2 tekrar × (başlık + 48 bit + bitiş) çift; sondaki boşluk atılır
        assertEquals(2 * (1 + 48 + 1) * 2 - 1, t.size)
        assertArrayEquals(intArrayOf(4692, 4416), t.copyOfRange(0, 2))
        // İlk bayt 0xB2 = 1011 0010, MSB önce
        val spaces = (0 until 8).map { t[3 + it * 2] }
        assertEquals(listOf(1656, 552, 1656, 1656, 552, 552, 1656, 552), spaces)
    }

    @Test
    fun greeDurumuGercekYakalamaylaAyni() {
        // IRremoteESP8266 Issue814: YAW1F, soğutma, 23 °C, fan 1, salınım açık
        val on = AcState(true, AcMode.Cool, 23, AcFan.Low, swing = true)
        assertArrayEquals(intArrayOf(0x59, 0x07, 0x60, 0x50, 0x01, 0x20, 0x00, 0xC0), GreeAc.bytes(on))
        assertArrayEquals(intArrayOf(0x51, 0x07, 0x20, 0x50, 0x01, 0x20, 0x00, 0x40), GreeAc.bytes(on.copy(power = false)))
    }

    @Test
    fun greeKurallariVeDalgaBicimi() {
        assertEquals(9, GreeAc.bytes(AcState(mode = AcMode.Auto, temp = 18))[1]) // 25 °C'ye kilit
        assertEquals(1, GreeAc.bytes(AcState(mode = AcMode.Dry, fan = AcFan.High))[0] shr 4 and 3)
        val t = AcProtocol.Gree.encode(AcState())
        assertEquals(2 + 32 * 2 + 3 * 2 + 2 + 32 * 2 + 1, t.size)
        assertArrayEquals(intArrayOf(9000, 4500), t.copyOfRange(0, 2))
        // Blok arası: 010 (LSB önce) ve uzun boşluk
        assertEquals(listOf(540, 1600, 540), listOf(t[67], t[69], t[71]))
        assertEquals(19980, t[73])
    }

    @Test
    fun vestelSaglamasiVeDurumu() {
        assertEquals(0xEF, VestelAc.checksum(0x0F00D9001FEF201L))
        assertEquals(0xF1, VestelAc.checksum(0x00F4410001FF1201L)) // gerçek yakalama
        val code = VestelAc.code(AcState(true, AcMode.Cool, 24, AcFan.Medium, swing = true))
        assertEquals(0x201L, code and 0xFFF)
        assertEquals(24 - 16, (code ushr 36 and 0xF).toInt())
        assertEquals(9, (code ushr 40 and 0xF).toInt())
        assertEquals(1, (code ushr 44 and 0x7).toInt())
        assertEquals(0xA, (code ushr 20 and 0xF).toInt())
        assertEquals(3, (code ushr 52 and 0x3).toInt())
        assertEquals(VestelAc.checksum(code), (code ushr 12 and 0xFF).toInt())
        assertEquals(0, (VestelAc.code(AcState(power = false)) ushr 52 and 0x3).toInt())
        assertEquals(2 + 56 * 2 + 1, AcProtocol.Vestel.encode(AcState()).size)
    }

    @Test
    fun sicaklikProtokolSinirinaCekilir() {
        assertEquals(18, AcProtocol.Vestel.clampTemp(16))
        assertEquals(30, AcProtocol.Coolix.clampTemp(40))
    }
}
