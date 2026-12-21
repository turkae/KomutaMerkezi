package com.komuta.merkezi.flipper

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class FlipperDevice(
    val name: String,
    val address: String,
    val rssi: Int?,
    val bonded: Boolean,
)

/** Çevredeki Flipper Zero cihazlarını gerçek BLE taramasıyla bulur. */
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

    /** Bulunan Flipper listesini (adres bazında tekilleştirilmiş) yayınlar. */
    fun scan(): Flow<List<FlipperDevice>> = callbackFlow {
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null) {
            close(IllegalStateException("Bluetooth kapalı ya da kullanılamıyor"))
            return@callbackFlow
        }
        val found = LinkedHashMap<String, FlipperDevice>()
        bondedFlippers().forEach { found[it.address] = it }
        trySend(found.values.toList())

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.scanRecord?.deviceName ?: result.device.name
                val hasSerial = result.scanRecord?.serviceUuids?.any { it.uuid == FlipperUuids.SERIAL_SERVICE } == true
                val isFlipper = name?.startsWith("Flipper", ignoreCase = true) == true || hasSerial
                if (!isFlipper) return
                found[result.device.address] = FlipperDevice(
                    name = name ?: "Flipper",
                    address = result.device.address,
                    rssi = result.rssi,
                    bonded = result.device.bondState == android.bluetooth.BluetoothDevice.BOND_BONDED,
                )
                trySend(found.values.toList())
            }

            override fun onScanFailed(errorCode: Int) {
                close(IllegalStateException("BLE tarama hatası: $errorCode"))
            }
        }
        try {
            scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
        } catch (e: SecurityException) {
            close(e)
        }
        awaitClose {
            try {
                scanner.stopScan(callback)
            } catch (_: Exception) {
            }
        }
    }
}
