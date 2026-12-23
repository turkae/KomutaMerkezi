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
    private val _kbLevel = MutableStateFlow(prefs.getInt("kb_level", 2).coerceIn(0, 4))
    private val _deckTheme = MutableStateFlow(prefs.getInt("deck_theme", 0).coerceIn(0, 5))
    /** 0..3: dört çelik direk, 4: iz topu halkası. Değer: renk paleti indeksi (0 = kapalı). */
    private val _ledColors = MutableStateFlow(List(5) { prefs.getInt("led_color_$it", intArrayOf(1, 2, 3, 4, 2)[it]).coerceIn(0, 6) })
    private val _scanlines = MutableStateFlow(prefs.getBoolean("scanlines", true))
    private val _permissionsSkipped = MutableStateFlow(prefs.getBoolean("perm_skipped", false))

    private val _lightMode = MutableStateFlow(
        LightMode.entries.getOrElse(prefs.getInt("light_mode", LightMode.Reactive.ordinal)) { LightMode.Reactive },
    )
    val lightMode: StateFlow<LightMode> = _lightMode.asStateFlow()
    fun setLightMode(v: LightMode) { _lightMode.value = v; prefs.edit().putInt("light_mode", v.ordinal).apply() }

    /** Klavye ışığı kademesi: 0 kapalı, 1-3 artan parlaklık, 4 rengarenk. */
    val kbLevel: StateFlow<Int> = _kbLevel.asStateFlow()
    val deckTheme: StateFlow<Int> = _deckTheme.asStateFlow()
    val ledColors: StateFlow<List<Int>> = _ledColors.asStateFlow()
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

    fun setKbLevel(v: Int) {
        val x = v.coerceIn(0, 4)
        _kbLevel.value = x
        prefs.edit().putInt("kb_level", x).apply()
        setLedGlow(intArrayOf(8, 38, 68, 100, 100)[x])
    }
    fun setDeckTheme(v: Int) { val x = ((v % 6) + 6) % 6; _deckTheme.value = x; prefs.edit().putInt("deck_theme", x).apply() }
    fun setLedColor(i: Int, c: Int) {
        val l = _ledColors.value.toMutableList(); l[i] = ((c % 7) + 7) % 7; _ledColors.value = l
        prefs.edit().putInt("led_color_$i", l[i]).apply()
    }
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

    var pongHighScore: Int
        get() = prefs.getInt("pong_hi", 0)
        set(v) { prefs.edit().putInt("pong_hi", v).apply() }

    var flappyHighScore: Int
        get() = prefs.getInt("flappy_hi", 0)
        set(v) { prefs.edit().putInt("flappy_hi", v).apply() }

    var crossyHighScore: Int
        get() = prefs.getInt("crossy_hi", 0)
        set(v) { prefs.edit().putInt("crossy_hi", v).apply() }

    var spaceHighScore: Int
        get() = prefs.getInt("space_hi", 0)
        set(v) { prefs.edit().putInt("space_hi", v).apply() }

    private val _irFavorites = MutableStateFlow(prefs.getStringSet("ir_favorites", emptySet())?.toSet() ?: emptySet())
    /** Favori işaretlenmiş IR komut adları. */
    val irFavorites: StateFlow<Set<String>> = _irFavorites.asStateFlow()
    fun toggleIrFavorite(name: String) {
        val cur = _irFavorites.value
        val next = if (name in cur) cur - name else cur + name
        _irFavorites.value = next
        prefs.edit().putStringSet("ir_favorites", next).apply()
    }

    private val _irLearned = MutableStateFlow(
        prefs.all.entries.filter { it.key.startsWith(IR_LEARNED) }.associate { it.key.removePrefix(IR_LEARNED) to it.value.toString() },
    )
    /** "Bu çalıştı" ile saklanan sinyaller: anahtar `TÜR/KOMUT`, değer `.ir` sinyal gövdesi. */
    val irLearned: StateFlow<Map<String, String>> = _irLearned.asStateFlow()
    fun saveIrSignal(key: String, body: String) {
        _irLearned.value = _irLearned.value + (key to body)
        prefs.edit().putString(IR_LEARNED + key, body).apply()
    }
    fun removeIrSignal(key: String) {
        _irLearned.value = _irLearned.value - key
        prefs.edit().remove(IR_LEARNED + key).apply()
    }

    /** Klima ekranının son seçimi (protokol ve durum), "ad|mod|derece|fan|salınım|güç". */
    var acState: String
        get() = prefs.getString("ac_state", "") ?: ""
        set(v) { prefs.edit().putString("ac_state", v).apply() }

    private val _reduceMotion = MutableStateFlow(prefs.getBoolean("reduce_motion", false))
    /** Sürekli süsleme animasyonlarını durdurur. */
    val reduceMotion: StateFlow<Boolean> = _reduceMotion.asStateFlow()
    fun setReduceMotion(v: Boolean) { _reduceMotion.value = v; prefs.edit().putBoolean("reduce_motion", v).apply() }

    private val _notifyContent = MutableStateFlow(prefs.getBoolean("notify_content", false))
    /** Bildirim metni gösterilsin mi (varsayılan: yalnız uygulama adı). */
    val notifyContent: StateFlow<Boolean> = _notifyContent.asStateFlow()
    fun setNotifyContent(v: Boolean) { _notifyContent.value = v; prefs.edit().putBoolean("notify_content", v).apply() }

    private val _notifyOngoing = MutableStateFlow(prefs.getBoolean("notify_ongoing", false))
    /** Süren (kapatılamayan) bildirimler de gösterilsin mi. */
    val notifyOngoing: StateFlow<Boolean> = _notifyOngoing.asStateFlow()
    fun setNotifyOngoing(v: Boolean) { _notifyOngoing.value = v; prefs.edit().putBoolean("notify_ongoing", v).apply() }

    private val _notifyHidden = MutableStateFlow(prefs.getStringSet("notify_hidden", emptySet())?.toSet() ?: emptySet())
    /** Bildirimleri gizlenen uygulama paketleri. */
    val notifyHidden: StateFlow<Set<String>> = _notifyHidden.asStateFlow()
    fun toggleNotifyHidden(pkg: String) {
        val next = _notifyHidden.value.let { if (pkg in it) it - pkg else it + pkg }
        _notifyHidden.value = next
        prefs.edit().putStringSet("notify_hidden", next).apply()
    }

    private val _controlFavorites = MutableStateFlow(prefs.getStringSet("control_favorites", emptySet())?.toSet() ?: emptySet())
    /** Favori işaretlenmiş Flipper Kontrol Merkezi araçları (etiketleriyle). */
    val controlFavorites: StateFlow<Set<String>> = _controlFavorites.asStateFlow()
    fun toggleControlFavorite(label: String) {
        val cur = _controlFavorites.value
        val next = if (label in cur) cur - label else cur + label
        _controlFavorites.value = next
        prefs.edit().putStringSet("control_favorites", next).apply()
    }

    private val _controlRecents = MutableStateFlow(
        prefs.getString("control_recents", "")?.split("\n")?.filter { it.isNotBlank() } ?: emptyList(),
    )
    /** En son açılan Kontrol Merkezi araçları, en yeni önde; en fazla [CONTROL_RECENTS_LIMIT]. */
    val controlRecents: StateFlow<List<String>> = _controlRecents.asStateFlow()
    fun recordControlRecent(label: String) {
        val next = (listOf(label) + _controlRecents.value.filter { it != label }).take(CONTROL_RECENTS_LIMIT)
        _controlRecents.value = next
        prefs.edit().putString("control_recents", next.joinToString("\n")).apply()
    }

    /**
     * Sıfırla: bu depodaki her şeyi varsayılana döndürür (görünüm, ses, favoriler, rekorlar, IR kayıtları,
     * klima seçimi, bildirim filtreleri). PIN/kilit, laboratuvar kapsamı, denetim kaydı, notlar ve hata
     * kayıtları ayrı depolardadır ve korunur. İzin ekranı tekrar açılmasın diye o işaret saklanır.
     */
    /** Kullanıcının güvenli saydığı ağın geçit/DNS bilgisi (Ağ Güvenlik Kontrolü). */
    fun netBaseline(ssid: String): String? = prefs.getString("net_base:$ssid", null)
    fun saveNetBaseline(ssid: String, value: String) = prefs.edit().putString("net_base:$ssid", value).apply()

    fun resetAll() {
        val skipped = _permissionsSkipped.value
        prefs.edit().clear().putBoolean("perm_skipped", skipped).apply()
        _soundOn.value = true
        _volume.value = 80
        _hapticOn.value = true
        _brightness.value = 100
        _ledGlow.value = 80
        _kbLevel.value = 2
        _deckTheme.value = 0
        _ledColors.value = listOf(1, 2, 3, 4, 2)
        _scanlines.value = true
        _lightMode.value = LightMode.Reactive
        _irFavorites.value = emptySet()
        _irLearned.value = emptyMap()
        _controlFavorites.value = emptySet()
        _controlRecents.value = emptyList()
        _reduceMotion.value = false
        _notifyContent.value = false
        _notifyOngoing.value = false
        _notifyHidden.value = emptySet()
    }

    companion object {
        private const val CONTROL_RECENTS_LIMIT = 4
        private const val IR_LEARNED = "ir_learned:"
    }
}
