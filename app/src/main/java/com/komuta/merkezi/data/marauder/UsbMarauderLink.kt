package com.komuta.merkezi.data.marauder

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * USB CDC seri hattı. Beklenen yol: telefon (USB host) -> Flipper "USB-UART Bridge" (CDC, 115200) ->
 * Flipper 13/14 pinleri -> Devboard'daki Marauder. Başka bir CDC seri cihazı da açılabilir.
 */
class UsbMarauderOpener(context: Context) : MarauderLinkOpener {
    private val context = context.applicationContext
    private val manager = this.context.getSystemService(Context.USB_SERVICE) as? UsbManager

    override suspend fun open(listener: MarauderLinkListener): MarauderLink = withContext(Dispatchers.IO) {
        val um = manager ?: throw IllegalStateException("Bu telefonda USB host desteği yok")
        val device = pick(um.deviceList.values) ?: throw IllegalStateException(
            "USB seri cihaz bulunamadı. Flipper'ı veri kablosuyla telefona takın (USB-C - USB-C ya da OTG)",
        )
        if (!um.hasPermission(device) && !requestPermission(um, device)) {
            throw UsbDeniedException()
        }
        openPort(um, device, listener)
    }

    private fun pick(devices: Collection<UsbDevice>): UsbDevice? =
        devices.firstOrNull { it.vendorId == FLIPPER_VID && it.productId == FLIPPER_PID }
            ?: devices.firstOrNull { d -> (0 until d.interfaceCount).any { d.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_CDC_DATA } }

    private suspend fun requestPermission(um: UsbManager, device: UsbDevice): Boolean {
        val answer = CompletableDeferred<Boolean>()
        val action = "${context.packageName}.MARAUDER_USB"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                answer.complete(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false))
            }
        }
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED)
        else context.registerReceiver(receiver, IntentFilter(action))
        return try {
            val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            um.requestPermission(device, PendingIntent.getBroadcast(context, 1, Intent(action).setPackage(context.packageName), flags))
            withTimeoutOrNull(60_000) { answer.await() } == true
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    private fun openPort(um: UsbManager, device: UsbDevice, listener: MarauderLinkListener): MarauderLink {
        val interfaces = (0 until device.interfaceCount).map(device::getInterface)
        // Köprü kanal 0'da tek CDC açar. İki CDC varsa (kanal 1 köprü) sonuncusu seçilir: kanal 0 CLI'dır.
        val data = interfaces.lastOrNull { it.interfaceClass == UsbConstants.USB_CLASS_CDC_DATA }
            ?: throw IllegalStateException("Cihazda seri (CDC) arayüzü yok")
        val control = interfaces.lastOrNull { it.interfaceClass == UsbConstants.USB_CLASS_COMM && it.id < data.id }
        var input: UsbEndpoint? = null
        var output: UsbEndpoint? = null
        for (i in 0 until data.endpointCount) {
            val e = data.getEndpoint(i)
            if (e.type != UsbConstants.USB_ENDPOINT_XFER_BULK) continue
            if (e.direction == UsbConstants.USB_DIR_IN) input = e else output = e
        }
        val inEp = input ?: throw IllegalStateException("USB okuma uç noktası yok")
        val outEp = output ?: throw IllegalStateException("USB yazma uç noktası yok")

        val connection = um.openDevice(device) ?: throw IllegalStateException("USB cihazı açılamadı")
        val claimed = ArrayList<UsbInterface>()
        if (control != null && connection.claimInterface(control, true)) claimed += control
        if (!connection.claimInterface(data, true)) {
            connection.close()
            throw IllegalStateException("USB arayüzü alınamadı: başka bir uygulama (ya da Flipper bağlantısı) kullanıyor")
        }
        claimed += data
        val controlId = control?.id ?: 0
        // 115200 8N1; köprü hızı "Host" modunda bu ayardan alır. Sonra DTR + RTS
        val coding = byteArrayOf(0x00, 0xC2.toByte(), 0x01, 0x00, 0x00, 0x00, 0x08)
        connection.controlTransfer(0x21, 0x20, 0, controlId, coding, coding.size, 500)
        connection.controlTransfer(0x21, 0x22, 0x03, controlId, null, 0, 500)
        return Port(um, device, connection, claimed, inEp, outEp, listener)
    }

    private class Port(
        private val um: UsbManager,
        private val device: UsbDevice,
        private val connection: UsbDeviceConnection,
        private val claimed: List<UsbInterface>,
        input: UsbEndpoint,
        private val output: UsbEndpoint,
        listener: MarauderLinkListener,
    ) : MarauderLink {
        private val closed = AtomicBoolean(false)

        private val reader = thread(name = "marauder-usb", isDaemon = true) {
            val buffer = ByteArray(4096)
            var misses = 0
            while (!closed.get()) {
                val n = connection.bulkTransfer(input, buffer, buffer.size, 200)
                if (n > 0) {
                    misses = 0
                    listener.onBytes(buffer, n)
                } else if (n < 0 && ++misses % 5 == 0 && um.deviceList[device.deviceName] == null) {
                    // Zaman aşımı da -1 döner; kopma yalnız cihaz listeden düştüyse sayılır
                    if (!closed.get()) listener.onClosed("USB kablosu çıkarıldı ya da köprü kapandı")
                    break
                }
            }
        }

        override fun write(bytes: ByteArray): Boolean {
            var sent = 0
            while (sent < bytes.size && !closed.get()) {
                val chunk = bytes.copyOfRange(sent, minOf(bytes.size, sent + output.maxPacketSize))
                val n = connection.bulkTransfer(output, chunk, chunk.size, 1_000)
                if (n <= 0) return false
                sent += n
            }
            return sent == bytes.size
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            if (Thread.currentThread() !== reader) runCatching { reader.join(500) }
            claimed.forEach { runCatching { connection.releaseInterface(it) } }
            connection.close()
        }
    }

    private companion object {
        const val FLIPPER_VID = 0x0483
        const val FLIPPER_PID = 0x5740
    }
}
