package com.komuta.merkezi.data.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Klavye / cihaz ışık modları. */
enum class LightMode(val label: String) {
    Constant("SABİT"), Breathing("NEFES ALAN"), Reactive("REAKTİF"), Stealth("GİZLİLİK");
    fun next(step: Int): LightMode = entries[(ordinal + step + entries.size) % entries.size]
}

/** SharedPreferences destekli, StateFlow yayınlayan ayar deposu. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("komuta_settings", Context.MODE_PRIVATE)

    private val _soundOn = MutableStateFlow(prefs.getBoolean("sound_on", true))
    private val _volume = MutableStateFlow(prefs.getInt("volume", 80))
    private val _hapticOn = MutableStateFlow(prefs.getBoolean("haptic_on", true))
    private val _brightness = MutableStateFlow(prefs.getInt("brightness", 100))
    private val _ledGlow = MutableStateFlow(prefs.getInt("led_glow", 80))
    private val _scanlines = MutableStateFlow(prefs.getBoolean("scanlines", true))
    private val _permissionsSkipped = MutableStateFlow(prefs.getBoolean("perm_skipped", false))

    private val _lightMode = MutableStateFlow(
        LightMode.entries.getOrElse(prefs.getInt("light_mode", LightMode.Reactive.ordinal)) { LightMode.Reactive },
    )
    val lightMode: StateFlow<LightMode> = _lightMode.asStateFlow()
    fun setLightMode(v: LightMode) { _lightMode.value = v; prefs.edit().putInt("light_mode", v.ordinal).apply() }

    val soundOn: StateFlow<Boolean> = _soundOn.asStateFlow()
    /** 0..100 */
    val volume: StateFlow<Int> = _volume.asStateFlow()
    val hapticOn: StateFlow<Boolean> = _hapticOn.asStateFlow()
    /** Ekran parlaklığı %20..100 */
    val brightness: StateFlow<Int> = _brightness.asStateFlow()
    /** LED / neon parlama yoğunluğu 0..100 */
    val ledGlow: StateFlow<Int> = _ledGlow.asStateFlow()
    val scanlines: StateFlow<Boolean> = _scanlines.asStateFlow()
    val permissionsSkipped: StateFlow<Boolean> = _permissionsSkipped.asStateFlow()

    fun setSoundOn(v: Boolean) { _soundOn.value = v; prefs.edit().putBoolean("sound_on", v).apply() }
    fun setVolume(v: Int) { val x = v.coerceIn(0, 100); _volume.value = x; prefs.edit().putInt("volume", x).apply() }
    fun setHapticOn(v: Boolean) { _hapticOn.value = v; prefs.edit().putBoolean("haptic_on", v).apply() }
    fun setBrightness(v: Int) { val x = v.coerceIn(20, 100); _brightness.value = x; prefs.edit().putInt("brightness", x).apply() }
    fun setLedGlow(v: Int) { val x = v.coerceIn(0, 100); _ledGlow.value = x; prefs.edit().putInt("led_glow", x).apply() }
    fun setScanlines(v: Boolean) { _scanlines.value = v; prefs.edit().putBoolean("scanlines", v).apply() }
    fun setPermissionsSkipped(v: Boolean) { _permissionsSkipped.value = v; prefs.edit().putBoolean("perm_skipped", v).apply() }

    var snakeHighScore: Int
        get() = prefs.getInt("snake_hi", 0)
        set(v) { prefs.edit().putInt("snake_hi", v).apply() }
}
