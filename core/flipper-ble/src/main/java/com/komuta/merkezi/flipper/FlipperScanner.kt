package com.komuta.merkezi.flipper

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.hardware.usb.UsbManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class FlipperDevice(
    val name: String,
    val address: String,
    val rssi: Int?,
    val bonded: Boolean,
    /** USB kablosuyla bağlı Flipper ([address] = "usb:<cihaz yolu>"). */
    val usb: Boolean = false,
    /** Adı/servisi Flipper'a benziyor mu (tüm BLE cihazları gösterilirken false olabilir). */
    val likelyFlipper: Boolean = true,
)

/** Tarama anlık görüntüsü: bulunanlar, görülen toplam BLE cihaz sayısı ve BLE tarafı mesajı. */
data class FlipperScanSnapshot(
    val devices: List<FlipperDevice>,
    val bleSeen: Int,
    val bleMessage: String? = null,
)

/** Çevredeki Flipper Zero cihazlarını gerçek BLE taramasıyla, USB'ye takılı olanı USB host API'siyle bulur. */
@SuppressLint("MissingPermission")
class FlipperScanner(private val context: Context) {

    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    val isBluetoothAvailable: Boolean get() = adapter != null
    val isBluetoothEnabled: Boolean get() = adapter?.isEnabled == true

    fun bondedFlippers(): List<FlipperDevice> = try {
        adapter?.bondedDevices.orEmpty()
            .filter { it.name?.startsWith("Flipper", ignoreCase = true) == true }
            .map { FlipperDevice(it.name ?: "Flipper", it.address, null, true) }
    } catch (_: SecurityException) {
        emptyList()
    }

    /** USB'ye takılı Flipper Zero (STMicro 0483:5740, CDC seri). */
    fun usbFlippers(): List<FlipperDevice> {
        val um = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return emptyList()
        return um.deviceList.values
            .filter { it.vendorId == FlipperUsb.VID && it.productId == FlipperUsb.PID }
            .map {
                val n = try { it.productName } catch (_: Exception) { null }
                FlipperDevice("${n ?: "Flipper Zero"} (USB)", "usb:${it.deviceName}", null, false, usb = true)
            }
    }

    /** Flipper'a benzeyen bir tanıtım mı? Ad "Flipper…" ya da seri servis / Flipper renk UUID'si (0x3080-0x308F). */
    private fun looksLikeFlipper(name: String?, uuids: List<java.util.UUID>?): Boolean {
        if (name?.startsWith("Flipper", ignoreCase = true) == true) return true
        return uuids.orEmpty().any {
            it == FlipperUuids.SERIAL_SERVICE || it.toString().let { s -> s.startsWith("0000308") && s.endsWith("-0000-1000-8000-00805f9b34fb") }
        }
    }

    /**
     * Flipper listesini (adres bazında tekilleştirilmiş) yayınlar. USB her 1,5 sn yoklanır.
     * [showAll] açıksa adı olan tüm BLE cihazları da listelenir (Flipper beklenmedik adla yayın yapıyorsa seçilebilsin).
     */
    fun scan(showAll: Boolean, bleEnabled: Boolean): Flow<FlipperScanSnapshot> = callbackFlow {
        val found = LinkedHashMap<String, FlipperDevice>()
        val seen = HashSet<String>()
        var bleMessage: String? = if (bleEnabled) null else "Bluetooth kapalı: yalnızca USB aranıyor"
        var usb: List<FlipperDevice> = usbFlippers()

        fun publish() {
            trySend(FlipperScanSnapshot(usb + found.values.sortedByDescending { it.likelyFlipper }, seen.size, bleMessage))
        }
        if (bleEnabled) bondedFlippers().forEach { found[it.address] = it }
        publish()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                seen += result.device.address
                val name = result.scanRecord?.deviceName ?: try { result.device.name } catch (_: SecurityException) { null }
                val flipper = looksLikeFlipper(name, result.scanRecord?.serviceUuids?.map { it.uuid })
                if (flipper || (showAll && !name.isNullOrBlank())) {
                    found[result.device.address] = FlipperDevice(
                        name = name ?: "Flipper",
                        address = result.device.address,
                        rssi = result.rssi,
                        bonded = result.device.bondState == BluetoothDevice.BOND_BONDED,
                        likelyFlipper = flipper,
                    )
                }
                publish()
            }

            override fun onScanFailed(errorCode: Int) {
                bleMessage = "BLE tarama hatası ($errorCode): Bluetooth'u kapatıp açın"
                publish()
            }
        }
        val scanner = if (bleEnabled) adapter?.bluetoothLeScanner else null
        var started = false
        if (scanner != null) {
            try {
                scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
                started = true
            } catch (e: SecurityException) {
                bleMessage = "Bluetooth izni yok: yalnızca USB aranıyor"
                publish()
            }
        } else if (bleEnabled) {
            bleMessage = "Bluetooth tarayıcısı kullanılamıyor"
            publish()
        }
        launch {
            while (isActive) {
                delay(1500)
                val now = usbFlippers()
                if (now.map { it.address } != usb.map { it.address }) {
                    usb = now
                    publish()
                }
            }
        }
        awaitClose {
            if (started) {
                try {
                    scanner?.stopScan(callback)
                } catch (_: Exception) {
                }
            }
        }
    }
}

/** Flipper Zero USB kimliği (STMicroelectronics sanal seri port). */
object FlipperUsb {
    const val VID = 0x0483
    const val PID = 0x5740
}
