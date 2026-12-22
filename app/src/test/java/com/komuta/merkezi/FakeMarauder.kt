package com.komuta.merkezi

import com.komuta.merkezi.data.marauder.MarauderLink
import com.komuta.merkezi.data.marauder.MarauderLinkListener
import com.komuta.merkezi.data.marauder.MarauderLinkOpener
import com.komuta.merkezi.data.marauder.UsbDeniedException
import java.util.concurrent.CopyOnWriteArrayList

/** Kart yerine geçer: komutu yankılar, Marauder'ın cevap biçiminde yanıtlar. Yalnız testte. */
class FakeMarauder : MarauderLinkOpener {
    val sent = CopyOnWriteArrayList<String>()
    @Volatile var silent = false
    @Volatile var failOpen: String? = null
    @Volatile var denyOpen = false
    @Volatile var attempts = 0
    @Volatile var opens = 0
    @Volatile private var listener: MarauderLinkListener? = null

    override suspend fun open(listener: MarauderLinkListener): MarauderLink {
        attempts++
        if (denyOpen) throw UsbDeniedException()
        failOpen?.let { throw IllegalStateException(it) }
        opens++
        this.listener = listener
        return object : MarauderLink {
            override fun write(bytes: ByteArray): Boolean {
                val line = String(bytes).trimEnd('\n')
                sent += line
                if (!silent) reply(line)
                return true
            }

            override fun close() {}
        }
    }

    fun emit(text: String) {
        val b = text.toByteArray()
        listener?.onBytes(b, b.size)
    }

    fun unplug() = listener?.onClosed("USB kablosu çıkarıldı")

    private fun reply(line: String) {
        emit("#$line\r\n")
        when {
            line == "info" -> emit("Firmware: Marauder\r\nVersion: v1.22.0\r\nHardware: Flipper Zero Dev Board\r\n")
            line.startsWith("stopscan") -> emit("Stopping WiFi tran/recv\r\n")
            line == "sniffbeacon" -> emit("StartingBeacon sniff. Stop with stopscan\r\n-50 Ch: 1 a4:2b:8c:01:02:03 ESSID: Ev Agim\r\n")
            line == "list -a" -> emit("[0][CH:1] Ev Agim -50\r\n0 selected\r\n")
            line.startsWith("join") -> emit("Using SSID: Ev Agim\r\nConnecting to WiFi..\r\nIP address: 192.168.1.50\r\n")
        }
        emit("> ")
    }
}
