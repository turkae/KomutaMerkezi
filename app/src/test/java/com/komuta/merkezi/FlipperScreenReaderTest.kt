package com.komuta.merkezi

import com.komuta.merkezi.data.flipper.FlipperScreenReader
import com.komuta.merkezi.data.flipper.NavStep
import com.komuta.merkezi.data.flipper.ScreenText
import com.komuta.merkezi.flipper.FlipperRpc
import com.komuta.merkezi.ui.screens.rowBounds
import com.komuta.merkezi.ui.screens.textAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * video_*.bin: gerçek cihazın ekran kaydından alınan kareler.
 * diğerleri: ürün yazılımının u8g2 çizim kodu ve yerleşimiyle üretildi.
 */
class FlipperScreenReaderTest {
    private fun read(name: String): List<ScreenText> {
        val data = javaClass.getResourceAsStream("/flipper/$name.bin")!!.readBytes()
        return FlipperScreenReader.read(FlipperScreenReader.pixels(data, 0))
    }

    private fun List<ScreenText>.sources() = map { it.source }.toSet()

    @Test
    fun gercekCihazAnaMenuKareleriTaninir() {
        for (n in listOf("video_38", "video_40", "video_41")) {
            println("$n: " + read(n).joinToString { "${it.source}→${it.turkish}${if (it.inverted) "*" else ""}" })
        }
        assertTrue(read("video_38").sources().containsAll(listOf("RFID", "Infrared", "NFC", "GPIO", "iButton", "Bad KB")))
        assertTrue(read("video_40").sources().containsAll(listOf("iButton", "Bad KB", "U2F", "MNTM", "Settings")))
        // Bu karedeki "SubGHz"de video sıkıştırmasından bir fazla piksel var; birebir eşleşme onu bilerek atlar
        assertTrue(read("video_41").sources().containsAll(listOf("Apps", "RFID", "Infrared", "NFC", "GPIO")))
        for (n in listOf("video_38", "video_40", "video_41")) {
            assertTrue("$n seçili yok", FlipperScreenReader.selected(read(n)) != null)
        }
    }

    @Test
    fun altMenuVeSeciliSatirTaninir() {
        val items = listOf("Read", "Read RAW", "Saved", "Add Manually")
        for ((i, label) in items.withIndex()) {
            val texts = read("subghz_$i")
            assertEquals(items, texts.map { it.source })
            assertEquals(label, FlipperScreenReader.selected(texts)?.source)
            assertTrue(texts.all { it.buttonKey == null })
        }
    }

    @Test
    fun baslikSecilemez() {
        val texts = read("settings")
        assertEquals(listOf("Settings", "Storage", "Power", "Desktop"), texts.map { it.source })
        assertTrue(FlipperScreenReader.isHeader(texts[0]))
        assertEquals("Power", FlipperScreenReader.selected(texts)?.source)
    }

    @Test
    fun altDugmelerKendiTusunaBaglanir() {
        val texts = read("buttons")
        assertEquals(FlipperRpc.InputKey.LEFT, texts.single { it.source == "Back" }.buttonKey)
        assertEquals(FlipperRpc.InputKey.RIGHT, texts.single { it.source == "Delete" }.buttonKey)
        assertNull(texts.single { it.source == "Delete?" }.buttonKey)
        assertNull(FlipperScreenReader.selected(texts))
    }

    @Test
    fun dokunulanSatiraAdimAdimGidilir() {
        assertEquals(NavStep.Press(FlipperRpc.InputKey.DOWN), FlipperScreenReader.nextStep(read("subghz_0"), "Saved"))
        assertEquals(NavStep.Press(FlipperRpc.InputKey.UP), FlipperScreenReader.nextStep(read("subghz_3"), "Read RAW"))
        assertEquals(NavStep.Confirm, FlipperScreenReader.nextStep(read("subghz_2"), "Saved"))
        // Listede görünmeyen hedef: aşağı kaydırılır
        assertEquals(NavStep.Press(FlipperRpc.InputKey.DOWN), FlipperScreenReader.nextStep(read("subghz_2"), "Info"))
        assertEquals(NavStep.Lost, FlipperScreenReader.nextStep(read("buttons"), "Saved"))
    }

    @Test
    fun dokunusSatiriBulur() {
        val menu = read("subghz_0")
        // Liste satırında yazının sağındaki boşluk da o satırı seçer
        assertEquals("Saved", textAt(menu, 100f, 40f)?.source)
        assertEquals("Read", textAt(menu, 8f, 8f)?.source)
        val buttons = read("buttons")
        assertEquals("Back", textAt(buttons, 10f, 58f)?.source)
        assertEquals("Delete", textAt(buttons, 115f, 58f)?.source)
        assertNull(textAt(buttons, 64f, 58f))
        assertNull(textAt(buttons, 64f, 38f))
    }

    @Test
    fun solakKipteEkranCevrilerekOkunur() {
        val data = javaClass.getResourceAsStream("/flipper/subghz_1.bin")!!.readBytes()
        val flipped = ByteArray(1024)
        for (y in 0 until 64) for (x in 0 until 128) {
            if ((data[(y / 8) * 128 + x].toInt() shr (y % 8)) and 1 == 1) {
                val fx = 127 - x
                val fy = 63 - y
                flipped[(fy / 8) * 128 + fx] = (flipped[(fy / 8) * 128 + fx].toInt() or (1 shl (fy % 8))).toByte()
            }
        }
        val texts = FlipperScreenReader.read(FlipperScreenReader.pixels(flipped, 1))
        assertEquals("Read RAW", FlipperScreenReader.selected(texts)?.source)
    }

    @Test
    fun sikSatirliMenudeCeviriKutulariUstUsteBinmez() {
        // Normal aralıkta (ör. ana menü, ~13px) doğal kutular zaten çakışmaz: hiç kısıtlama olmaz
        assertEquals(3 to 14, rowBounds(12, listOf(12, 25)))
        assertEquals(16 to 27, rowBounds(25, listOf(12, 25)))
        // GPIO gibi sık satırlı bir menüde (~10px aralık) çakışan bölge ikiye bölünür, kutular asla kesişmez
        val gpio = listOf(10, 20, 30, 40)
        val bounds = gpio.map { rowBounds(it, gpio) }
        assertEquals(listOf(1 to 11, 12 to 21, 22 to 31, 32 to 42), bounds)
        for (i in 0 until bounds.size - 1) assertTrue(bounds[i]!!.second <= bounds[i + 1]!!.first)
        // Her iki komşu da aşırı yakınsa güvenli alan kalmaz: o satır çevrilmez (null), İngilizcesi kalır
        assertNull(rowBounds(10, listOf(9, 10, 11)))
    }

    @Test
    fun bosEkrandaYaziUydurulmaz() {
        assertTrue(FlipperScreenReader.read(BooleanArray(128 * 64)).isEmpty())
        assertTrue(FlipperScreenReader.read(BooleanArray(128 * 64) { true }).isEmpty())
        val random = java.util.Random(7)
        repeat(20) { assertTrue(FlipperScreenReader.read(BooleanArray(128 * 64) { random.nextBoolean() }).isEmpty()) }
    }
}
