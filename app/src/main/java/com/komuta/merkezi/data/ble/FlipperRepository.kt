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
        if (!scanner.isBluetoothAvailable) {
            _scan.value = FlipperScanState(message = "Bu cihazda Bluetooth yok")
            return
        }
        if (!scanner.isBluetoothEnabled) {
            _scan.value = FlipperScanState(message = "Bluetooth kapalı: açmak için aşağıdan Bluetooth ayarlarını açın")
            return
        }
        if (locationServiceBlocksScan()) {
            _scan.value = FlipperScanState(message = "Konum servisi kapalı: Android 11 ve altında Bluetooth taraması için açılmalı")
            return
        }
        _scan.value = FlipperScanState(scanning = true)
        log.info("FLIPPER", "Flipper Zero taraması başladı")
        scanJob = scope.launch {
            // 45 sn sonra tarama kendiliğinden biter (pil ve ısınma için)
            val timeout = launch {
                delay(SCAN_MS)
                val devices = _scan.value.devices
                stopScan()
                _scan.value = FlipperScanState(
                    devices = devices,
                    message = if (devices.isEmpty()) "Flipper bulunamadı. Flipper'da Ayarlar > Bluetooth açık mı? Yaklaştırıp yeniden tarayın" else null,
                )
            }
            scanner.scan()
                .catch { e -> _scan.value = FlipperScanState(devices = _scan.value.devices, message = e.message ?: "Tarama hatası") }
                .collect { list -> _scan.value = FlipperScanState(scanning = true, devices = list) }
            timeout.cancel()
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        _scan.value = _scan.value.copy(scanning = false)
    }

    fun connect(device: FlipperDevice) {
        stopScan()
        client.connect(device.address, device.name)
    }

    /** Hata sonrası son Flipper'a tekrar bağlanır. */
    fun retry() {
        stopScan()
        client.reconnect()
    }

    /** Android'deki eşleşmeyi siler ve aynı Flipper ile yeniden eşleşip bağlanır. */
    fun forgetAndRepair(): Boolean {
        val addr = connection.value.address ?: return false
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
