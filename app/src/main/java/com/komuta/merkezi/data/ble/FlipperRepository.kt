package com.komuta.merkezi.data.ble

import android.content.Context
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
import kotlinx.coroutines.launch

data class FlipperScanState(
    val scanning: Boolean = false,
    val devices: List<FlipperDevice> = emptyList(),
    val message: String? = null,
)

/** Flipper Zero tarama + bağlantı yönetimi (uygulama katmanı için tek giriş noktası). */
class FlipperRepository(context: Context, private val scope: CoroutineScope, private val log: LogBus) {
    private val scanner = FlipperScanner(context)
    val client = FlipperClient(context, scope)

    val connection: StateFlow<FlipperConnectionState> = client.state
    val info: StateFlow<FlipperInfo?> = client.info

    private val _scan = MutableStateFlow(FlipperScanState())
    val scan: StateFlow<FlipperScanState> = _scan.asStateFlow()
    private var scanJob: Job? = null

    val bluetoothAvailable: Boolean get() = scanner.isBluetoothAvailable
    val bluetoothEnabled: Boolean get() = scanner.isBluetoothEnabled

    init {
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

    fun startScan() {
        if (scanJob?.isActive == true) return
        if (!scanner.isBluetoothAvailable) {
            _scan.value = FlipperScanState(message = "Bu cihazda Bluetooth yok")
            return
        }
        if (!scanner.isBluetoothEnabled) {
            _scan.value = FlipperScanState(message = "Bluetooth kapalı - ayarlardan açın")
            return
        }
        _scan.value = FlipperScanState(scanning = true)
        log.info("FLIPPER", "Flipper Zero taraması başladı")
        scanJob = scope.launch {
            scanner.scan()
                .catch { e -> _scan.value = FlipperScanState(devices = _scan.value.devices, message = e.message ?: "Tarama hatası") }
                .collect { list -> _scan.value = FlipperScanState(scanning = true, devices = list) }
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

    fun disconnect() = client.disconnect()
}
