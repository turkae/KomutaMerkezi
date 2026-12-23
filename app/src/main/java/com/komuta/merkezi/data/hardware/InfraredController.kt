package com.komuta.merkezi.data.hardware

import android.content.Context
import android.hardware.ConsumerIrManager
import com.komuta.merkezi.data.log.LogBus

data class IrPreset(
    val name: String,
    val address: Int,
    val command: Int,
    /** Flipper üzerinden gönderimde kullanılan protokol ve değerler. */
    val protocol: String = "NEC",
    val flipperAddress: Int = address,
    val flipperCommand: Int = command,
)

/** Android ConsumerIrManager ile gerçek NEC kızılötesi sinyali gönderir. */
class InfraredController(context: Context, private val log: LogBus) {
    private val manager = context.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager

    val available: Boolean get() = manager?.hasIrEmitter() == true

    val presets = listOf(
        IrPreset("TV Güç (Samsung)", 0x07, 0x02, "Samsung32"),
        IrPreset("TV Güç (LG)", 0x04, 0x08),
        IrPreset("Ses +  (LG)", 0x04, 0x02),
        IrPreset("Ses -  (LG)", 0x04, 0x03),
        IrPreset("TV Güç (Sony)", 0x10, 0x15, "SIRC", 0x01, 0x15),
    )

    /**
     * "Toplu TV Kapat": yaygın marka güç açma/kapama NEC kodlarını sırayla gönderir (klasik "evrensel kapatıcı"
     * anahtarlık cihazlarıyla aynı mantık — yalnızca IR güç tuşu, ağ/veri erişimi yok). Kodlar yaygın NEC
     * adres/komut çiftleridir; marka/modele göre çalışmayabilir, bu normaldir.
     */
    val universalPower = listOf(
        IrPreset("Samsung", 0x07, 0x02, "Samsung32"),
        IrPreset("LG", 0x04, 0x08),
        IrPreset("Sony", 0x10, 0x15, "SIRC", 0x01, 0x15),
        IrPreset("Toshiba", 0x40, 0x12),
        IrPreset("Sharp", 0x5A, 0x3D),
        IrPreset("Panasonic", 0x40, 0x0C),
        IrPreset("Philips", 0x00, 0x0C),
        IrPreset("JVC", 0x03, 0x0C),
        IrPreset("Hitachi", 0x01, 0x13),
        IrPreset("Vestel / Beko (genel)", 0x07, 0x00),
        IrPreset("Grundig / Arçelik (genel)", 0x7C, 0x19),
        IrPreset("Philco / Daewoo (genel)", 0x02, 0x00),
    )

    /** NEC protokolü: 9ms başlık + 4.5ms boşluk, 32 bit (adres, ~adres, komut, ~komut; LSB önce). */
    fun necPattern(address: Int, command: Int): IntArray {
        val pattern = ArrayList<Int>()
        pattern += 9000
        pattern += 4500
        val word = (address and 0xFF) or ((address.inv() and 0xFF) shl 8) or
            ((command and 0xFF) shl 16) or ((command.inv() and 0xFF) shl 24)
        for (bit in 0 until 32) {
            pattern += 560
            pattern += if ((word shr bit) and 1 == 1) 1690 else 560
        }
        pattern += 560
        return pattern.toIntArray()
    }

    /** Ham sinyali (mark/space, µs) telefonun vericisinden gönderir; klima protokolleri için. */
    fun sendRaw(timings: IntArray, frequency: Int = 38_000): Result<Unit> {
        val m = manager ?: return Result.failure(IllegalStateException("IR servisi yok"))
        if (!m.hasIrEmitter()) return Result.failure(IllegalStateException("Cihazda IR vericisi yok"))
        return try {
            m.transmit(frequency, timings)
            log.ok("IR", "Ham sinyal gönderildi (${timings.size} darbe)")
            Result.success(Unit)
        } catch (e: Exception) {
            log.error("IR", "Gönderim hatası: ${e.message}")
            Result.failure(e)
        }
    }

    fun sendNec(address: Int, command: Int): Result<Unit> {
        val m = manager ?: return Result.failure(IllegalStateException("IR servisi yok"))
        if (!m.hasIrEmitter()) return Result.failure(IllegalStateException("Cihazda IR vericisi yok"))
        return try {
            m.transmit(38000, necPattern(address, command))
            log.ok("IR", "NEC gönderildi adres=0x%02X komut=0x%02X".format(address, command))
            Result.success(Unit)
        } catch (e: Exception) {
            log.error("IR", "Gönderim hatası: ${e.message}")
            Result.failure(e)
        }
    }
}
