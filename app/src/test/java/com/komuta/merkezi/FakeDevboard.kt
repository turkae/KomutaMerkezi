package com.komuta.merkezi

import org.json.JSONObject
import java.io.Closeable
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import kotlin.concurrent.thread

/**
 * flipperdevices/blackmagic-esp32-s2 yazılımının HTTP API'sini (network-http.c) ve
 * seri port köprüsünü (network-uart.c) taklit eder. Seri porta yazılan satır geri yankılanır.
 */
class FakeDevboard : Closeable {
    private val http = ServerSocket(0)
    private val uart = ServerSocket(0)
    val httpPort: Int get() = http.localPort
    val uartPort: Int get() = uart.localPort

    val posts = Collections.synchronizedList(ArrayList<Pair<String, String>>())
    @Volatile var baud = 230400
    @Volatile var credentials = JSONObject()
        .put("ap_ssid", "blackmagic").put("ap_pass", "iamwitcher")
        .put("sta_ssid", "").put("sta_pass", "").put("hostname", "blackmagic")
        .put("wifi_mode", "AP").put("usb_mode", "BM")

    init {
        serve(http, ::handleHttp)
        serve(uart) { socket ->
            val input = socket.getInputStream()
            val buffer = ByteArray(256)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                socket.getOutputStream().write(buffer, 0, n)
            }
        }
    }

    private fun serve(server: ServerSocket, handler: (Socket) -> Unit) {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { socket.use { runCatching { handler(it) } } }
            }
        }
    }

    private fun handleHttp(socket: Socket) {
        val input = socket.getInputStream().buffered()
        fun line(): String = buildString {
            while (true) {
                val b = input.read()
                if (b < 0 || b == '\n'.code) break
                if (b != '\r'.code) append(b.toChar())
            }
        }
        val (method, path) = line().split(' ')
        var length = 0
        while (true) {
            val header = line()
            if (header.isEmpty()) break
            if (header.startsWith("Content-Length", true)) length = header.substringAfter(':').trim().toInt()
        }
        val body = ByteArray(length).also { var off = 0; while (off < length) off += input.read(it, off, length - off) }.decodeToString()
        if (method == "POST") posts += path to body
        val (code, reply) = route(method, path, body)
        val bytes = reply.toByteArray()
        socket.getOutputStream().apply {
            write("HTTP/1.1 $code X\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(bytes)
            flush()
        }
    }

    private fun route(method: String, path: String, body: String): Pair<Int, String> {
        val ok = 200 to """{"result": "OK"}"""
        return when ("$method $path") {
            "GET /api/v1/system/info" -> 200 to """{"idf_version":"v4.4","firmware_version":"0.4.1","firmware_build_date":"01-01-2026",
                "model":"ESP32-S2","heap":{"total_free_bytes":102400},"ip":${16951488L},"mac":[222,173,190,239,0,1]}"""
            "GET /api/v1/wifi/list" -> 200 to """{"net_list":[{"ssid":"Uzak","channel":11,"rssi":-80,"auth":"WPA2_PSK"},
                {"ssid":"Yakin","channel":1,"rssi":-40,"auth":"OPEN"}],"total":2}"""
            "POST /api/v1/gpio/led", "POST /api/v1/system/reboot" -> ok
            "GET /api/v1/uart/get_config" -> 200 to """{"bit_rate":$baud,"stop_bits":0,"parity":0,"data_bits":8}"""
            "POST /api/v1/uart/set_config" -> { baud = JSONObject(body).getInt("bit_rate"); ok }
            "GET /api/v1/wifi/get_credentials" -> 200 to credentials.toString(2)
            "POST /api/v1/wifi/set_credentials" -> {
                val json = JSONObject(body)
                val required = listOf("ap_ssid", "ap_pass", "sta_ssid", "sta_pass", "wifi_mode", "usb_mode", "hostname")
                if (body.toByteArray().size >= 256 || required.any { !json.has(it) }) 500 to """{"error": "bad request"}"""
                else { credentials = json; ok }
            }
            else -> 404 to """{"error": "not found"}"""
        }
    }

    override fun close() {
        http.close()
        uart.close()
    }
}
