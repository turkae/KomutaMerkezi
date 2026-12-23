package com.komuta.merkezi.data.hardware

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

data class SystemStats(
    val batteryPercent: Int,
    val batteryTempC: Float,
    val batteryVoltageV: Float,
    val charging: Boolean,
    val ramUsedPercent: Int,
    val ramUsedMb: Long,
    val ramTotalMb: Long,
    /** Bu uygulamanın toplam CPU kullanımı (tüm çekirdeklere göre %). */
    val appCpuPercent: Float,
    val cores: Int,
    val thermalStatus: String,
    /** Bağlı WiFi ağının RSSI değeri (dBm); bağlı değilse null. */
    val wifiRssi: Int?,
    val wifiSsid: String?,
    val uptimeSeconds: Long,
) {
    /** Sistem pil düzeyi vermezse (-1) sayı uydurulmaz. */
    val batteryText: String get() = if (batteryPercent >= 0) "%$batteryPercent" else "—"
}

/** Gerçek sistem verilerini saniyede bir okur. */
class SystemStatsSource(private val context: Context) {
    private val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val cores = Runtime.getRuntime().availableProcessors()

    fun flow(periodMs: Long = 1000): Flow<SystemStats> = flow {
        var lastCpu = Process.getElapsedCpuTime()
        var lastWall = SystemClock.elapsedRealtime()
        while (true) {
            val cpuNow = Process.getElapsedCpuTime()
            val wallNow = SystemClock.elapsedRealtime()
            val dWall = (wallNow - lastWall).coerceAtLeast(1)
            val cpu = ((cpuNow - lastCpu).toFloat() / dWall / cores * 100f).coerceIn(0f, 100f)
            lastCpu = cpuNow
            lastWall = wallNow
            emit(read(cpu))
            delay(periodMs)
        }
    }

    @Suppress("DEPRECATION")
    private fun read(cpu: Float): SystemStats {
        val battery: Intent? = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val mem = ActivityManager.MemoryInfo().also { activityManager.getMemoryInfo(it) }
        val totalMb = mem.totalMem / 1_048_576
        val usedMb = (mem.totalMem - mem.availMem) / 1_048_576
        val wifiInfo = try { wifiManager?.connectionInfo } catch (_: SecurityException) { null }
        val connected = wifiInfo != null && wifiInfo.networkId != -1 && wifiInfo.rssi > -127
        return SystemStats(
            batteryPercent = if (level >= 0) level * 100 / scale else -1,
            batteryTempC = (battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f,
            batteryVoltageV = (battery?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0) / 1000f,
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL,
            ramUsedPercent = if (totalMb > 0) (usedMb * 100 / totalMb).toInt() else 0,
            ramUsedMb = usedMb,
            ramTotalMb = totalMb,
            appCpuPercent = cpu,
            cores = cores,
            thermalStatus = thermal(),
            wifiRssi = if (connected) wifiInfo?.rssi else null,
            wifiSsid = if (connected) wifiInfo?.ssid?.trim('"')?.takeIf { it != "<unknown ssid>" } else null,
            uptimeSeconds = SystemClock.elapsedRealtime() / 1000,
        )
    }

    private fun thermal(): String {
        if (Build.VERSION.SDK_INT < 29) return "—"
        return when (powerManager.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "NORMAL"
            PowerManager.THERMAL_STATUS_LIGHT -> "HAFİF"
            PowerManager.THERMAL_STATUS_MODERATE -> "ORTA"
            PowerManager.THERMAL_STATUS_SEVERE -> "AĞIR"
            PowerManager.THERMAL_STATUS_CRITICAL -> "KRİTİK"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "ACİL"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "KAPANMA"
            else -> "—"
        }
    }
}
