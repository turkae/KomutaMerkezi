package com.komuta.merkezi.data.marauder

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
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

    override fun devicePresent(): Boolean = manager?.let { pick(it.deviceList.values) } != null

    // Bilerek withContext yok: açma biter bitmez iptal gelirse port sahipsiz kalmasın
    override suspend fun open(listener: MarauderLinkListener): MarauderLink {
        val um = manager ?: throw IllegalStateException("Bu telefonda USB host desteği yok")
        // Donanım OTG desteklemiyorsa cihaz asla listede görünmez; "kabloyu tak" demek yanıltıcı olur
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)) {
            throw IllegalStateException(
                "Bu telefon USB host (OTG) donanımını desteklemiyor; kart kabloyla hiçbir zaman bağlanamaz. " +
                    "Flipper Bluetooth ile uzaktan kontrol edilebilir ama Marauder kartı yalnız USB köprüsünden konuşur",
            )
        }
        val seen = um.deviceList.values
        val device = pick(seen) ?: throw IllegalStateException(
            if (seen.isEmpty()) {
                "USB seri cihaz bulunamadı (hiçbir USB cihazı görünmüyor). Flipper'ı veri kablosuyla telefona takın; " +
                    "kablo doğru takılıysa birkaç saniye bekleyip 'Şimdi yeniden dene'ye dokunun"
            } else {
                "USB'de ${seen.size} cihaz var ama Flipper'ın seri arayüzü (VID 0483:5740 ya da CDC) yok: " +
                    seen.joinToString { "%04x:%04x".format(it.vendorId, it.productId) } +
                    ". Flipper'da GPIO > USB-UART Bridge açık mı kontrol edin"
            },
        )
        if (!um.hasPermission(device)) {
            listener.onPermissionPrompt()
            when (requestPermission(um, device)) {
                true -> {}
                false -> throw UsbDeniedException()
                null -> throw UsbDeniedException("İzin penceresi yanıtsız kaldı. Tekrar denemek için dokunun")
            }
        }
        return openPort(um, device, listener)
    }

    private fun pick(devices: Collection<UsbDevice>): UsbDevice? =
        devices.firstOrNull { it.vendorId == FLIPPER_VID && it.productId == FLIPPER_PID }
            ?: devices.firstOrNull { d -> (0 until d.interfaceCount).any { d.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_CDC_DATA } }

    /** true: verildi, false: reddedildi, null: süre doldu. */
    private suspend fun requestPermission(um: UsbManager, device: UsbDevice): Boolean? {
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
            withTimeoutOrNull(60_000) { answer.await() }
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
        return Port(context, um, device, connection, claimed, inEp, outEp, listener)
    }

    private class Port(
        private val context: Context,
        private val um: UsbManager,
        private val device: UsbDevice,
        private val connection: UsbDeviceConnection,
        private val claimed: List<UsbInterface>,
        input: UsbEndpoint,
        private val output: UsbEndpoint,
        listener: MarauderLinkListener,
    ) : MarauderLink {
        private val closed = AtomicBoolean(false)
        /** Yazma sürerken arayüz bırakılmasın. */
        private val writeLock = Any()
        private val reported = AtomicBoolean(false)

        /** Kablo çıkınca okuma hatasını beklemeden haber verir. */
        private val detach = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val gone = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                if (gone?.deviceName == device.deviceName) unplugged(listener)
            }
        }

        init {
            val filter = IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED)
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(detach, filter, Context.RECEIVER_EXPORTED)
            else context.registerReceiver(detach, filter)
        }

        private fun unplugged(listener: MarauderLinkListener) {
            if (!closed.get() && reported.compareAndSet(false, true)) listener.onClosed("USB kablosu çıkarıldı ya da köprü kapandı")
        }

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
                    unplugged(listener)
                    break
                }
            }
        }

        override fun write(bytes: ByteArray): Boolean = synchronized(writeLock) {
            var sent = 0
            while (sent < bytes.size && !closed.get()) {
                val chunk = bytes.copyOfRange(sent, minOf(bytes.size, sent + output.maxPacketSize))
                val n = connection.bulkTransfer(output, chunk, chunk.size, 1_000)
                if (n <= 0) return@synchronized false
                sent += n
            }
            sent == bytes.size
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            runCatching { context.unregisterReceiver(detach) }
            // Okuma en geç 200 ms, süren yazma parçası en geç 1 sn içinde döner
            if (Thread.currentThread() !== reader) runCatching { reader.join(500) }
            synchronized(writeLock) {
                claimed.forEach { runCatching { connection.releaseInterface(it) } }
                connection.close()
            }
        }
    }

    private companion object {
        const val FLIPPER_VID = 0x0483
        const val FLIPPER_PID = 0x5740
    }
}
