package com.komuta.merkezi.data.devboard

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.Closeable
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

data class DevboardInfo(
    val version: String,
    val buildDate: String,
    val idfVersion: String,
    val model: String,
    val freeHeap: Long,
    val ip: String,
    val mac: String,
)

data class DevboardNetwork(val ssid: String, val channel: Int, val rssi: Int, val auth: String)

data class DevboardSettings(
    val apSsid: String,
    val apPass: String,
    val staSsid: String,
    val staPass: String,
    val hostname: String,
    /** "AP", "STA" ya da "Disabled" */
    val wifiMode: String,
    /** "BM" (Black Magic) ya da "DAP" (DAPLink) */
    val usbMode: String,
) {
    fun toJson(): String = JSONObject()
        .put("ap_ssid", apSsid).put("ap_pass", apPass)
        .put("sta_ssid", staSsid).put("sta_pass", staPass)
        .put("wifi_mode", wifiMode).put("usb_mode", usbMode)
        .put("hostname", hostname)
        .toString()

    /** Kartın kabul etmeyeceği durumlar; sorun yoksa null. */
    fun problem(): String? = when {
        apSsid.isEmpty() || apSsid.length > 32 -> "Erişim noktası adı 1-32 karakter olmalı"
        apPass.isNotEmpty() && apPass.length !in 8..63 -> "Erişim noktası parolası boş ya da 8-63 karakter olmalı"
        hostname.isEmpty() -> "Cihaz adı boş olamaz"
        // Ürün yazılımı 256 bayttan kısa istek kabul eder
        toJson().toByteArray().size >= 256 -> "Ayarlar çok uzun: ad ya da parolaları kısaltın"
        else -> null
    }
}

/**
 * Flipper WiFi Devboard'un resmi yazılımı (flipperdevices/blackmagic-esp32-s2) ile konuşur:
 * HTTP API (80) ve seri port köprüsü (TCP 3456). Yalnız yerel ağ adreslerine bağlanır.
 */
class DevboardClient(
    private val context: Context,
    var httpPort: Int = 80,
    var uartPort: Int = 3456,
) {
    var host: String = DEFAULT_HOST

    /** İnternetsiz kart ağında Android trafiği mobil veriye kaçırmasın diye WiFi ağı seçilir. */
    @Suppress("DEPRECATION")
    private fun wifiNetwork(address: InetAddress): Network? {
        if (address.isLoopbackAddress) return null
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        return cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
    }

    private fun resolve(): InetAddress {
        val name = host.trim()
        if (name.isEmpty()) throw IOException("Adres boş")
        val address = InetAddress.getByName(name)
        if (!(address.isSiteLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress)) {
            throw IOException("Yalnız yerel ağdaki kart adresi kullanılabilir")
        }
        return address
    }

    private suspend fun request(path: String, body: String? = null, readTimeoutMs: Int = 5000): JSONObject =
        withContext(Dispatchers.IO) {
            val address = resolve()
            val url = URL("http", address.hostAddress, httpPort, path)
            val connection = (wifiNetwork(address)?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
            try {
                connection.connectTimeout = 3000
                connection.readTimeout = readTimeoutMs
                if (body != null) {
                    val bytes = body.toByteArray()
                    connection.requestMethod = "POST"
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.setFixedLengthStreamingMode(bytes.size)
                    connection.outputStream.use { it.write(bytes) }
                }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) throw IOException("Kart hata döndürdü ($code): ${text.take(120)}")
                JSONObject(text)
            } finally {
                connection.disconnect()
            }
        }

    suspend fun info(): DevboardInfo {
        val j = request("/api/v1/system/info")
        val ip = j.optLong("ip")
        val mac = j.optJSONArray("mac")
        return DevboardInfo(
            version = j.optString("firmware_version"),
            buildDate = j.optString("firmware_build_date"),
            idfVersion = j.optString("idf_version"),
            model = j.optString("model"),
            freeHeap = j.optJSONObject("heap")?.optLong("total_free_bytes") ?: 0,
            ip = (0..3).joinToString(".") { ((ip shr (8 * it)) and 0xFF).toString() },
            mac = if (mac == null) "" else (0 until mac.length()).joinToString(":") { "%02X".format(mac.getInt(it)) },
        )
    }

    /** Kartın kendi anteniyle yaptığı olağan ağ taraması, güçlüden zayıfa. */
    suspend fun networks(): List<DevboardNetwork> {
        val list = request("/api/v1/wifi/list", readTimeoutMs = 15_000).getJSONArray("net_list")
        return (0 until list.length()).map { i ->
            val n = list.getJSONObject(i)
            DevboardNetwork(n.optString("ssid"), n.optInt("channel"), n.optInt("rssi"), n.optString("auth"))
        }.sortedByDescending { it.rssi }
    }

    suspend fun led(red: Int, green: Int, blue: Int) {
        request("/api/v1/gpio/led", JSONObject().put("red", red).put("green", green).put("blue", blue).toString())
    }

    suspend fun reboot() {
        request("/api/v1/system/reboot", "{}")
    }

    suspend fun settings(): DevboardSettings {
        val j = request("/api/v1/wifi/get_credentials")
        return DevboardSettings(
            apSsid = j.optString("ap_ssid"), apPass = j.optString("ap_pass"),
            staSsid = j.optString("sta_ssid"), staPass = j.optString("sta_pass"),
            hostname = j.optString("hostname"),
            wifiMode = j.optString("wifi_mode", "AP"), usbMode = j.optString("usb_mode", "BM"),
        )
    }

    suspend fun saveSettings(settings: DevboardSettings) {
        settings.problem()?.let { throw IOException(it) }
        request("/api/v1/wifi/set_credentials", settings.toJson())
    }

    suspend fun baudRate(): Int = request("/api/v1/uart/get_config").optInt("bit_rate")

    /** 8 veri biti, eşlik yok, 1 dur biti. */
    suspend fun setBaudRate(baud: Int) {
        val body = JSONObject().put("bit_rate", baud).put("stop_bits", 0).put("parity", 0).put("data_bits", 8)
        request("/api/v1/uart/set_config", body.toString())
    }

    suspend fun openUart(): DevboardUart = withContext(Dispatchers.IO) {
        val address = resolve()
        val socket = wifiNetwork(address)?.socketFactory?.createSocket() ?: Socket()
        try {
            socket.connect(InetSocketAddress(address, uartPort), 3000)
        } catch (e: IOException) {
            socket.close()
            throw e
        }
        DevboardUart(socket)
    }

    companion object {
        const val DEFAULT_HOST = "192.168.4.1"
    }
}

/** Seri port köprüsüne açık bağlantı: karta bağlı hedef cihazın UART çıktısı okunur, komut yazılır. */
class DevboardUart(private val socket: Socket) : Closeable {
    /** Bağlantı kapanana kadar gelen baytları verir (bloklar; IO iş parçacığında çağrılır). */
    fun readLoop(onData: (String) -> Unit) {
        val buffer = ByteArray(1024)
        try {
            val input = socket.getInputStream()
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                onData(String(buffer, 0, n, Charsets.UTF_8))
            }
        } catch (e: IOException) {
            if (!socket.isClosed) throw e
        }
    }

    suspend fun sendLine(line: String) = withContext(Dispatchers.IO) {
        socket.getOutputStream().apply {
            write((line + "\r\n").toByteArray())
            flush()
        }
    }

    override fun close() = socket.close()
}
