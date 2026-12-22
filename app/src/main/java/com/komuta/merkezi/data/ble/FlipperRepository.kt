package com.komuta.merkezi.data.ble

import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.os.Build
import android.provider.Settings
import com.komuta.merkezi.data.log.LogBus
import com.komuta.merkezi.flipper.FlipperClient
import com.komuta.merkezi.flipper.FlipperConnectionState
import com.komuta.merkezi.flipper.FlipperDevice
import com.komuta.merkezi.flipper.FlipperInfo
import com.komuta.merkezi.flipper.FlipperScanner
import com.komuta.merkezi.flipper.FlipperStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class FlipperScanState(
    val scanning: Boolean = false,
    val devices: List<FlipperDevice> = emptyList(),
    val message: String? = null,
    /** Tarama boyunca görülen toplam BLE cihaz sayısı (teşhis: 0 ise tarama/izin sorunu, >0 ama Flipper yoksa Flipper yayın yapmıyor). */
    val bleSeen: Int = 0,
    val showAll: Boolean = false,
)

/** Flipper Zero tarama + bağlantı yönetimi (uygulama katmanı için tek giriş noktası). */
class FlipperRepository(private val context: Context, private val scope: CoroutineScope, private val log: LogBus) {
    private val scanner = FlipperScanner(context)
    val client = FlipperClient(context, scope)

    val connection: StateFlow<FlipperConnectionState> = client.state
    val info: StateFlow<FlipperInfo?> = client.info

    private val _scan = MutableStateFlow(FlipperScanState())
    val scan: StateFlow<FlipperScanState> = _scan.asStateFlow()
    private var scanJob: Job? = null

    val bluetoothAvailable: Boolean get() = scanner.isBluetoothAvailable
    val bluetoothEnabled: Boolean get() = scanner.isBluetoothEnabled

    val events: StateFlow<List<String>> = client.events
    val infoError: StateFlow<String?> = client.infoError
    val byteCounts: StateFlow<Pair<Long, Long>> = client.byteCounts

    init {
        scope.launch {
            var seen = 0
            client.events.collect { list ->
                val fresh = if (list.size >= seen) list.drop(seen) else list
                fresh.forEach { log.info("FLIPPER", it) }
                seen = list.size
            }
        }
        scope.launch {
            var last: FlipperStatus? = null
            client.state.collect { s ->
                if (s.status != last) {
                    last = s.status
                    val text = "${s.status.name} ${s.deviceName.orEmpty()} ${s.message.orEmpty()}".trim()
                    when (s.status) {
                        FlipperStatus.READY -> log.ok("FLIPPER", text)
                        FlipperStatus.ERROR -> log.error("FLIPPER", text)
                        FlipperStatus.DISCONNECTED -> log.info("FLIPPER", "Bağlantı yok")
                        else -> log.info("FLIPPER", text)
                    }
                }
            }
        }
    }

    /** Android 11 ve altında BLE taraması için konum servisi (GPS anahtarı) açık olmalıdır. */
    private fun locationServiceBlocksScan(): Boolean {
        if (Build.VERSION.SDK_INT >= 31) return false
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return !(if (Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled else lm.isProviderEnabled(LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
    }

    fun startScan() {
        if (scanJob?.isActive == true) return
        val bleOn = scanner.isBluetoothAvailable && scanner.isBluetoothEnabled
        val keepAll = _scan.value.showAll
        val blocked = when {
            !scanner.isBluetoothAvailable -> "Bu cihazda Bluetooth yok: yalnızca USB aranıyor"
            !scanner.isBluetoothEnabled -> "Bluetooth kapalı: yalnızca USB aranıyor (Bluetooth ayarlarını açabilirsiniz)"
            locationServiceBlocksScan() -> "Konum servisi kapalı: Android 11 ve altında BLE taraması için açılmalı"
            else -> null
        }
        _scan.value = FlipperScanState(scanning = true, message = blocked, showAll = keepAll)
        log.info("FLIPPER", "Flipper Zero taraması başladı (BLE ${if (bleOn && blocked == null) "açık" else "kapalı"}, USB açık)")
        scanJob = scope.launch {
            // 45 sn sonra tarama kendiliğinden biter (pil ve ısınma için)
            val timeout = launch {
                delay(SCAN_MS)
                val cur = _scan.value
                stopScan()
                _scan.value = cur.copy(
                    scanning = false,
                    message = if (cur.devices.none { it.likelyFlipper }) noFlipperHint(cur.bleSeen) else cur.message,
                )
            }
            scanner.scan(keepAll, bleOn && blocked == null)
                .catch { e -> _scan.value = _scan.value.copy(message = e.message ?: "Tarama hatası") }
                .collect { snap ->
                    _scan.value = FlipperScanState(
                        scanning = true, devices = snap.devices, message = snap.bleMessage ?: blocked,
                        bleSeen = snap.bleSeen, showAll = keepAll,
                    )
                }
            timeout.cancel()
        }
    }

    private fun noFlipperHint(bleSeen: Int) = if (bleSeen == 0) {
        "BLE'de hiç cihaz görülmedi: Bluetooth izni/konum ve telefon Bluetooth'unu kontrol edin. USB kablosu kesin yoldur"
    } else {
        "$bleSeen BLE cihaz görüldü ama Flipper yok: Flipper'da Bluetooth açık mı, başka cihaza bağlı mı? USB kablosu kesin yoldur"
    }

    /** Yalnızca Flipper'a benzeyenler ↔ adı olan tüm BLE cihazları. */
    fun toggleShowAll() {
        val next = !_scan.value.showAll
        val wasScanning = scanJob?.isActive == true
        stopScan()
        _scan.value = _scan.value.copy(showAll = next)
        if (wasScanning) startScan()
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        _scan.value = _scan.value.copy(scanning = false)
    }

    fun connect(device: FlipperDevice) {
        stopScan()
        if (device.usb) client.connectUsb(device.address.removePrefix("usb:"), device.name)
        else client.connect(device.address, device.name)
    }

    /** Hata sonrası son Flipper'a tekrar bağlanır. */
    fun retry() {
        stopScan()
        client.reconnect()
    }

    /** Android'deki eşleşmeyi siler ve aynı Flipper ile yeniden eşleşip bağlanır. */
    fun forgetAndRepair(): Boolean {
        val addr = connection.value.address?.takeIf { !it.startsWith("usb:") } ?: return false
        val name = connection.value.deviceName
        val ok = client.forgetBond(addr)
        if (ok) {
            log.info("FLIPPER", "Eşleşme silindi, yeniden eşleştirme başlıyor")
            scope.launch {
                delay(900)
                client.connect(addr, name)
            }
        } else {
            log.warn("FLIPPER", "Eşleşme otomatik silinemedi: Android Bluetooth ayarlarından Flipper'ı unutun")
        }
        return ok
    }

    fun openBluetoothSettings() {
        try {
            context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    fun disconnect() = client.disconnect()

    private companion object { const val SCAN_MS = 45_000L }
}
