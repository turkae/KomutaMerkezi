package com.komuta.merkezi

import com.komuta.merkezi.data.hardware.IrEncoder
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Kodlayıcı çıktısı, resmi Flipper firmware'indeki kızılötesi birim testlerinin ölçülmüş ham çerçeveleriyle
 * karşılaştırılır (applications/debug/unit_tests/resources/unit_tests/infrared, ilk çözümlenen ileti).
 */
class IrEncoderTest {
    private class Vector(val protocol: String, val address: Int, val command: Int, val captured: String)

    private val vectors = listOf(
        Vector("NEC", 0x0, 0x0, "9071,4445,601,497,578,500,604,501,603,502,581,496,615,498,606,499,584,493,610,1630,576,1640,601,1615,605,1638,581,1634,606,1610,610,1633,577,1639,601,504,580,498,604,501,603,500,582,496,607,498,606,499,585,485,610,1633,576,1640,596,1615,605,1638,582,1634,605,1610,609,1634,586,1630,600"),
        Vector("NECext", 0x7984, 0xED12, "8967,4463,587,527,590,524,584,1647,590,524,583,531,586,527,590,524,583,1646,589,1640,586,527,590,524,583,1647,590,1640,587,1644,582,1647,589,524,583,531,586,1644,593,521,586,527,589,1641,586,528,589,525,592,521,585,1644,592,522,585,1645,592,1638,589,524,592,1637,588,1641,585,1645,592"),
        Vector("Samsung32", 0xE, 0xC, "4513,4483,565,530,586,1670,563,1664,588,1666,566,530,586,535,560,535,591,531,565,531,585,1669,563,1666,587,1640,593,531,566,530,587,536,559,562,564,531,585,537,558,1670,562,1665,587,534,561,534,592,530,566,529,587,1668,564,1664,589,533,563,533,594,1661,560,1667,565,1661,591,1664,558"),
        Vector("SIRC", 0x10, 0x15, "2420,608,1194,608,596,604,1198,603,591,610,1192,609,596,605,599,601,593,607,597,604,590,610,594,606,1196"),
        Vector("RC5", 0x13, 0x10, "888,888,1776,1776,1776,888,888,1776,888,888,1776,1776,1776,888,888,888,888,888,888"),
        Vector("RC6", 0x94, 0xA0, "2666,889,444,888,444,444,444,444,444,888,1332,888,444,444,888,888,888,888,444,444,888,888,888,888,444,444,444,444,444,444,444,444,444"),
        Vector("Kaseikyo", 0x325441, 0x1B, "3363,1685,407,436,411,432,415,1240,434,410,437,1245,439,404,433,1249,435,408,439,431,406,1249,435,435,412,405,442,1241,433,1249,435,408,439,405,442,428,409,434,413,430,407,411,436,433,414,429,408,1248,436,407,440,1243,441,428,409,434,413,431,406,1249,435,1248,436,406,441,1242,442,1240,434,409,438,431,416,428,409,408,439,430,407,411,436,407,440,429,408,436,411,432,415,402,435,1247,437,1245,439,1243,441,1238,436"),
    )

    @Test
    fun parsedProtokollerResmiKayitlarlaOrtusur() {
        for (v in vectors) {
            val expected = v.captured.split(',').map { it.toInt() }
            val wave = IrEncoder.encode(v.protocol, v.address, v.command)!!
            // SIRC üç kez yinelenir; karşılaştırma ilk çerçeveyledir
            val actual = if (v.protocol == "SIRC") wave.timings.take(expected.size) else wave.timings.toList()
            assertEquals("${v.protocol}: darbe sayısı", expected.size, actual.size)
            expected.zip(actual).forEachIndexed { i, (e, a) ->
                assertTrue("${v.protocol}: $i. süre $a, kayıtta $e", abs(e - a) <= maxOf(150, e / 6))
            }
        }
    }

    @Test
    fun sircUcCerceveGonderirVeBilinmeyenProtokolReddedilir() {
        val wave = IrEncoder.encode("SIRC", 0x01, 0x15)!!
        assertEquals(40_000, wave.carrier)
        assertEquals(3 * 25 + 2, wave.timings.size)
        assertEquals(45_000, wave.timings.take(26).sum())
        assertNull(IrEncoder.encode("Bilinmeyen", 0, 0))
    }
}
