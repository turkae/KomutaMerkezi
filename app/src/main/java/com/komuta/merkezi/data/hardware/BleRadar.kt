package com.komuta.merkezi.data.hardware

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import com.komuta.merkezi.data.log.LogBus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.pow

data class BleDevice(
    val address: String,
    val name: String,
    val rssi: Int,
    val txPower: Int?,
    val distanceM: Double,
    val lastSeenMs: Long,
    val connectable: Boolean,
    /** Üretici verisinden çıkan şirket kimliği (varsa). */
    val manufacturerId: Int?,
)

data class BondedBleDevice(val name: String, val address: String, val typeLabel: String)

data class BleRadarState(
    val devices: List<BleDevice> = emptyList(),
    val scanning: Boolean = false,
    val message: String? = null,
    val newDeviceCounter: Int = 0,
)

/** Gerçek BluetoothLeScanner ile çevredeki BLE cihazlarını bulur; RSSI'dan mesafe tahmin eder. */
@SuppressLint("MissingPermission")
class BleRadar(private val context: Context, private val log: LogBus) {
    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    /** Telefonla eşleşmiş (kayıtlı) tüm Bluetooth cihazları — yalnızca bilgi amaçlı liste. */
    fun bondedDevices(): List<BondedBleDevice> = try {
        adapter?.bondedDevices.orEmpty().map { d ->
            val type = when (d.bluetoothClass?.deviceClass) {
                android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET,
                android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES -> "Kulaklık"
                android.bluetooth.BluetoothClass.Device.PHONE_SMART -> "Telefon"
                android.bluetooth.BluetoothClass.Device.WEARABLE_WRIST_WATCH -> "Akıllı Saat"
                android.bluetooth.BluetoothClass.Device.COMPUTER_LAPTOP -> "Bilgisayar"
                android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO -> "Araç"
                else -> when (d.type) {
                    android.bluetooth.BluetoothDevice.DEVICE_TYPE_LE -> "BLE Cihaz"
                    android.bluetooth.BluetoothDevice.DEVICE_TYPE_CLASSIC -> "Klasik BT"
                    else -> "Cihaz"
                }
            }
            BondedBleDevice(d.name ?: "Bilinmeyen", d.address, type)
        }.sortedBy { it.name.lowercase() }
    } catch (_: SecurityException) {
        emptyList()
    }

    private val _state = MutableStateFlow(BleRadarState())
    val state: StateFlow<BleRadarState> = _state.asStateFlow()
    private val seen = LinkedHashMap<String, BleDevice>()
    private var callback: ScanCallback? = null

    private fun distance(rssi: Int, tx: Int?): Double {
        val ref = tx ?: -59
        return 10.0.pow((ref - rssi) / (10.0 * 2.0))
    }

    fun start() {
        if (callback != null) return
        val a = adapter
        if (a == null) {
            _state.value = BleRadarState(message = "Bu cihazda Bluetooth yok")
            return
        }
        if (!a.isEnabled) {
            _state.value = BleRadarState(message = "Bluetooth kapalı - ayarlardan açın")
            return
        }
        val scanner = a.bluetoothLeScanner
        if (scanner == null) {
            _state.value = BleRadarState(message = "BLE tarayıcı kullanılamıyor")
            return
        }
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) = handle(result)
            override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach(::handle)
            override fun onScanFailed(errorCode: Int) {
                callback = null
                _state.value = _state.value.copy(scanning = false, message = "BLE tarama hatası ($errorCode)")
                log.error("BLE", "Tarama başlatılamadı: kod $errorCode")
            }
        }
        try {
            scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
            callback = cb
            seen.clear()
            _state.value = BleRadarState(scanning = true)
            log.ok("BLE", "Radar taraması başladı")
        } catch (e: SecurityException) {
            _state.value = BleRadarState(message = "Bluetooth izni verilmedi")
        }
    }

    fun stop() {
        val cb = callback ?: return
        try {
            adapter?.bluetoothLeScanner?.stopScan(cb)
        } catch (_: Exception) {
        }
        callback = null
        _state.value = _state.value.copy(scanning = false)
        log.info("BLE", "Radar taraması durdu")
    }

    private fun handle(r: ScanResult) {
        val now = System.currentTimeMillis()
        val tx = if (r.txPower != ScanResult.TX_POWER_NOT_PRESENT && r.txPower != 127) r.txPower else null
        val name = r.scanRecord?.deviceName ?: try { r.device.name } catch (_: SecurityException) { null } ?: "(adsız)"
        val mfg = r.scanRecord?.manufacturerSpecificData?.let { if (it.size() > 0) it.keyAt(0) else null }
        val isNew = !seen.containsKey(r.device.address)
        seen[r.device.address] = BleDevice(
            address = r.device.address,
            name = name,
            rssi = r.rssi,
            txPower = tx,
            distanceM = distance(r.rssi, tx),
            lastSeenMs = now,
            connectable = r.isConnectable,
            manufacturerId = mfg,
        )
        seen.entries.removeAll { now - it.value.lastSeenMs > STALE_MS }
        val list = seen.values.sortedByDescending { it.rssi }
        _state.value = _state.value.copy(
            devices = list,
            message = null,
            newDeviceCounter = _state.value.newDeviceCounter + if (isNew) 1 else 0,
        )
        if (isNew) log.info("BLE", "Yeni cihaz ${r.device.address} ${r.rssi}dBm")
    }

    private companion object { const val STALE_MS = 12_000L }
}
