package com.komuta.merkezi

import com.komuta.merkezi.data.marauder.MarauderLink
import com.komuta.merkezi.data.marauder.MarauderLinkListener
import com.komuta.merkezi.data.marauder.MarauderLinkOpener
import com.komuta.merkezi.data.marauder.UsbDeniedException
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Kart yerine geçer: komutu yankılar, Marauder'ın cevap biçiminde yanıtlar. Yalnız testte. */
class FakeMarauder : MarauderLinkOpener {
    val sent = CopyOnWriteArrayList<String>()
    @Volatile var silent = false
    @Volatile var present = true
    @Volatile var writeFails = false
    /** Doluysa yazma bu açılana kadar sürer (devam eden yazma). */
    @Volatile var writeGate: CountDownLatch? = null
    @Volatile var closeDelayMs = 0L
    /** Portların açılış/kapanış sırası. */
    val events = CopyOnWriteArrayList<String>()
    /** Doluysa açma, izin penceresi açıkmış gibi bu tamamlanana kadar bekler. */
    @Volatile var gate: CompletableDeferred<Unit>? = null
    @Volatile var closes = 0
    /** Doluysa komut yankısından ÖNCE gönderilir (önceki komuttan geç kalan satır). */
    @Volatile var beforeEcho: ((String) -> String?)? = null
    /** Doluysa komut yankısından sonra normal cevap yerine bu gönderilir. */
    @Volatile var script: ((String) -> String?)? = null
    @Volatile var failOpen: String? = null
    @Volatile var denyOpen = false
    @Volatile var attempts = 0
    @Volatile var opens = 0
    @Volatile var listener: MarauderLinkListener? = null
        private set

    override fun devicePresent(): Boolean = present

    override suspend fun open(listener: MarauderLinkListener): MarauderLink {
        attempts++
        gate?.let {
            listener.onPermissionPrompt()
            it.await()
        }
        if (denyOpen) throw UsbDeniedException()
        failOpen?.let { throw IllegalStateException(it) }
        events += "open"
        opens++
        this.listener = listener
        return object : MarauderLink {
            override fun write(bytes: ByteArray): Boolean {
                val line = String(bytes).trimEnd('\n')
                if (writeFails) return false
                writeGate?.await(3, TimeUnit.SECONDS)
                sent += line
                if (!silent) reply(line)
                return true
            }

            override fun close() {
                Thread.sleep(closeDelayMs)
                events += "close"
                closes++
            }
        }
    }

    fun emit(text: String) {
        val b = text.toByteArray()
        listener?.onBytes(b, b.size)
    }

    fun unplug() = listener?.onClosed("USB kablosu çıkarıldı")

    private fun reply(line: String) {
        beforeEcho?.invoke(line)?.let(::emit)
        emit("#$line\r\n")
        script?.invoke(line)?.let {
            emit(it)
            emit("> ")
            return
        }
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
