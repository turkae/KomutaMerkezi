package com.komuta.merkezi.data.hardware

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import com.komuta.merkezi.data.log.LogBus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class WifiNetwork(
    val ssid: String,
    val bssid: String,
    val rssi: Int,
    val frequencyMhz: Int,
    val channel: Int,
    val band: String,
    val security: String,
    val widthMhz: Int?,
    val capabilities: String,
)

data class WifiScanState(
    val networks: List<WifiNetwork> = emptyList(),
    val scanning: Boolean = false,
    val wifiEnabled: Boolean = true,
    val message: String? = null,
    val lastScanMs: Long = 0,
)

/** Android WifiManager ile gerçek WiFi taraması: RSSI, kanal, güvenlik analizi. */
private const val LOCATION_OFF = "Konum kapalı: Android WiFi ağlarını gizliyor. Hızlı ayarlardan Konum'u açıp OK ile tekrar tarayın"

class WifiScanner(private val context: Context, private val log: LogBus) {
    private val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val _state = MutableStateFlow(WifiScanState())
    val state: StateFlow<WifiScanState> = _state.asStateFlow()
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            val ok = intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, true)
            publish(if (ok) null else "Tarama sonucu güncellenemedi, önbellek gösteriliyor")
            log.ok("WIFI", "Tarama tamamlandı: ${_state.value.networks.size} ağ")
        }
    }

    fun start() {
        if (registered) return
        context.registerReceiver(receiver, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION))
        registered = true
    }

    fun stop() {
        if (!registered) return
        try {
            context.unregisterReceiver(receiver)
        } catch (_: IllegalArgumentException) {
        }
        registered = false
        _state.value = _state.value.copy(scanning = false)
    }

    @Suppress("DEPRECATION")
    fun scan() {
        val w = wifi
        if (w == null) {
            _state.value = _state.value.copy(message = "Bu cihazda WiFi yok", wifiEnabled = false)
            return
        }
        if (!w.isWifiEnabled) {
            _state.value = _state.value.copy(message = "WiFi kapalı - ayarlardan açın", wifiEnabled = false, scanning = false)
            return
        }
        if (locationOff()) {
            _state.value = _state.value.copy(message = LOCATION_OFF, wifiEnabled = true, scanning = false)
            return
        }
        start()
        val started = try { w.startScan() } catch (e: SecurityException) { false }
        if (started) {
            _state.value = _state.value.copy(scanning = true, message = null, wifiEnabled = true)
            log.info("WIFI", "Tarama başlatıldı")
        } else {
            publish("Android tarama sıklığını sınırladı; son sonuçlar gösteriliyor")
            log.warn("WIFI", "Tarama kısıtlandı, önbellek okundu")
        }
    }

    /** Konum kapalıyken Android WiFi tarama sonuçlarını hata vermeden boş döndürür. */
    private fun locationOff(): Boolean = Build.VERSION.SDK_INT >= 28 &&
        context.getSystemService(android.location.LocationManager::class.java)?.isLocationEnabled == false

    private fun publish(message: String?) {
        val w = wifi ?: return
        val results = try { w.scanResults } catch (e: SecurityException) {
            _state.value = _state.value.copy(scanning = false, message = "WiFi izni verilmedi")
            return
        }
        val nets = results.map(::toNetwork).sortedByDescending { it.rssi }
        _state.value = WifiScanState(nets, false, w.isWifiEnabled, message, System.currentTimeMillis())
    }

    private fun toNetwork(r: ScanResult): WifiNetwork {
        val ssid = if (Build.VERSION.SDK_INT >= 33) {
            r.wifiSsid?.toString()?.trim('"')?.takeIf { it.isNotEmpty() }
        } else {
            @Suppress("DEPRECATION") r.SSID?.takeIf { it.isNotEmpty() }
        } ?: "(gizli ağ)"
        val width = if (Build.VERSION.SDK_INT >= 23) {
            when (r.channelWidth) {
                ScanResult.CHANNEL_WIDTH_20MHZ -> 20
                ScanResult.CHANNEL_WIDTH_40MHZ -> 40
                ScanResult.CHANNEL_WIDTH_80MHZ -> 80
                ScanResult.CHANNEL_WIDTH_160MHZ -> 160
                ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 160
                else -> null
            }
        } else null
        return WifiNetwork(
            ssid = ssid,
            bssid = r.BSSID ?: "??",
            rssi = r.level,
            frequencyMhz = r.frequency,
            channel = channelOf(r.frequency),
            band = when {
                r.frequency < 3000 -> "2.4 GHz"
                r.frequency < 5900 -> "5 GHz"
                else -> "6 GHz"
            },
            security = securityOf(r.capabilities.orEmpty()),
            widthMhz = width,
            capabilities = r.capabilities.orEmpty(),
        )
    }

    companion object {
        fun channelOf(freq: Int): Int = when {
            freq == 2484 -> 14
            freq in 2412..2472 -> (freq - 2407) / 5
            freq in 5000..5895 -> (freq - 5000) / 5
            freq >= 5955 -> (freq - 5950) / 5
            else -> 0
        }

        fun securityOf(caps: String): String = when {
            caps.contains("SAE") || caps.contains("WPA3") -> "WPA3"
            caps.contains("WPA2") || caps.contains("RSN") -> "WPA2"
            caps.contains("WPA") -> "WPA"
            caps.contains("WEP") -> "WEP"
            caps.contains("OWE") -> "OWE"
            else -> "AÇIK"
        }
    }
}
