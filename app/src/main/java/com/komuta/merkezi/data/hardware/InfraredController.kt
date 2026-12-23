package com.komuta.merkezi.data.hardware

import android.content.Context
import android.hardware.ConsumerIrManager
import com.komuta.merkezi.data.log.LogBus

/** Flipper `.ir` "parsed" sinyaliyle aynı alanlar: telefon da Flipper da bu üç değerden gönderir. */
data class IrPreset(
    val name: String,
    val address: Int,
    val command: Int,
    val protocol: String = "NEC",
)

/** Android ConsumerIrManager ile gerçek kızılötesi sinyali gönderir. */
class InfraredController(context: Context, private val log: LogBus) {
    private val manager = context.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager

    val available: Boolean get() = manager?.hasIrEmitter() == true

    val presets = listOf(
        IrPreset("TV Güç (Samsung)", 0x07, 0x02, "Samsung32"),
        IrPreset("TV Güç (LG)", 0x04, 0x08),
        IrPreset("Ses +  (LG)", 0x04, 0x02),
        IrPreset("Ses -  (LG)", 0x04, 0x03),
        IrPreset("TV Güç (Sony)", 0x01, 0x15, "SIRC"),
    )

    /**
     * "Toplu TV Kapat": yaygın marka güç kodlarını sırayla gönderir (yalnız IR güç tuşu). Kodlar resmi Flipper
     * evrensel TV kütüphanesinde (tv.ir) bulunan değerlerdir; her model aynı kodu kullanmaz.
     */
    val universalPower = listOf(
        IrPreset("Samsung", 0x07, 0x02, "Samsung32"),
        IrPreset("LG", 0x04, 0x08),
        IrPreset("Sony", 0x01, 0x15, "SIRC"),
        IrPreset("Panasonic", 0x00200280, 0x03D0, "Kaseikyo"),
        IrPreset("Philips (RC6)", 0x00, 0x0C, "RC6"),
        IrPreset("Philips (RC5)", 0x00, 0x0C, "RC5"),
        IrPreset("Toshiba", 0x40, 0x12),
        IrPreset("TCL / Roku", 0xC7EA, 0xE817, "NECext"),
        IrPreset("Hisense", 0xBF00, 0xF20D, "NECext"),
    )

    private var toggle = false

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

    fun sendNec(address: Int, command: Int): Result<Unit> = send("NEC", address, command)

    /** Parsed sinyali kendi protokolüyle kodlayıp telefonun vericisinden gönderir. */
    fun send(protocol: String, address: Int, command: Int): Result<Unit> {
        val m = manager ?: return Result.failure(IllegalStateException("IR servisi yok"))
        if (!m.hasIrEmitter()) return Result.failure(IllegalStateException("Cihazda IR vericisi yok"))
        val wave = IrEncoder.encode(protocol, address, command, toggle)
            ?: return Result.failure(IllegalArgumentException("Desteklenmeyen protokol: $protocol"))
        toggle = !toggle
        return try {
            m.transmit(wave.carrier, wave.timings)
            log.ok("IR", "$protocol gönderildi adres=0x%02X komut=0x%02X".format(address, command))
            Result.success(Unit)
        } catch (e: Exception) {
            log.error("IR", "Gönderim hatası: ${e.message}")
            Result.failure(e)
        }
    }
}
