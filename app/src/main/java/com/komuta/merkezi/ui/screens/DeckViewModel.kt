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
import com.komuta.merkezi.security.LockManager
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

/** Kilitli kasa ekranının durumu (OLED şeridi + PIN girişi). */
data class CaseState(
    val entry: String = "",
    /** 0 = normal giriş, 1 = ilk kurulum: yeni PIN, 2 = ilk kurulum: PIN tekrar. */
    val setupStage: Int = 0,
    val message: String = MSG_LOCKED,
    val error: Boolean = false,
    val scanning: Boolean = false,
) {
    companion object {
        const val MSG_LOCKED = "KİLİTLİ // PARMAK İZİ VEYA ŞİFRE"
        const val MSG_SETUP = "İLK KURULUM // ŞİFRE BELİRLE"
        const val MSG_CONFIRM = "ŞİFREYİ TEKRARLAYIN"
    }
}

/** Kasa kilidinden gelen ses/ışık/titreşim olayları. */
sealed interface CaseEvent {
    data class Accept(val biometric: Boolean) : CaseEvent
    data class Reject(val biometric: Boolean) : CaseEvent
    data object Key : CaseEvent
}

/** Cyberdeck durum makinesi: faz, ekran yığını, klavye odağı, giriş olayları. */
class DeckViewModel(val c: AppContainer) : ViewModel() {

    /** Ana menü ızgarasında seçili kutucuk (ekranlar arası korunur). */
    var homeIndex by mutableIntStateOf(0)

    /** "Henüz uygulanmadı / bilgi" ekranının konusu; ekran açılmadan önce [openPlanned] ile ayarlanır. */
    var plannedTopic: PlannedTopic = PlannedTopic.Default
        private set

    /** DEMO (simülasyon) ekranının türü; ekran açılmadan önce [openDemo] ile ayarlanır. */
    var demoKind: DemoKind = DemoKind.Deauth("Standart Bağlantı Kesme")
        private set

    fun openPlanned(topic: PlannedTopic) { plannedTopic = topic; navigate(DeckScreen.Planned) }

    /** IR ağacındaki seçim; ilgili ekran açılmadan önce ayarlanır. */
    var irType: com.komuta.merkezi.data.ir.IrDeviceType = com.komuta.merkezi.data.ir.IrDeviceType.Tv
        private set
    var irFunction: com.komuta.merkezi.data.ir.IrFunction = com.komuta.merkezi.data.ir.IrFunction.Power
        private set
    var irFile: String = ""
        private set
    fun openIrType(type: com.komuta.merkezi.data.ir.IrDeviceType) { irType = type; navigate(DeckScreen.IrCommands) }
    fun openIrCommand(type: com.komuta.merkezi.data.ir.IrDeviceType, function: com.komuta.merkezi.data.ir.IrFunction) {
        irType = type; irFunction = function; navigate(DeckScreen.IrCommand)
    }
    fun openIrFile(path: String) { irFile = path; navigate(DeckScreen.IrSavedFile) }
    fun openDemo(kind: DemoKind) { demoKind = kind; navigate(DeckScreen.AttackDemo) }

    private val _phase = MutableStateFlow(Phase.Locked)
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    private val _stack = MutableStateFlow(listOf(DeckScreen.Home))
    val stack: StateFlow<List<DeckScreen>> = _stack.asStateFlow()
    val current: DeckScreen get() = _stack.value.last()

    /** Metin girişi gerekiyorsa true: arayüz klavyeye yakınlaşır. */
    private val _keyboardFocus = MutableStateFlow(false)
    val keyboardFocus: StateFlow<Boolean> = _keyboardFocus.asStateFlow()

    private val _manualZoom = MutableStateFlow(false)
    val manualZoom: StateFlow<Boolean> = _manualZoom.asStateFlow()

    /** 0 NORMAL · 1 KONTROL (ekran + klavye birlikte) · 2 EKRAN (orta ekrana tam yakın) */
    private val _zoomLevel = MutableStateFlow(0)
    val zoomLevel: StateFlow<Int> = _zoomLevel.asStateFlow()

    private val _keys = MutableSharedFlow<DeckKey>(extraBufferCapacity = 64)
    val keys: SharedFlow<DeckKey> = _keys.asSharedFlow()

    private val _stats = MutableStateFlow<SystemStats?>(null)
    val stats: StateFlow<SystemStats?> = _stats.asStateFlow()

    private val _telemetry = MutableStateFlow(Telemetry())
    val telemetry: StateFlow<Telemetry> = _telemetry.asStateFlow()

    /** İzin durumu değiştiğinde artar; arayüz yeniden değerlendirir. */
    private val _permissionTick = MutableStateFlow(0)
    val permissionTick: StateFlow<Int> = _permissionTick.asStateFlow()

    private val _case = MutableStateFlow(initialCase())
    val case: StateFlow<CaseState> = _case.asStateFlow()

    private val _caseEvents = MutableSharedFlow<CaseEvent>(extraBufferCapacity = 16)
    val caseEvents: SharedFlow<CaseEvent> = _caseEvents.asSharedFlow()

    /** Activity, gerçek BiometricPrompt'u buradan başlatır. */
    var biometricLauncher: (((LockManager.BioResult) -> Unit) -> Unit)? = null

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

    // ---- Kasa kilidi -------------------------------------------------------------------------

    private fun initialCase() = if (c.lock.hasPin.value) CaseState() else CaseState(setupStage = 1, message = CaseState.MSG_SETUP)

    private var setupFirst = ""

    private fun reject(bio: Boolean, message: String) {
        _case.value = _case.value.copy(entry = "", error = true, scanning = false, message = message)
        _caseEvents.tryEmit(CaseEvent.Reject(bio))
        c.log.warn("KİLİT", "Erişim reddedildi")
    }

    private fun accept(bio: Boolean) {
        _case.value = _case.value.copy(entry = "", error = false, scanning = false, message = "ERİŞİM ONAYLANDI")
        _caseEvents.tryEmit(CaseEvent.Accept(bio))
        c.log.ok("KİLİT", if (bio) "Parmak izi doğrulandı" else "Şifre doğrulandı")
        _phase.value = Phase.Unlocking
    }

    fun caseDigit(d: Char) {
        val s = _case.value
        if (_phase.value != Phase.Locked || s.entry.length >= MAX_PIN) return
        _caseEvents.tryEmit(CaseEvent.Key)
        _case.value = s.copy(entry = s.entry + d, error = false, message = baseMessage(s))
    }

    fun caseBackspace() {
        val s = _case.value
        if (_phase.value != Phase.Locked || s.entry.isEmpty()) return
        _caseEvents.tryEmit(CaseEvent.Key)
        _case.value = s.copy(entry = s.entry.dropLast(1), error = false, message = baseMessage(s))
    }

    private fun baseMessage(s: CaseState) = when (s.setupStage) {
        1 -> CaseState.MSG_SETUP
        2 -> CaseState.MSG_CONFIRM
        else -> CaseState.MSG_LOCKED
    }

    fun caseEnter() {
        val s = _case.value
        if (_phase.value != Phase.Locked) return
        when (s.setupStage) {
            1 -> if (s.entry.length < MIN_PIN) reject(false, "EN AZ $MIN_PIN HANE GEREKLİ") else {
                setupFirst = s.entry
                _caseEvents.tryEmit(CaseEvent.Key)
                _case.value = s.copy(entry = "", setupStage = 2, message = CaseState.MSG_CONFIRM, error = false)
            }
            2 -> if (s.entry != setupFirst) {
                setupFirst = ""
                reject(false, "ŞİFRELER UYUŞMUYOR")
                _case.value = _case.value.copy(setupStage = 1)
            } else if (c.lock.setPin(s.entry)) {
                c.log.ok("KİLİT", "Şifre Keystore AES-256-GCM ile saklandı")
                accept(false)
            } else reject(false, "KEYSTORE HATASI")
            else -> {
                val wait = c.lock.lockoutSeconds()
                if (wait > 0) return reject(false, "KİLİTLİ // $wait SN BEKLE")
                if (c.lock.verifyPin(s.entry)) accept(false)
                else {
                    val w = c.lock.lockoutSeconds()
                    reject(false, if (w > 0) "ÇOK FAZLA HATA // $w SN BEKLE" else "HATALI ŞİFRE // ERİŞİM REDDEDİLDİ")
                }
            }
        }
    }

    /** Parmak izi okuyucuya dokunuldu: gerçek BiometricPrompt. */
    fun caseFingerprint() {
        val s = _case.value
        if (_phase.value != Phase.Locked || s.scanning) return
        // ilk kurulumda parmak izi de geçerli bir giriş: PIN sonradan Ayarlar > Güvenlik'ten belirlenebilir
        if (s.setupStage == 0 && !c.lock.biometricEnabled.value) return reject(true, "PARMAK İZİ KAPALI // ŞİFRE GİRİN")
        if (!c.lock.biometricAvailable) return reject(true, c.lock.biometricStatusText() + " // ŞİFRE GİRİN")
        val launcher = biometricLauncher ?: return
        _case.value = s.copy(scanning = true, error = false, message = "PARMAK İZİ TARANIYOR...")
        launcher { r ->
            when (r) {
                LockManager.BioResult.Success -> accept(true)
                LockManager.BioResult.Mismatch -> reject(true, "PARMAK İZİ EŞLEŞMEDİ")
                LockManager.BioResult.Cancelled -> _case.value = _case.value.copy(scanning = false, message = baseMessage(_case.value))
                is LockManager.BioResult.Error -> reject(true, "SENSÖR HATASI // ŞİFRE GİRİN")
            }
        }
    }

    /** Açılış animasyonu (mandallar + kapak) bitti. */
    fun unlockFinished() {
        if (_phase.value == Phase.Unlocking) _phase.value = Phase.Standby
    }

    private var lockAfterShutdown = false

    /** KİLİTLE / KAPAT: çalışıyorsa önce kapanış, sonra kapak kapanır ve mandallar kilitlenir. */
    fun lockCase() {
        when (_phase.value) {
            Phase.Running -> { lockAfterShutdown = true; shutdown() }
            Phase.Standby, Phase.Permissions -> {
                if (_phase.value == Phase.Permissions) releaseHardware()
                _stack.value = listOf(DeckScreen.Home)
                _case.value = _case.value.copy(message = "KİLİTLENİYOR...", error = false, scanning = false)
                _phase.value = Phase.Locking
            }
            else -> {}
        }
    }

    /** Kapak kapandı, mandallar kilitlendi. */
    fun lockFinished() {
        _case.value = initialCase()
        _phase.value = Phase.Locked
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
        _zoomLevel.value = 0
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
        if (lockAfterShutdown) {
            lockAfterShutdown = false
            _phase.value = Phase.Locking
        } else if (rebootPending) {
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

    /** Zoom şeridindeki GERİ: klavye odağını bırakıp her zaman bir ekran geri gider. */
    fun backFromZoom() {
        _keyboardFocus.value = false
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
        _zoomLevel.value = (_zoomLevel.value + 1) % 3
        _manualZoom.value = _zoomLevel.value > 0
        _keyboardFocus.value = false
    }

    /** Zoomsuz ilk görünüme dön. */
    fun resetZoom() {
        _zoomLevel.value = 0
        _manualZoom.value = false
        _keyboardFocus.value = false
    }

    fun toggleInspect() {
        if (current == DeckScreen.Inspect) back() else navigate(DeckScreen.Inspect)
    }

    // ---- Giriş -------------------------------------------------------------------------------

    /** Flipper .ir / dosya gezgini ekranları (◀ ve ESC: önce görüntüleyici/üst dizin, sonra geri). */
    private val browserScreens = setOf(
        DeckScreen.Remote, DeckScreen.FlipperWifiFiles, DeckScreen.FlipperNfcFiles, DeckScreen.FlipperFiles, DeckScreen.FlipperApps,
        DeckScreen.FlipperSubGhz, DeckScreen.FlipperIButton,
    )

    /** Sol yön tuşunun kendi anlamı olan ekranlar; diğerlerinde "<" geri gider. */
    private val leftConsumers = browserScreens + setOf(
        DeckScreen.Home, DeckScreen.Games, DeckScreen.Settings, DeckScreen.InfraredCommands, DeckScreen.InfraredFavorites,
        DeckScreen.InfraredSweep, DeckScreen.IrAc, DeckScreen.BluetoothScan, DeckScreen.BluetoothBonded,
        DeckScreen.Apps, DeckScreen.Errors, DeckScreen.Notepad, DeckScreen.FlipperLive, DeckScreen.FlipperControl,
        DeckScreen.FlipperGpio, DeckScreen.Devboard, DeckScreen.Marauder,
        DeckScreen.GameSnake, DeckScreen.GameCrossy, DeckScreen.GameSpace,
    )

    /** ESC'yi kendisi işleyen ekranlar; diğerlerinde ESC bir önceki ekrana döner. */
    private val escConsumers = browserScreens + setOf(
        DeckScreen.Apps, DeckScreen.Notepad, DeckScreen.Calculator, DeckScreen.FlipperLive,
        DeckScreen.InfraredCommands, DeckScreen.InfraredFavorites, DeckScreen.InfraredSweep, DeckScreen.IrCommand,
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
                    _manualZoom.value -> { _manualZoom.value = false; _zoomLevel.value = 0 }
                    current in escConsumers -> _keys.tryEmit(key)
                    else -> back()
                }
            is DeckKey.Text -> if (_keyboardFocus.value || !hotkey(key.value)) _keys.tryEmit(key)
            is DeckKey.Fn -> functionKey(key.n)
            is DeckKey.Special -> when (key.name) {
                "ALTTAB" -> back()
                "ALTF4" -> shutdown()
                "PGUP" -> repeat(5) { _keys.tryEmit(DeckKey.Up) }
                "PGDN" -> repeat(5) { _keys.tryEmit(DeckKey.Down) }
                else -> _keys.tryEmit(key)
            }
            else -> _keys.tryEmit(key)
        }
    }

    /** F1..F12: her zaman aynı işi yapan gerçek işlev tuşları. */
    private fun functionKey(n: Int) {
        val target = when (n) {
            1 -> { home(); return }
            2 -> DeckScreen.Terminal
            3 -> DeckScreen.Notepad
            4 -> DeckScreen.Calculator
            5 -> DeckScreen.Apps
            6 -> {
                val t = c.torch
                t.apply(if (t.state.value.lit) com.komuta.merkezi.data.hardware.TorchMode.OFF else com.komuta.merkezi.data.hardware.TorchMode.ON)
                return
            }
            7 -> DeckScreen.WifiMenu
            8 -> DeckScreen.Bluetooth
            9 -> DeckScreen.Errors
            10 -> DeckScreen.Inspect
            11 -> { toggleZoom(); return }
            12 -> DeckScreen.Settings
            else -> return
        }
        if (current != target) navigate(target)
    }

    /** Metin girişi beklemeyen ekranlarda klavye harfleri kısayoldur. true = tüketildi. */
    private fun hotkey(v: String): Boolean {
        if (current !in hotkeyScreens) return false
        val target = when (v.lowercase(java.util.Locale("tr", "TR"))) {
            "t" -> DeckScreen.Terminal
            "l" -> DeckScreen.Logs
            "e" -> DeckScreen.Errors
            "m" -> DeckScreen.Notepad
            "j" -> DeckScreen.Calculator
            "h" -> DeckScreen.Hex
            "f" -> DeckScreen.Torch
            "a" -> DeckScreen.Apps
            "s" -> DeckScreen.Settings
            "b" -> DeckScreen.Bluetooth
            "w" -> DeckScreen.WifiMenu
            "n" -> DeckScreen.Rfid
            "o" -> DeckScreen.Games
            "k" -> DeckScreen.Clock
            "g" -> DeckScreen.Security
            "i" -> DeckScreen.Infrared
            "ş" -> DeckScreen.SystemMenu
            "u" -> DeckScreen.FlipperManager
            "r" -> DeckScreen.Remote
            "c" -> DeckScreen.Inspect
            "z" -> { toggleZoom(); return true }
            "q" -> { c.torch.apply(if (c.torch.state.value.lit) com.komuta.merkezi.data.hardware.TorchMode.OFF else com.komuta.merkezi.data.hardware.TorchMode.ON); return true }
            "p" -> { shutdown(); return true }
            "x" -> { home(); return true }
            else -> return false
        }
        if (current != target) navigate(target)
        return true
    }

    private val hotkeyScreens = setOf(
        DeckScreen.Home, DeckScreen.Clock, DeckScreen.ClockFace, DeckScreen.Logs, DeckScreen.Hex, DeckScreen.Bluetooth,
        DeckScreen.BluetoothScan, DeckScreen.WifiMenu, DeckScreen.Rfid, DeckScreen.RfidRead, DeckScreen.SystemMenu, DeckScreen.Settings, DeckScreen.FlipperManager,
        DeckScreen.WifiChannels, DeckScreen.Remote,
    )

    private companion object { const val HISTORY = 60; const val MIN_PIN = 4; const val MAX_PIN = 8 }
}
