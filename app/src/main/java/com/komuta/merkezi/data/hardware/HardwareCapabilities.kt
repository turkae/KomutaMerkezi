package com.komuta.merkezi.data.hardware

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.ConsumerIrManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.Build

/** Cihazdaki gerçek donanım yeteneklerinin anlık görüntüsü. */
data class Capabilities(
    val model: String,
    val androidVersion: String,
    val sdk: Int,
    val hasBle: Boolean,
    val bluetoothOn: Boolean,
    val hasNfc: Boolean,
    val nfcOn: Boolean,
    val hasIr: Boolean,
    val hasFlash: Boolean,
    val hasWifi: Boolean,
    val wifiOn: Boolean,
    val locationOn: Boolean,
)

class HardwareCapabilities(private val context: Context) {

    fun snapshot(): Capabilities {
        val pm = context.packageManager
        val bt = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        val nfc = NfcAdapter.getDefaultAdapter(context)
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val loc = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val ir = context.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager
        return Capabilities(
            model = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            androidVersion = Build.VERSION.RELEASE,
            sdk = Build.VERSION.SDK_INT,
            hasBle = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) && bt != null,
            bluetoothOn = try { bt?.isEnabled == true } catch (_: SecurityException) { false },
            hasNfc = nfc != null,
            nfcOn = nfc?.isEnabled == true,
            hasIr = ir?.hasIrEmitter() == true,
            hasFlash = flashCameraId() != null,
            hasWifi = wifi != null,
            wifiOn = wifi?.isWifiEnabled == true,
            // isLocationEnabled Android 9 ile geldi; öncesinde sağlayıcılara bakılır
            locationOn = loc?.let {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.isLocationEnabled
                else it.isProviderEnabled(LocationManager.GPS_PROVIDER) || it.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            } == true,
        )
    }

    fun flashCameraId(): String? = try {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        cm.cameraIdList.firstOrNull { id ->
            val c = cm.getCameraCharacteristics(id)
            c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    } catch (_: Exception) {
        null
    }
}
