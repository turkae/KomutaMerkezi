package com.komuta.merkezi.di

import android.app.Application
import com.komuta.merkezi.audio.SoundEngine
import com.komuta.merkezi.data.ble.FlipperRepository
import com.komuta.merkezi.data.hardware.BleRadar
import com.komuta.merkezi.data.hardware.HardwareCapabilities
import com.komuta.merkezi.data.hardware.InfraredController
import com.komuta.merkezi.data.hardware.NfcReaderSource
import com.komuta.merkezi.data.hardware.PermissionChecker
import com.komuta.merkezi.data.hardware.SystemStatsSource
import com.komuta.merkezi.data.hardware.TorchController
import com.komuta.merkezi.data.hardware.WifiScanner
import com.komuta.merkezi.data.labscope.LabScopeGateway
import com.komuta.merkezi.data.labscope.LabScopeStore
import com.komuta.merkezi.data.log.LogBus
import com.komuta.merkezi.data.settings.SettingsStore
import com.komuta.merkezi.security.LockManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Temiz, elle yazılmış bağımlılık kapsayıcısı (manuel DI). */
class AppContainer(app: Application) {
    val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
                com.komuta.merkezi.data.log.ErrorReporter.error("ARKA PLAN", "Yakalanmamış istisna: ${e.javaClass.simpleName}", e)
            },
    )
    val settings = SettingsStore(app)
    val log = LogBus()
    val lock = LockManager(app)
    val sound = SoundEngine(app, settings)
    val permissions = PermissionChecker(app)
    val capabilities = HardwareCapabilities(app)
    val stats = SystemStatsSource(app)
    val wifi = WifiScanner(app, log)
    val devboard = com.komuta.merkezi.data.devboard.DevboardClient(app)
    val bleRadar = BleRadar(app, log)
    /** Testte sahte seri hatla değiştirilebilir. */
    var marauder = com.komuta.merkezi.data.marauder.MarauderSession(
        appScope, com.komuta.merkezi.data.marauder.UsbMarauderOpener(app),
    )
    val labScopeStore = LabScopeStore(app)
    /** JOIN/PORT_SCAN'i [labScopeStore] kapsamıyla denetler; [marauder] testte değiştirilebildiği
     * için her erişimde güncel oturuma sarılarak yeniden kurulur (bkz. LabScopeGateway). */
    val labScope: LabScopeGateway
        get() = LabScopeGateway(marauder, labScopeStore)
    val nfc = NfcReaderSource(app, log)
    val torch = TorchController(app, appScope, log, capabilities)
    val infrared = InfraredController(app, log)
    val flipper = FlipperRepository(app, appScope, log)
    val irLibrary = com.komuta.merkezi.data.ir.IrLibrary({ flipper.client }, app.cacheDir)
    val apps = com.komuta.merkezi.data.apps.AppLauncher(app, log)

    private val _hexFeed = MutableStateFlow(ByteArray(0))
    /** Flipper BLE trafiğinden gelen son 512 baytlık ham akış (HEX ekranı). */
    val hexFeed: StateFlow<ByteArray> = _hexFeed

    init {
        // Aynı USB hattını iki oturum paylaşamaz: Flipper USB'den bağlanırsa Marauder seri hattı bırakılır
        appScope.launch {
            flipper.client.state.collect { s ->
                if (s.address?.startsWith("usb:") == true && s.status != com.komuta.merkezi.flipper.FlipperStatus.DISCONNECTED &&
                    s.status != com.komuta.merkezi.flipper.FlipperStatus.ERROR
                ) marauder.disconnect()
            }
        }
        appScope.launch {
            flipper.client.traffic.collect { t -> _hexFeed.value = (_hexFeed.value + t.bytes).takeLast(512).toByteArray() }
        }
    }
}
