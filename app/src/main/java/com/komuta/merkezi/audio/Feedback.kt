package com.komuta.merkezi.audio

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import com.komuta.merkezi.data.settings.SettingsStore

/** Ses + titreşim geri bildirimini tek noktada toplar. */
class Feedback(
    private val context: Context,
    private val view: View,
    private val sound: SoundEngine,
    private val settings: SettingsStore,
) {
    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION") context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

    /**
     * Titreşim: sistemin "dokunma titreşimi" ayarından bağımsız, doğrudan motor üzerinden; mümkünse cihazın hazır
     * etkileri (TICK/CLICK/HEAVY_CLICK) kullanılır. Eski çağrılar (HapticFeedbackConstants) bu türlere eşlenir.
     */
    private fun haptic(constant: Int) {
        if (!settings.hapticOn.value) return
        val kind = when (constant) {
            HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.CLOCK_TICK -> 0
            HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.REJECT -> 2
            else -> 1
        }
        if (!effect(kind)) { try { view.performHapticFeedback(constant) } catch (_: Exception) {} }
    }

    /** 0 = hafif tık, 1 = tık, 2 = ağır tık. Başarılıysa true. */
    private fun effect(kind: Int): Boolean {
        val v = vibrator ?: return false
        if (!v.hasVibrator()) return false
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                v.vibrate(VibrationEffect.createPredefined(when (kind) { 0 -> VibrationEffect.EFFECT_TICK; 1 -> VibrationEffect.EFFECT_CLICK; else -> VibrationEffect.EFFECT_HEAVY_CLICK }))
            } else if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(VibrationEffect.createOneShot(when (kind) { 0 -> 8L; 1 -> 15L; else -> 26L }, when (kind) { 0 -> 110; 1 -> 180; else -> 255 }))
            } else {
                @Suppress("DEPRECATION") v.vibrate(longArrayOf(0, when (kind) { 0 -> 8L; 1 -> 15L; else -> 26L }), -1)
            }
            true
        } catch (_: Exception) { false }
    }

    fun keyTap() {
        sound.play(Sfx.KEY)
        haptic(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    fun spaceTap() {
        sound.play(Sfx.KEY_SPACE)
        haptic(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    fun dial() {
        sound.play(Sfx.DIAL)
        haptic(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    fun button() {
        sound.play(Sfx.RELAY, 0.7f)
        haptic(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    fun toggle() {
        sound.play(Sfx.TOGGLE)
        haptic(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS)
    }

    fun confirm() {
        sound.play(Sfx.CONFIRM)
        haptic(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
    }

    fun reject() {
        sound.play(Sfx.ERROR)
        haptic(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS)
    }

    fun knobTick() { sound.play(Sfx.KNOB_DETENT); haptic(HapticFeedbackConstants.CLOCK_TICK) }

    fun pressDown() { sound.play(Sfx.BTN_DOWN); haptic(HapticFeedbackConstants.KEYBOARD_TAP) }

    fun pressUp() {
        sound.play(Sfx.BTN_UP)
        haptic(if (Build.VERSION.SDK_INT >= 27) HapticFeedbackConstants.KEYBOARD_RELEASE else HapticFeedbackConstants.VIRTUAL_KEY)
    }

    fun postClick() { sound.play(Sfx.POST_CLICK); haptic(HapticFeedbackConstants.VIRTUAL_KEY) }

    fun ballRoll() { sound.play(Sfx.BALL_ROLL); haptic(HapticFeedbackConstants.CLOCK_TICK) }

    fun lightLevel(rainbow: Boolean) {
        sound.play(if (rainbow) Sfx.LIGHT_RAINBOW else Sfx.LIGHT_UP)
        haptic(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS)
    }

    fun themeSwap() { sound.play(Sfx.THEME_SWAP); haptic(HapticFeedbackConstants.VIRTUAL_KEY) }

    fun radar() = sound.play(Sfx.RADAR, 0.8f)

    fun relay() = sound.play(Sfx.RELAY)

    fun powerUp() {
        sound.play(Sfx.POWER_UP)
        pattern(longArrayOf(0, 40, 60, 25, 50, 90), 160)
    }

    fun powerDown() {
        sound.play(Sfx.POWER_DOWN)
        pattern(longArrayOf(0, 90, 50, 40, 40, 20), 120)
    }

    /** Çift mandal "tak-tık": iki keskin, kısa vuruş (sesle aynı anda). */
    fun latchOpen() {
        sound.play(Sfx.LATCH_OPEN)
        pattern(longArrayOf(0, 11, 80, 12), 255)
    }

    /** Mandal kapanışı: iki ağır "çak". */
    fun latchClose() {
        sound.play(Sfx.LATCH_CLOSE)
        pattern(longArrayOf(0, 55, 24, 28, 25, 30), 255)
    }

    fun powerLatch() {
        sound.play(Sfx.PWR_LATCH)
        pattern(longArrayOf(0, 14, 24, 30), 230)
    }

    fun powerPop() {
        sound.play(Sfx.PWR_POP)
        pattern(longArrayOf(0, 22, 18, 12), 160)
    }

    /** Kapak açılışı: conta bırakır (hafif tık) -> menteşe sürtünmesi (hafif uğultu) -> sınırda "tok" (sesle eşzamanlı, ~1.3 sn). */
    /** Kilit açılışının tamamı tek ses: mandallar -> kapak kalkışı -> "tok". Titreşim sesle eşzamanlı. */
    fun caseUnlock() {
        sound.play(Sfx.CASE_UNLOCK)
        pattern(
            longArrayOf(0, 11, 80, 12, 457, 14, 90, 1080, 100, 46, 40, 16),
            intArrayOf(0, 255, 0, 255, 0, 200, 0, 38, 0, 255, 0, 120),
        )
    }

    /** Kilitlenmenin tamamı tek ses: kapak kapanır -> "tok" -> mandallar "klik". */
    fun caseLock() {
        sound.play(Sfx.CASE_LOCK)
        pattern(longArrayOf(0, 1050, 70, 60, 50, 22), intArrayOf(0, 36, 0, 255, 0, 220))
    }

    fun caseOpen() {
        sound.play(Sfx.CASE_OPEN)
        pattern(longArrayOf(0, 14, 90, 1080, 100, 46, 40, 16), intArrayOf(0, 200, 0, 38, 0, 255, 0, 120))
    }

    /** Kapak kapanışı: menteşe sürtünmesi -> ağır "tok" (~1.13 sn) -> küçük geri tepme. */
    fun caseClose() {
        sound.play(Sfx.CASE_CLOSE)
        pattern(longArrayOf(0, 1050, 70, 60, 50, 18), intArrayOf(0, 36, 0, 255, 0, 110))
    }

    fun lidMotor() {
        sound.play(Sfx.LID_MOTOR)
        pattern(longArrayOf(0, 30, 40, 30, 40, 30, 40, 30), 70)
    }

    fun pinKey() {
        sound.play(Sfx.PIN_BEEP)
        haptic(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    fun bioOk() {
        // ses yok: açılış sesi tek parça (caseUnlock); burada yalnızca hafif onay titreşimi
        haptic(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
    }

    /** Hatalı parmak izi / PIN: metalik kilit hata sesi + sert titreşim. */
    fun lockError(bio: Boolean = false) {
        sound.play(if (bio) Sfx.BIO_FAIL else Sfx.LOCK_ERROR)
        if (bio) sound.play(Sfx.LOCK_ERROR, 0.7f)
        pattern(longArrayOf(0, 70, 50, 70, 50, 140), 255)
    }

    fun glitch() {
        if (!settings.hapticOn.value) return
        pattern(longArrayOf(0, 12, 20, 8), 90)
    }

    private fun pattern(timings: LongArray, amps: IntArray) {
        if (!settings.hapticOn.value) return
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= 26) {
            try { v.vibrate(VibrationEffect.createWaveform(timings, amps, -1)) } catch (_: Exception) {}
        } else {
            @Suppress("DEPRECATION") try { v.vibrate(timings, -1) } catch (_: Exception) {}
        }
    }

    private fun pattern(timings: LongArray, amplitude: Int) {
        if (!settings.hapticOn.value) return
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= 26) {
            val amps = IntArray(timings.size) { if (it % 2 == 1) amplitude.coerceIn(1, 255) else 0 }
            try { v.vibrate(VibrationEffect.createWaveform(timings, amps, -1)) } catch (_: Exception) {}
        } else {
            @Suppress("DEPRECATION") try { v.vibrate(timings, -1) } catch (_: Exception) {}
        }
    }
}
