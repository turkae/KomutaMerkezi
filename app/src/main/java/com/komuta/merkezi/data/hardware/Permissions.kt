package com.komuta.merkezi.data.hardware

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/** Cyberdeck izin ekranında gösterilen izin grupları. */
enum class PermissionGroup(val title: String, val reason: String) {
    BLUETOOTH("BLUETOOTH", "Flipper Zero bağlantısı ve BLE radar taraması için gerekli."),
    WIFI("WİFİ / KONUM", "Çevredeki WiFi ağlarını taramak için gerekli. Konum verisi cihazdan çıkmaz."),
}

class PermissionChecker(private val context: Context) {

    fun permissionsFor(group: PermissionGroup): List<String> = when (group) {
        PermissionGroup.BLUETOOTH ->
            if (Build.VERSION.SDK_INT >= 31) {
                listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                listOf(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        PermissionGroup.WIFI ->
            buildList {
                // Android 12+: tam konum, yaklaşık konumla birlikte istenmezse istek yok sayılabilir
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.NEARBY_WIFI_DEVICES)
            }
    }

    fun isGranted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun isGranted(group: PermissionGroup) = permissionsFor(group).all(::isGranted)

    fun missingPermissions(): List<String> =
        PermissionGroup.entries.flatMap { permissionsFor(it) }.distinct().filterNot(::isGranted)

    val allGranted: Boolean get() = missingPermissions().isEmpty()
    val bluetoothGranted: Boolean get() = isGranted(PermissionGroup.BLUETOOTH)
    val wifiGranted: Boolean get() = isGranted(PermissionGroup.WIFI)
}
