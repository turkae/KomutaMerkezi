package com.komuta.merkezi.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.komuta.merkezi.di.AppContainer
import com.komuta.merkezi.data.hardware.SystemStats
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.domain.Phase
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Canlı telemetri geçmişi (son ~60 örnek). */
data class Telemetry(
    val cpu: List<Float> = emptyList(),
    val temp: List<Float> = emptyList(),
    val ram: List<Float> = emptyList(),
    val rssi: List<Float> = emptyList(),
)

/** Cyberdeck durum makinesi: faz, ekran yığını, klavye odağı, giriş olayları. */
class DeckViewModel(val c: AppContainer) : ViewModel() {

    /** Ana menü ızgarasında seçili kutucuk (ekranlar arası korunur). */
    var homeIndex by mutableIntStateOf(0)

    private val _phase = MutableStateFlow(Phase.Standby)
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    private val _stack = MutableStateFlow(listOf(DeckScreen.Home))
    val stack: StateFlow<List<DeckScreen>> = _stack.asStateFlow()
    val current: DeckScreen get() = _stack.value.last()

    /** Metin girişi gerekiyorsa true: arayüz klavyeye yakınlaşır. */
    private val _keyboardFocus = MutableStateFlow(false)
    val keyboardFocus: StateFlow<Boolean> = _keyboardFocus.asStateFlow()

    private val _manualZoom = MutableStateFlow(false)
    val manualZoom: StateFlow<Boolean> = _manualZoom.asStateFlow()

    private val _keys = MutableSharedFlow<DeckKey>(extraBufferCapacity = 64)
    val keys: SharedFlow<DeckKey> = _keys.asSharedFlow()

    private val _stats = MutableStateFlow<SystemStats?>(null)
    val stats: StateFlow<SystemStats?> = _stats.asStateFlow()

    private val _telemetry = MutableStateFlow(Telemetry())
    val telemetry: StateFlow<Telemetry> = _telemetry.asStateFlow()

    /** İzin durumu değiştiğinde artar; arayüz yeniden değerlendirir. */
    private val _permissionTick = MutableStateFlow(0)
    val permissionTick: StateFlow<Int> = _permissionTick.asStateFlow()

    /** Activity tarafından bağlanır. */
    var permissionRequester: (() -> Unit)? = null
    var settingsOpener: ((String) -> Unit)? = null

    init {
        viewModelScope.launch {
            c.stats.flow().collect { s ->
                _stats.value = s
                val t = _telemetry.value
                _telemetry.value = Telemetry(
                    cpu = (t.cpu + s.appCpuPercent).takeLast(HISTORY),
                    temp = (t.temp + s.batteryTempC).takeLast(HISTORY),
                    ram = (t.ram + s.ramUsedPercent.toFloat()).takeLast(HISTORY),
                    rssi = (t.rssi + (s.wifiRssi?.toFloat() ?: -100f)).takeLast(HISTORY),
                )
            }
        }
    }

    // ---- Güç / faz yönetimi ------------------------------------------------------------------

    /** Güç tuşu: kapalıyken açar, açıkken kapatır; geçiş sırasında yok sayılır. */
    fun powerPressed() {
        when (_phase.value) {
            Phase.Standby -> {
                c.log.info("SİSTEM", "Güç tuşuna basıldı — açılış başlıyor")
                _phase.value = Phase.Booting
            }
            Phase.Running -> shutdown()
            else -> {}
        }
    }

    fun finishBoot() {
        c.log.ok("SİSTEM", "Önyükleme tamamlandı")
        _phase.value = if (!c.permissions.allGranted && !c.settings.permissionsSkipped.value) Phase.Permissions else Phase.Running
    }

    fun permissionsDone(skipped: Boolean) {
        if (skipped) c.settings.setPermissionsSkipped(true)
        _permissionTick.value++
        _phase.value = Phase.Running
    }

    fun showPermissions() {
        c.settings.setPermissionsSkipped(false)
        _phase.value = Phase.Permissions
    }

    fun refreshPermissions() {
        _permissionTick.value++
        c.nfc.refresh()
    }

    fun shutdown() {
        if (_phase.value != Phase.Running) return
        _keyboardFocus.value = false
        _manualZoom.value = false
        _phase.value = Phase.ShuttingDown
    }

    /** Kapanış animasyonu sırasında gerçek donanım bağlantılarını sonlandırır. */
    fun releaseHardware() {
        c.torch.off()
        c.bleRadar.stop()
        c.wifi.stop()
        c.flipper.stopScan()
        c.flipper.disconnect()
        c.log.warn("SİSTEM", "Tüm bağlantılar sonlandırıldı")
    }

    private var rebootPending = false

    /** Hacker tipi yeniden başlatma: önce kapanış, ardından otomatik açılış. */
    fun reboot() {
        rebootPending = true
        shutdown()
    }

    fun enterStandby() {
        _stack.value = listOf(DeckScreen.Home)
        homeIndex = 0
        if (rebootPending) {
            rebootPending = false
            _phase.value = Phase.Booting
        } else {
            _phase.value = Phase.Standby
        }
    }

    // ---- Gezinme -----------------------------------------------------------------------------

    fun navigate(screen: DeckScreen) {
        _keyboardFocus.value = false
        _stack.value = _stack.value + screen
    }

    fun back() {
        if (_keyboardFocus.value) {
            _keyboardFocus.value = false
            return
        }
        if (_stack.value.size > 1) _stack.value = _stack.value.dropLast(1)
    }

    fun home() {
        _keyboardFocus.value = false
        _stack.value = listOf(DeckScreen.Home)
    }

    fun setKeyboardFocus(on: Boolean) {
        _keyboardFocus.value = on
    }

    fun toggleKeyboardFocus() {
        _keyboardFocus.value = !_keyboardFocus.value
    }

    /** Sağ ekrandaki ZOOM: klavye + orta konsola manuel yakınlaşma. */
    fun toggleZoom() {
        _manualZoom.value = !_manualZoom.value
        if (!_manualZoom.value) _keyboardFocus.value = false
    }

    fun toggleInspect() {
        if (current == DeckScreen.Inspect) back() else navigate(DeckScreen.Inspect)
    }

    // ---- Giriş -------------------------------------------------------------------------------

    /** Sol yön tuşunun kendi anlamı olan ekranlar; diğerlerinde "<" geri gider. */
    private val leftConsumers = setOf(
        DeckScreen.Home, DeckScreen.Games, DeckScreen.Settings, DeckScreen.Infrared,
        DeckScreen.Remote, DeckScreen.FlipperWifiFiles, DeckScreen.FlipperNfcFiles, DeckScreen.Hex, DeckScreen.Logs,
    )

    fun press(key: DeckKey) {
        if (_phase.value != Phase.Running) return
        when (key) {
            DeckKey.Home -> home()
            DeckKey.Back -> back()
            DeckKey.Left ->
                if (_keyboardFocus.value || current in leftConsumers) _keys.tryEmit(key) else back()
            DeckKey.Esc ->
                when {
                    _keyboardFocus.value -> _keyboardFocus.value = false
                    _manualZoom.value -> _manualZoom.value = false
                    else -> _keys.tryEmit(key)
                }
            else -> _keys.tryEmit(key)
        }
    }

    private companion object { const val HISTORY = 60 }
}
