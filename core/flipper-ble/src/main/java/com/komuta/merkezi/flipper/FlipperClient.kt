package com.komuta.merkezi.flipper

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.BroadcastReceiver
import android.app.PendingIntent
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
import com.komuta.merkezi.flipper.proto.FrameAssembler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class FlipperStatus { DISCONNECTED, BONDING, CONNECTING, DISCOVERING, READY, ERROR }

data class FlipperConnectionState(
    val status: FlipperStatus = FlipperStatus.DISCONNECTED,
    val deviceName: String? = null,
    val address: String? = null,
    val message: String? = null,
    /** Eşleşme bozuk görünüyor: "eşleşmeyi unut + yeniden eşleştir" önerilir. */
    val canForget: Boolean = false,
)

/** BLE üzerinden gelen/giden ham RPC baytları (hex dump ekranı için). */
class FlipperTraffic(val outgoing: Boolean, val bytes: ByteArray)

/**
 * Flipper Zero ile Serial-over-BLE (RPC / protobuf) konuşan GATT istemcisi.
 *
 * Gerçek eşleştirme (bonding), MTU pazarlığı, bildirim aboneliği, Flipper'ın akış denetimi (tampon boyutu),
 * istek/yanıt eşlemesi, bağlantı yeniden denemesi ve kopmada otomatik yeniden bağlanma içerir.
 */
@SuppressLint("MissingPermission")
class FlipperClient(private val context: Context, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(FlipperConnectionState())
    val state: StateFlow<FlipperConnectionState> = _state.asStateFlow()

    private val _info = MutableStateFlow<FlipperInfo?>(null)
    val info: StateFlow<FlipperInfo?> = _info.asStateFlow()

    private val _traffic = MutableSharedFlow<FlipperTraffic>(extraBufferCapacity = 64)
    val traffic: SharedFlow<FlipperTraffic> = _traffic.asSharedFlow()

    private val _frames = MutableSharedFlow<FlipperScreenFrame>(replay = 1, extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Ekran akışı kareleri ([startScreenStream] sonrası). */
    val screenFrames: SharedFlow<FlipperScreenFrame> = _frames.asSharedFlow()

    private val _counts = MutableStateFlow(0L to 0L)
    /** Oturum boyunca (gönderilen, alınan) bayt sayısı: RPC yanıt gelip gelmediğini ekrandan görmek için. */
    val byteCounts: StateFlow<Pair<Long, Long>> = _counts.asStateFlow()

    private val _infoError = MutableStateFlow<String?>(null)
    /** Cihaz bilgisi okunamadıysa nedeni. */
    val infoError: StateFlow<String?> = _infoError.asStateFlow()
    private var usbAttempt = 0
    private var readyAttempt = 0
    /** Süren bağlantı doğrulaması (ping). Yeni bağlantı kurulurken iptal edilir. */
    private var verifyJob: Job? = null
    /** Bildirim abonelikleri bu GATT üzerinde tamamlandı. */
    @Volatile private var subscribed = false
    private var cccdBusyRetries = 0
    private var cccdAuthRetries = 0

    private val _events = MutableStateFlow<List<String>>(emptyList())
    /** Bağlantı adımlarının son kayıtları (teşhis için ekranda ve günlükte gösterilir). */
    val events: StateFlow<List<String>> = _events.asStateFlow()

    private fun ev(text: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        _events.value = (_events.value + "$t $text").takeLast(12)
    }

    private var gatt: BluetoothGatt? = null
    private var triedExplicitBond = false

    // USB (CDC seri) taşıması
    private var usbConn: UsbDeviceConnection? = null
    private var usbIn: UsbEndpoint? = null
    private var usbOut: UsbEndpoint? = null
    private var usbIfaces: List<UsbInterface> = emptyList()
    private var usbReader: Job? = null
    private var usbReceiver: BroadcastReceiver? = null
    private var lastUsbName: String? = null
    @Volatile private var usbRpc = false
    private val usbRaw = ByteArrayOutputStream()
    private var target: BluetoothDevice? = null
    private var targetName: String = "Flipper"
    private var writeChar: BluetoothGattCharacteristic? = null
    private var notifyChar: BluetoothGattCharacteristic? = null
    private var flowChar: BluetoothGattCharacteristic? = null
    @Volatile private var mtu = 23
    private var bondReceiver: BroadcastReceiver? = null

    @Volatile private var userStopped = true
    private var attempts = 0
    private var timeoutJob: Job? = null
    private var stepJob: Job? = null
    private var retryJob: Job? = null
    private val discovering = AtomicBoolean(false)
    private var pendingCccd: ArrayDeque<BluetoothGattCharacteristic> = ArrayDeque()

    /** Flipper RX tamponunda boş yer (akış denetimi). */
    @Volatile private var freeBuffer = DEFAULT_BUFFER
    private val flowSignal = Channel<Unit>(Channel.CONFLATED)

    private val assembler = FrameAssembler()
    private val nextId = AtomicInteger(0)
    private val pending = ConcurrentHashMap<Int, Channel<RpcFrame>>()
    private val writeMutex = Mutex()
    private val writeResults = Channel<Int>(Channel.CONFLATED)

    val isReady: Boolean get() = _state.value.status == FlipperStatus.READY

    // ---- Bağlantı ----------------------------------------------------------------------------

    fun connect(address: String, displayName: String?) {
        teardown()
        userStopped = false
        attempts = 0
        readyAttempt = 0
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            fail("Bluetooth kapalı. Önce telefonun Bluetooth'unu açın.")
            return
        }
        val device = try {
            adapter.getRemoteDevice(address)
        } catch (e: IllegalArgumentException) {
            fail("Geçersiz cihaz adresi")
            return
        }
        try {
            targetName = displayName ?: device.name ?: "Flipper"
            target = device
            triedExplicitBond = false
            _events.value = emptyList()
            _counts.value = 0L to 0L
            _infoError.value = null
            ev("bağlanılıyor: $targetName ${device.address} (eşleşme: ${if (device.bondState == BluetoothDevice.BOND_BONDED) "var" else "yok"})")
            watchBond(device)
            // Resmi uygulama gibi: önce doğrudan GATT bağlantısı. Flipper şifreli özelliğe erişimde Android eşleşme (PIN) penceresini kendisi açar.
            openGatt(device, if (device.bondState == BluetoothDevice.BOND_BONDED) "GATT bağlanıyor" else "Bağlanılıyor; PIN istenirse Flipper ekranındaki kodu girin")
        } catch (e: SecurityException) {
            fail("Bluetooth izni verilmedi")
        }
    }

    /** Son bağlanılan Flipper'a yeniden bağlanır (hata sonrası "tekrar dene"). */
    fun reconnect() {
        lastUsbName?.let { if (_state.value.address?.startsWith("usb:") == true) { connectUsb(it, targetName); return } }
        val addr = target?.address ?: _state.value.address ?: return
        connect(addr, targetName)
    }

    fun disconnect() {
        userStopped = true
        teardown()
        _state.value = FlipperConnectionState()
    }

    /**
     * Android'deki eşleşmeyi siler (Flipper'da kayıt silinmişse eski anahtar bağlantıyı bozar).
     * Gizli API'dir; başarısızsa kullanıcı Android Bluetooth ayarlarından elle unutmalıdır.
     */
    fun forgetBond(address: String? = null): Boolean {
        val dev = try {
            if (address != null) {
                (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter?.getRemoteDevice(address)
            } else target
        } catch (_: Exception) {
            null
        } ?: return false
        return try {
            dev.javaClass.getMethod("removeBond").invoke(dev) as? Boolean ?: false
        } catch (_: Exception) {
            false
        }
    }

    /** Tüm GATT/zamanlayıcı/alıcı kaynaklarını bırakır (durum değiştirmez). */
    private fun teardown() {
        timeoutJob?.cancel(); timeoutJob = null
        stepJob?.cancel(); stepJob = null
        retryJob?.cancel(); retryJob = null
        unregisterBondReceiver()
        failAllPending()
        closeGatt()
        closeUsb()
        assembler.reset()
        freeBuffer = DEFAULT_BUFFER
        _info.value = null
        _frames.resetReplayCache()
    }

    private fun closeGatt() {
        verifyJob?.cancel(); verifyJob = null
        subscribed = false
        gatt?.let {
            try {
                it.disconnect()
                it.close()
            } catch (_: Exception) {
            }
        }
        gatt = null
        writeChar = null
        notifyChar = null
        flowChar = null
        pendingCccd.clear()
        discovering.set(false)
    }

    private fun isBonded(): Boolean = try {
        target?.bondState == BluetoothDevice.BOND_BONDED
    } catch (_: SecurityException) {
        false
    }

    private fun fail(message: String, canForget: Boolean = false) {
        timeoutJob?.cancel(); timeoutJob = null
        stepJob?.cancel(); stepJob = null
        retryJob?.cancel(); retryJob = null
        unregisterBondReceiver()
        failAllPending()
        closeGatt()
        closeUsb()
        freeBuffer = DEFAULT_BUFFER
        _info.value = null
        _frames.resetReplayCache()
        _state.value = FlipperConnectionState(FlipperStatus.ERROR, targetName, target?.address ?: _state.value.address, message, canForget)
    }

    private fun failAllPending() {
        pending.values.forEach { it.close(IllegalStateException("Bağlantı koptu")) }
        pending.clear()
    }

    private fun armTimeout(ms: Long, message: String) {
        timeoutJob?.cancel()
        timeoutJob = scope.launch {
            delay(ms)
            if (!userStopped && !isReady) fail(message, isBonded())
        }
    }

    // ---- USB taşıması ---------------------------------------------------------------------------

    /**
     * Flipper'a USB-C kablosuyla bağlanır (telefon USB host). Flipper'ın CLI'sında "start_rpc_session" ile
     * BLE'deki ile aynı protobuf RPC oturumu açılır. Bluetooth'a bağlı değildir: kesin ve hızlı yol.
     */
    fun connectUsb(deviceName: String, displayName: String?) {
        teardown()
        userStopped = false
        attempts = 0
        usbAttempt = 0
        readyAttempt = 0
        _events.value = emptyList()
        _counts.value = 0L to 0L
        _infoError.value = null
        val um = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        val dev = um?.deviceList?.get(deviceName)
        targetName = displayName ?: "Flipper Zero (USB)"
        lastUsbName = deviceName
        target = null
        if (um == null || dev == null) {
            _state.value = FlipperConnectionState(FlipperStatus.ERROR, targetName, "usb:$deviceName", "USB cihazı bulunamadı: kabloyu çıkarıp yeniden takın")
            return
        }
        ev("USB: ${dev.deviceName} ${"%04X".format(dev.vendorId)}:${"%04X".format(dev.productId)}")
        watchUsbDetach(dev)
        if (um.hasPermission(dev)) {
            scope.launch(Dispatchers.IO) { openUsb(um, dev) }
        } else {
            _state.value = FlipperConnectionState(FlipperStatus.CONNECTING, targetName, "usb:$deviceName", "USB izni isteniyor: açılan pencerede İZİN VER'e dokunun")
            val action = "${context.packageName}.USB_PERMISSION"
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    try { context.unregisterReceiver(this) } catch (_: Exception) { }
                    if (userStopped) return
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                        ev("USB izni verildi")
                        scope.launch(Dispatchers.IO) { openUsb(um, dev) }
                    } else {
                        fail("USB izni verilmedi. Tekrar deneyip İZİN VER'e dokunun")
                    }
                }
            }
            val filter = IntentFilter(action)
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else context.registerReceiver(receiver, filter)
            val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            um.requestPermission(dev, PendingIntent.getBroadcast(context, 0, Intent(action).setPackage(context.packageName), flags))
            armTimeout(60_000, "USB izni 60 saniyede verilmedi")
        }
    }

    private fun watchUsbDetach(dev: UsbDevice) {
        usbReceiver?.let { try { context.unregisterReceiver(it) } catch (_: Exception) { } }
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val d = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                if (d?.deviceName != dev.deviceName || userStopped) return
                ev("USB kablosu çıkarıldı")
                teardown()
                _state.value = FlipperConnectionState(FlipperStatus.DISCONNECTED, targetName, "usb:${dev.deviceName}", "USB kablosu çıkarıldı")
            }
        }
        usbReceiver = r
        val f = IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED)
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(r, f, Context.RECEIVER_EXPORTED) else context.registerReceiver(r, f)
    }

    private fun usbIndexOf(hay: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..hay.size - needle.size) {
            for (j in needle.indices) if (hay[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }

    private suspend fun openUsb(um: UsbManager, dev: UsbDevice) {
        try {
            _state.value = FlipperConnectionState(FlipperStatus.CONNECTING, targetName, "usb:${dev.deviceName}", "USB bağlantısı açılıyor")
            val conn = um.openDevice(dev) ?: throw IllegalStateException("USB cihazı açılamadı")
            var ctrl: UsbInterface? = null
            var data: UsbInterface? = null
            for (i in 0 until dev.interfaceCount) {
                val itf = dev.getInterface(i)
                if (itf.interfaceClass == UsbConstants.USB_CLASS_COMM) ctrl = itf
                if (itf.interfaceClass == UsbConstants.USB_CLASS_CDC_DATA) data = itf
            }
            val dataItf = data ?: throw IllegalStateException("Flipper seri arayüzü bulunamadı")
            val claimed = ArrayList<UsbInterface>()
            if (ctrl != null && conn.claimInterface(ctrl, true)) claimed += ctrl
            if (!conn.claimInterface(dataItf, true)) throw IllegalStateException("USB arayüzü alınamadı (başka uygulama kullanıyor olabilir)")
            claimed += dataItf
            for (i in 0 until dataItf.endpointCount) {
                val e = dataItf.getEndpoint(i)
                if (e.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                    if (e.direction == UsbConstants.USB_DIR_IN) usbIn = e else usbOut = e
                }
            }
            if (usbIn == null || usbOut == null) throw IllegalStateException("USB uç noktaları bulunamadı")
            usbConn = conn
            usbIfaces = claimed
            val ctrlId = ctrl?.id ?: 0
            // DTR'yi indirip kaldırmak Flipper'ın CLI oturumunu sıfırlar; sonra 115200 8N1 ve DTR+RTS
            conn.controlTransfer(0x21, 0x22, 0x00, ctrlId, null, 0, 500)
            delay(150)
            conn.controlTransfer(0x21, 0x20, 0, ctrlId, byteArrayOf(0x00, 0xC2.toByte(), 0x01, 0x00, 0x00, 0x00, 0x08), 7, 500)
            conn.controlTransfer(0x21, 0x22, 0x03, ctrlId, null, 0, 500)
            usbRpc = false
            usbRaw.reset()
            ev("USB seri açıldı, CLI bekleniyor")
            _state.value = _state.value.copy(status = FlipperStatus.DISCOVERING, message = "USB seri oturum: RPC başlatılıyor")
            val inEp = usbIn!!
            usbReader = scope.launch(Dispatchers.IO) {
                val buf = ByteArray(2048)
                var misses = 0
                while (isActive && usbConn === conn) {
                    val n = conn.bulkTransfer(inEp, buf, buf.size, 250)
                    if (n > 0) {
                        misses = 0
                        onUsbBytes(buf.copyOf(n))
                    } else if (n < 0 && ++misses % 8 == 0 && um.deviceList[dev.deviceName] == null) {
                        if (!userStopped && usbConn === conn) {
                            teardown()
                            _state.value = FlipperConnectionState(FlipperStatus.DISCONNECTED, targetName, "usb:${dev.deviceName}", "USB bağlantısı koptu")
                        }
                        break
                    }
                }
            }
            // CLI istemini (">: ") bekle, sonra RPC oturumunu başlat
            var waited = 0
            while (waited < 3000 && synchronized(usbRaw) { usbIndexOf(usbRaw.toByteArray(), ">:".toByteArray()) } < 0) { delay(100); waited += 100 }
            ev(if (waited >= 3000) "CLI istemi gelmedi, yine de deneniyor" else "CLI istemi alındı")
            synchronized(usbRaw) { usbRaw.reset() }
            usbWrite("start_rpc_session\r".toByteArray())
            val echo = "start_rpc_session".toByteArray()
            waited = 0
            var rest: ByteArray? = null
            while (waited < 3000 && rest == null) {
                delay(100); waited += 100
                synchronized(usbRaw) {
                    val all = usbRaw.toByteArray()
                    val i = usbIndexOf(all, echo)
                    if (i >= 0) {
                        var j = i + echo.size
                        while (j < all.size && (all[j] == '\r'.code.toByte() || all[j] == '\n'.code.toByte())) j++
                        if (j > i + echo.size) {
                            rest = all.copyOfRange(j, all.size)
                            usbRaw.reset()
                            usbRpc = true
                        }
                    }
                }
            }
            if (rest == null) {
                synchronized(usbRaw) { usbRaw.reset(); usbRpc = true }
                ev("yankı gelmedi, RPC varsayıldı")
            } else {
                ev("RPC oturumu açıldı")
                if (rest!!.isNotEmpty()) handleRx(rest!!)
            }
            timeoutJob?.cancel(); timeoutJob = null
            // RPC gerçekten yanıt veriyor mu? Yanıt yoksa bağlantıyı "hazır" saymadan yeniden dener
            val pingOk = handshakePing(3000)
            if (!pingOk) {
                if (usbAttempt < 2) {
                    usbAttempt++
                    ev("USB oturumu yeniden başlatılıyor ($usbAttempt/2)")
                    closeUsb()
                    failAllPending()
                    delay(600)
                    watchUsbDetach(dev)
                    openUsb(um, dev)
                    return
                }
                throw IllegalStateException("Flipper RPC yanıt vermiyor (TX ${_counts.value.first}B / RX ${_counts.value.second}B)")
            }
            becomeReady(alreadyVerified = true)
        } catch (e: Exception) {
            fail("USB bağlantısı kurulamadı: ${e.message}")
        }
    }

    private fun onUsbBytes(b: ByteArray) {
        if (usbRpc) {
            handleRx(b)
        } else {
            synchronized(usbRaw) { if (!usbRpc) usbRaw.write(b) else handleRx(b) }
        }
    }

    private fun usbWrite(data: ByteArray) {
        val c = usbConn ?: throw IllegalStateException("USB bağlı değil")
        val out = usbOut ?: throw IllegalStateException("USB bağlı değil")
        var off = 0
        while (off < data.size) {
            val len = minOf(512, data.size - off)
            val r = c.bulkTransfer(out, data, off, len, 2000)
            if (r < 0) throw IllegalStateException("USB yazma hatası")
            off += len
        }
        if (usbRpc) {
            _counts.value = _counts.value.let { it.first + data.size to it.second }
            _traffic.tryEmit(FlipperTraffic(true, data))
        }
    }

    private fun closeUsb() {
        usbReader?.cancel(); usbReader = null
        usbReceiver?.let { try { context.unregisterReceiver(it) } catch (_: Exception) { } }
        usbReceiver = null
        val c = usbConn
        usbConn = null
        usbRpc = false
        if (c != null) {
            try {
                usbIfaces.forEach { c.releaseInterface(it) }
                c.close()
            } catch (_: Exception) {
            }
        }
        usbIfaces = emptyList(); usbIn = null; usbOut = null
    }

    // ---- Eşleşme -----------------------------------------------------------------------------

    /** Eşleşme olaylarını dinler: PIN penceresi, eşleşme tamamlanması ve reddedilmesi. */
    private fun watchBond(device: BluetoothDevice) {
        unregisterBondReceiver()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val d = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                }
                if (d?.address != device.address || userStopped) return
                val now = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                val prev = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.ERROR)
                ev("eşleşme durumu: $prev -> $now")
                when {
                    now == BluetoothDevice.BOND_BONDING && !isReady ->
                        _state.value = FlipperConnectionState(
                            FlipperStatus.BONDING, targetName, device.address,
                            "Eşleşme: Flipper ekranındaki PIN kodunu telefondaki pencereye girin",
                        )
                    now == BluetoothDevice.BOND_BONDED && !isReady -> {
                        timeoutJob?.cancel()
                        _state.value = FlipperConnectionState(FlipperStatus.CONNECTING, targetName, device.address, "Eşleşti, bağlantı sürüyor")
                        val g = gatt
                        stepJob?.cancel()
                        stepJob = scope.launch {
                            delay(800) // Flipper şifreleme anahtarlarını kaydedene kadar kısa bekleme
                            if (userStopped || isReady) return@launch
                            val cur = gatt
                            if (verifyJob?.isActive == true || subscribed) return@launch // Android yazmayı kendisi tamamladı
                            if (cur != null && cur === g && writeChar != null) {
                                // Bağlantı ayakta: bildirimleri şimdi (şifreli kanalda) aç
                                pendingCccd = ArrayDeque<BluetoothGattCharacteristic>().apply {
                                    notifyChar?.let { add(it) }
                                    flowChar?.let { add(it) }
                                }
                                enableNextNotification(cur)
                            } else if (cur == null) {
                                openGatt(device, "Eşleşti, yeniden bağlanılıyor")
                            }
                        }
                        armTimeout(25_000, "Eşleşme sonrası bağlantı kurulamadı. Flipper'ı kapatıp açın ve tekrar deneyin")
                    }
                    now == BluetoothDevice.BOND_NONE && prev == BluetoothDevice.BOND_BONDING && !isReady ->
                        fail("Eşleşme reddedildi: PIN yanlış, iptal edildi ya da Flipper onaylamadı", true)
                }
            }
        }
        bondReceiver = receiver
        val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
    }

    /** Android kendiliğinden eşleşme başlatmadıysa açıkça (LE taşıma ile) eşleşme ister. */
    private fun explicitBond(device: BluetoothDevice, reason: String) {
        if (userStopped || isReady) return
        ev("açık eşleşme isteniyor ($reason)")
        _state.value = FlipperConnectionState(
            FlipperStatus.BONDING, targetName, device.address,
            "Eşleşme isteniyor: Flipper ekranındaki PIN kodunu telefondaki pencereye girin",
        )
        armTimeout(75_000, "Eşleşme zaman aşımına uğradı: PIN girilmedi. Flipper'da Bluetooth açık ve yakında olmalı")
        val ok = try {
            // LE taşıma zorunlu: Flipper yalnızca BLE konuşur, otomatik seçim klasik eşleşmeye kayabilir
            device.javaClass.getMethod("createBond", Int::class.javaPrimitiveType).invoke(device, 2) as? Boolean ?: false
        } catch (_: Exception) {
            device.createBond()
        }
        if (!ok && device.bondState != BluetoothDevice.BOND_BONDING) fail("Eşleşme başlatılamadı. Flipper'da Ayarlar > Bluetooth açık mı?")
    }

    private fun unregisterBondReceiver() {
        bondReceiver?.let {
            try {
                context.unregisterReceiver(it)
            } catch (_: IllegalArgumentException) {
            }
        }
        bondReceiver = null
    }

    // ---- GATT --------------------------------------------------------------------------------

    private fun openGatt(device: BluetoothDevice, message: String) {
        closeGatt()
        discovering.set(false)
        freeBuffer = DEFAULT_BUFFER
        cccdBusyRetries = 0
        cccdAuthRetries = 0
        assembler.reset()
        _state.value = FlipperConnectionState(FlipperStatus.CONNECTING, targetName, device.address, message)
        armTimeout(25_000, "Flipper yanıt vermedi. Yakında ve Bluetooth açık mı? Başka bir cihaz (ör. resmi uygulama) bağlı olmasın")
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
    }

    private fun describeGatt(status: Int): String = when (status) {
        8 -> "bağlantı zaman aşımı (8)"
        19 -> "Flipper bağlantıyı kapattı (19)"
        22 -> "bağlantı yerel olarak sonlandı (22)"
        34 -> "bağlantı yönetimi hatası (34)"
        62 -> "bağlantı kurulamadı (62)"
        133 -> "Flipper'a ulaşılamadı (133)"
        257 -> "bağlantı başarısız (257)"
        else -> "GATT $status"
    }

    private fun discoverOnce(g: BluetoothGatt) {
        if (gatt !== g || !discovering.compareAndSet(false, true)) return
        _state.value = _state.value.copy(status = FlipperStatus.DISCOVERING, message = "Servisler keşfediliyor")
        ev("servis keşfi")
        // Eski önbelleği temizle (Flipper yazılımı güncellenmişse eski servis listesi kalabilir); temizlik
        // anında servis listesi tutarsız dönebildiğinden kısa bir bekleme sonrası keşfet.
        val refreshed = try { g.javaClass.getMethod("refresh").invoke(g) as? Boolean ?: false } catch (_: Exception) { false }
        scope.launch {
            if (refreshed) delay(300)
            if (gatt === g) {
                if (!g.discoverServices()) fail("Servis keşfi başlatılamadı")
            }
        }
    }

    /** Beklenmeyen kopma ya da bağlanamama: sınırlı sayıda yeniden dener, olmazsa hata verir. */
    private fun retryOrFail(status: Int, wasReady: Boolean) {
        val dev = target
        if (userStopped || dev == null) return
        if (attempts < MAX_RETRY) {
            attempts++
            val reason = if (wasReady) "Bağlantı koptu" else describeGatt(status)
            ev("$reason; yeniden deneme $attempts/$MAX_RETRY")
            _state.value = FlipperConnectionState(
                FlipperStatus.CONNECTING, targetName, dev.address,
                "$reason: yeniden deneniyor ($attempts/$MAX_RETRY)",
            )
            retryJob?.cancel()
            retryJob = scope.launch {
                delay(1200L * attempts)
                if (!userStopped && gatt == null) openGatt(dev, "$reason: yeniden bağlanılıyor ($attempts/$MAX_RETRY)")
            }
        } else if (!isBonded() && !triedExplicitBond) {
            // Doğrudan bağlantı olmadı: açıkça eşleşmeyi dene, sonra bağlan
            triedExplicitBond = true
            attempts = 0
            closeGatt()
            explicitBond(dev, "doğrudan bağlantı ${describeGatt(status)}")
        } else {
            val bonded = isBonded()
            val hint = if (bonded) {
                ". Eşleşme eski olabilir: eşleşmeyi unutup yeniden eşleştirin"
            } else {
                ". Flipper'da Bluetooth açık ve yakında mı?"
            }
            fail("Bağlantı kurulamadı: ${describeGatt(status)}$hint", bonded)
        }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            val current = gatt
            if (current != null && current !== g) {
                try { g.close() } catch (_: Exception) { }
                return
            }
            ev("GATT durum=$newState kod=$status")
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                if (gatt == null) gatt = g
                _state.value = _state.value.copy(status = FlipperStatus.DISCOVERING, message = "Bağlandı, MTU pazarlığı")
                try { g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) } catch (_: Exception) { }
                stepJob?.cancel()
                stepJob = scope.launch {
                    delay(400) // bazı yığınlar bağlantıdan hemen sonra MTU/keşif istemini düşürür
                    if (gatt !== g) return@launch
                    if (!g.requestMtu(512)) discoverOnce(g)
                    else {
                        delay(3000) // onMtuChanged hiç gelmezse devam et
                        discoverOnce(g)
                    }
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                val wasReady = isReady
                try { g.close() } catch (_: Exception) { }
                if (gatt === g) gatt = null
                writeChar = null; notifyChar = null; flowChar = null
                verifyJob?.cancel(); verifyJob = null
                subscribed = false
                failAllPending()
                freeBuffer = DEFAULT_BUFFER
                _info.value = null
                _frames.resetReplayCache()
                if (userStopped) return
                stepJob?.cancel()
                assembler.reset()
                retryOrFail(status, wasReady)
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, newMtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) mtu = newMtu
            discoverOnce(g)
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (gatt !== g) return
            val service = g.getService(FlipperUuids.SERIAL_SERVICE)
            val w = service?.getCharacteristic(FlipperUuids.SERIAL_WRITE)
            val n = service?.getCharacteristic(FlipperUuids.SERIAL_NOTIFY)
            ev("servisler: kod=$status seri=${service != null} yazma=${w != null} bildirim=${n != null}")
            if (status != BluetoothGatt.GATT_SUCCESS || w == null || n == null) {
                fail("Bu cihazda Flipper seri servisi yok. Flipper'da Bluetooth açık ve başka bir uygulama bağlı değil mi?", isBonded())
                return
            }
            writeChar = w
            notifyChar = n
            val f = service.getCharacteristic(FlipperUuids.FLOW_CONTROL)
            flowChar = f
            pendingCccd = ArrayDeque<BluetoothGattCharacteristic>().apply {
                add(n)
                if (f != null) add(f)
            }
            _state.value = _state.value.copy(message = "Bildirimler açılıyor")
            enableNextNotification(g)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (gatt !== g || descriptor.uuid != FlipperUuids.CCCD) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                ev("bildirim yazımı reddedildi (GATT $status)")
                val authIssue = status == 5 || status == 15 || status == 137 || status == 8
                if (authIssue && isBonded() && cccdAuthRetries++ < 2) {
                    // şifreleme henüz oturmadı: aynı aboneliği kısa süre sonra yeniden yaz
                    val again = if (descriptor.characteristic.uuid == FlipperUuids.FLOW_CONTROL) flowChar else notifyChar
                    if (again != null) pendingCccd.addFirst(again)
                    stepJob?.cancel()
                    stepJob = scope.launch { delay(1200); if (gatt === g) enableNextNotification(g) }
                } else if (authIssue && !isBonded()) {
                    // Flipper şifreli kanal ister: Android eşleşmeyi başlatır; başlatmadıysa biz isteriz
                    _state.value = FlipperConnectionState(
                        FlipperStatus.BONDING, targetName, g.device.address,
                        "Eşleşme gerekiyor: Flipper ekranındaki PIN kodunu telefondaki pencereye girin",
                    )
                    armTimeout(75_000, "Eşleşme zaman aşımına uğradı: PIN girilmedi")
                    stepJob?.cancel()
                    stepJob = scope.launch {
                        delay(2000)
                        val dev = target
                        if (dev != null && !userStopped && !isReady && dev.bondState == BluetoothDevice.BOND_NONE) explicitBond(dev, "Android başlatmadı")
                    }
                } else {
                    fail("Bildirim aboneliği reddedildi (GATT $status). Eşleşme bozuk olabilir", true)
                }
                return
            }
            enableNextNotification(g)
        }

        override fun onCharacteristicRead(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            onFlowRead(g, characteristic.uuid, value, status)
        }

        @Deprecated("API 33 öncesi")
        override fun onCharacteristicRead(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (Build.VERSION.SDK_INT < 33) {
                @Suppress("DEPRECATION")
                onFlowRead(g, characteristic.uuid, characteristic.value ?: ByteArray(0), status)
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            writeResults.trySend(status)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            dispatchNotification(characteristic.uuid, value)
        }

        @Deprecated("API 33 öncesi")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) {
                @Suppress("DEPRECATION")
                dispatchNotification(characteristic.uuid, characteristic.value ?: return)
            }
        }
    }

    /** Bildirim tanımlayıcılarını sırayla yazar; hepsi bitince akış denetim değerini okur ve oturumu açar. */
    private fun enableNextNotification(g: BluetoothGatt) {
        val next = pendingCccd.removeFirstOrNull()
        if (next == null) {
            subscribed = true
            val flow = flowChar
            if (flow != null && g.readCharacteristic(flow)) {
                // onFlowRead -> becomeReady
                stepJob?.cancel()
                stepJob = scope.launch { delay(2500); if (gatt === g && !isReady) becomeReady() }
            } else {
                becomeReady()
            }
            return
        }
        g.setCharacteristicNotification(next, true)
        val cccd = next.getDescriptor(FlipperUuids.CCCD)
        if (cccd == null) {
            if (next === notifyChar) fail("Bildirim tanımlayıcısı yok", true) else enableNextNotification(g)
            return
        }
        // Bazı cihazlar bildirimi yalnız INDICATE olarak sunar; yanlış CCCD değeri yazılırsa
        // Android yazmayı "başarılı" sayar ama karşı taraf hiç veri göndermez (sessiz kopma).
        val cccdValue = if (next.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        } else if (next.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) {
            BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        } else {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        }
        val ok = if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(cccd, cccdValue) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            cccd.value = cccdValue
            @Suppress("DEPRECATION")
            g.writeDescriptor(cccd)
        }
        if (!ok) {
            // GATT meşgul (ör. eşleşme sonrası Android yazmayı kendisi yineliyor): biraz bekleyip yeniden dene
            if (cccdBusyRetries++ < 8) {
                pendingCccd.addFirst(next)
                stepJob?.cancel()
                stepJob = scope.launch { delay(500); if (gatt === g && !isReady) enableNextNotification(g) }
            } else if (next === notifyChar) {
                fail("Bildirimler açılamadı", true)
            } else {
                enableNextNotification(g)
            }
        }
    }

    private fun onFlowRead(g: BluetoothGatt, uuid: java.util.UUID, value: ByteArray, status: Int) {
        if (gatt !== g || uuid != FlipperUuids.FLOW_CONTROL) return
        if (status == BluetoothGatt.GATT_SUCCESS) updateFlow(value)
        if (!isReady) becomeReady()
    }

    /**
     * Bildirimler açıldı ve akış denetimi okundu; ama Android bir CCCD yazımını "başarılı" sayıp da
     * Flipper hiç yanıt göndermeyebilir (örn. yanlış NOTIFY/INDICATE, önbellek sorunu, sessiz kopma).
     * O yüzden "hazır" demeden önce gerçek bir ping ile round-trip doğrulanır; yanıt gelmezse GATT'ı
     * tazeleyip yeniden dener, hâlâ olmazsa anlaşılır bir hata ile durur (USB'ye yönlendirme dahil).
     */
    private fun becomeReady(alreadyVerified: Boolean = false) {
        stepJob?.cancel()
        if (alreadyVerified) {
            markReady()
            return
        }
        if (verifyJob?.isActive == true) return
        val g = gatt ?: return
        val dev = target
        _state.value = _state.value.copy(message = "Bağlantı doğrulanıyor (ping)")
        verifyJob = scope.launch {
            assembler.reset()
            val ok = handshakePing(4000)
            // Bu arada bağlantı koptuysa kopma işleyicisi devralmıştır
            if (userStopped || gatt !== g) return@launch
            if (ok) {
                markReady()
            } else if (dev != null && readyAttempt < MAX_READY_RETRY) {
                readyAttempt++
                ev("bildirimler açık ama yanıt yok; GATT yeniden kuruluyor ($readyAttempt/$MAX_READY_RETRY)")
                _state.value = FlipperConnectionState(
                    FlipperStatus.CONNECTING, targetName, dev.address,
                    "Bildirim akışı doğrulanamadı: yeniden bağlanılıyor ($readyAttempt/$MAX_READY_RETRY)",
                )
                retryJob?.cancel()
                retryJob = scope.launch {
                    failAllPending()
                    closeGatt()
                    delay(700)
                    if (!userStopped) openGatt(dev, "Yeniden bağlanılıyor ($readyAttempt/$MAX_READY_RETRY)")
                }
            } else {
                fail(
                    "Flipper bağlandı ama yanıt vermiyor (bildirimler iletilmiyor). " +
                        "Flipper'ı yeniden başlatıp tekrar deneyin, ya da USB kablosuyla bağlanın",
                    isBonded(),
                )
            }
        }
    }

    private fun markReady() {
        timeoutJob?.cancel(); timeoutJob = null
        attempts = 0
        readyAttempt = 0
        ev("RPC oturumu hazır (MTU $mtu, tampon $freeBuffer)")
        _state.value = FlipperConnectionState(FlipperStatus.READY, targetName, target?.address ?: _state.value.address, "RPC oturumu hazır")
        scope.launch { refreshInfo() }
    }

    private suspend fun handshakePing(timeoutMs: Long): Boolean = try {
        exchange(listOf(FlipperRpc.F_PING_REQUEST to FlipperRpc.pingBody(byteArrayOf(0x4B, 0x4D, 0x43))), timeoutMs)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ev("ping yanıtsız: ${e.message} (TX ${_counts.value.first}B RX ${_counts.value.second}B)")
        false
    }

    private fun updateFlow(value: ByteArray) {
        if (value.size >= 4) {
            freeBuffer = ((value[0].toInt() and 0xFF) shl 24) or ((value[1].toInt() and 0xFF) shl 16) or
                ((value[2].toInt() and 0xFF) shl 8) or (value[3].toInt() and 0xFF)
            flowSignal.trySend(Unit)
        }
    }

    private fun dispatchNotification(uuid: java.util.UUID, value: ByteArray) {
        when (uuid) {
            FlipperUuids.FLOW_CONTROL -> updateFlow(value)
            FlipperUuids.SERIAL_NOTIFY -> handleRx(value)
        }
    }

    private fun handleRx(bytes: ByteArray) {
        _traffic.tryEmit(FlipperTraffic(false, bytes))
        _counts.value = _counts.value.let { it.first to it.second + bytes.size }
        for (message in assembler.feed(bytes)) {
            val frame = FlipperRpc.parseFrame(message)
            if (frame.field == FlipperRpc.F_GUI_SCREEN_FRAME) {
                _frames.tryEmit(FlipperRpc.parseScreenFrame(frame.content))
                continue
            }
            pending[frame.commandId]?.trySend(frame)
        }
    }

    // ---- Yazma / RPC -------------------------------------------------------------------------

    private suspend fun write(data: ByteArray) {
        if (usbConn != null) {
            writeMutex.withLock { usbWrite(data) }
            return
        }
        val g = gatt ?: throw IllegalStateException("Bağlı değil")
        val c = writeChar ?: throw IllegalStateException("Bağlı değil")
        val chunkSize = (mtu - 3).coerceIn(20, MAX_CHUNK)
        writeMutex.withLock {
            var offset = 0
            while (offset < data.size) {
                if (flowChar != null && freeBuffer <= 0) waitForBuffer()
                // Flipper'ın kalan tampon hakkını aşma: hak tam sıfırlanınca yeni bildirim gönderir
                val limit = if (flowChar != null) minOf(chunkSize, freeBuffer.coerceAtLeast(1)) else chunkSize
                val end = minOf(data.size, offset + limit)
                val chunk = data.copyOfRange(offset, end)
                // Hak yazmadan ÖNCE düşülür: yenileme bildirimi yazma onayından önce gelebilir
                freeBuffer = (freeBuffer - chunk.size).coerceAtLeast(0)
                while (writeResults.tryReceive().isSuccess) { /* eski sonuçları temizle */ }
                val started = if (Build.VERSION.SDK_INT >= 33) {
                    g.writeCharacteristic(c, chunk, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
                } else {
                    c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    @Suppress("DEPRECATION")
                    c.value = chunk
                    @Suppress("DEPRECATION")
                    g.writeCharacteristic(c)
                }
                if (!started) throw IllegalStateException("BLE yazma başlatılamadı")
                val result = withTimeout(4000) { writeResults.receive() }
                if (result != BluetoothGatt.GATT_SUCCESS) throw IllegalStateException("BLE yazma hatası: $result")
                _counts.value = _counts.value.let { it.first + chunk.size to it.second }
                _traffic.tryEmit(FlipperTraffic(true, chunk))
                offset = end
            }
        }
    }

    /** Flipper tamponu boşalıp yeni hak bildirene dek bekler (en çok 5 sn; bildirim kaybolduysa yine de dener). */
    private suspend fun waitForBuffer() {
        try {
            withTimeout(5000) {
                while (freeBuffer <= 0) flowSignal.receive()
            }
        } catch (_: TimeoutCancellationException) {
            ev("akış denetimi bildirimi gelmedi")
            freeBuffer = DEFAULT_BUFFER
        }
    }

    /**
     * Birden çok RPC isteğini tek yazmada gönderir ve her birinin (has_next zinciri dahil) tüm yanıt çerçevelerini toplar.
     */
    suspend fun callBatch(requests: List<Pair<Int, ByteArray>>, timeoutMs: Long = 10_000): List<List<RpcFrame>> {
        if (!isReady) throw IllegalStateException("Flipper bağlı değil")
        return exchange(requests, timeoutMs)
    }

    /** [timeoutMs] toplam süre değil, iki yanıt çerçevesi arasındaki en uzun bekleme (büyük dizin/dosyalar kesilmesin). */
    private suspend fun exchange(requests: List<Pair<Int, ByteArray>>, timeoutMs: Long): List<List<RpcFrame>> {
        val ids = requests.map { nextId.incrementAndGet() }
        val channels = ids.map { Channel<RpcFrame>(Channel.UNLIMITED) }
        ids.forEachIndexed { i, id -> pending[id] = channels[i] }
        try {
            val payload = ByteArrayOutputStream()
            requests.forEachIndexed { i, (field, body) ->
                payload.write(FrameAssembler.delimit(FlipperRpc.request(ids[i], field, body)))
            }
            write(payload.toByteArray())
            return channels.map { channel ->
                val frames = ArrayList<RpcFrame>()
                while (true) {
                    val frame = withTimeout(timeoutMs) { channel.receive() }
                    if (frame.status != 0) throw FlipperRpcException(frame.status)
                    frames += frame
                    if (!frame.hasNext) break
                }
                frames
            }
        } catch (e: TimeoutCancellationException) {
            throw IllegalStateException("Flipper yanıt vermedi (zaman aşımı)")
        } finally {
            ids.forEach { pending.remove(it) }
            channels.forEach { it.close() }
        }
    }

    /** Bir RPC isteği gönderir ve (has_next zinciri dahil) tüm yanıt çerçevelerini toplar. */
    suspend fun call(field: Int, body: ByteArray = ByteArray(0), timeoutMs: Long = 10_000): List<RpcFrame> =
        callBatch(listOf(field to body), timeoutMs).first()

    // ---- Yüksek seviye komutlar ----------------------------------------------------------------

    suspend fun refreshInfo(): FlipperInfo? {
        var lastError: String? = null
        repeat(3) { attempt ->
            try {
                val device = FlipperRpc.parseKeyValue(call(FlipperRpc.F_DEVICE_INFO_REQUEST))
                val power = try {
                    FlipperRpc.parseKeyValue(call(FlipperRpc.F_POWER_INFO_REQUEST))
                } catch (_: Exception) {
                    emptyMap()
                }
                val sd = try {
                    FlipperRpc.parseStorageInfo(call(FlipperRpc.F_STORAGE_INFO_REQUEST, FlipperRpc.pathBody("/ext")))
                } catch (_: Exception) {
                    null
                }
                _infoError.value = null
                ev("bilgi okundu: ${device.size} alan")
                return FlipperInfo(device + power, sd?.first?.takeIf { it > 0 }, sd?.second).also { _info.value = it }
            } catch (e: Exception) {
                lastError = e.message ?: e.javaClass.simpleName
                ev("bilgi okuma ${attempt + 1}/3 başarısız: $lastError (TX ${_counts.value.first}B RX ${_counts.value.second}B)")
                delay(800)
            }
        }
        _infoError.value = "$lastError (TX ${_counts.value.first}B / RX ${_counts.value.second}B)"
        return null
    }

    /** Gidiş-dönüş süresi (ms); yanıt gelmezse null. */
    suspend fun ping(): Long? = try {
        val t0 = System.nanoTime()
        call(FlipperRpc.F_PING_REQUEST, FlipperRpc.pingBody(byteArrayOf(0x4B, 0x4D, 0x43)), 4000)
        (System.nanoTime() - t0) / 1_000_000
    } catch (_: Exception) {
        null
    }

    suspend fun list(path: String): List<FlipperFile> =
        FlipperRpc.parseFileList(call(FlipperRpc.F_STORAGE_LIST_REQUEST, FlipperRpc.pathBody(path)))
            .sortedWith(compareByDescending<FlipperFile> { it.isDirectory }.thenBy { it.name.lowercase() })

    suspend fun fileSize(path: String): Long? =
        FlipperRpc.parseStatSize(call(FlipperRpc.F_STORAGE_STAT_REQUEST, FlipperRpc.pathBody(path)))

    /**
     * Dosya yazar (varsa üzerine). Küçük dosya tek istekte gider; büyük dosya aynı komut kimliğiyle
     * has_next parçalarına bölünür (resmi uygulamanın yöntemi), Flipper yalnız son parçadan sonra yanıtlar.
     */
    suspend fun writeFile(path: String, data: ByteArray) {
        require(data.size <= MAX_WRITE_BYTES) { "Dosya yazılamayacak kadar büyük (${data.size / 1024} KB)" }
        if (data.size <= WRITE_CHUNK) {
            call(FlipperRpc.F_STORAGE_WRITE_REQUEST, FlipperRpc.writeFileBody(path, data), 15_000)
            return
        }
        if (!isReady) throw IllegalStateException("Flipper bağlı değil")
        val id = nextId.incrementAndGet()
        val channel = Channel<RpcFrame>(Channel.UNLIMITED)
        pending[id] = channel
        try {
            val payload = ByteArrayOutputStream()
            var offset = 0
            while (offset < data.size) {
                val end = minOf(data.size, offset + WRITE_CHUNK)
                val body = FlipperRpc.writeFileBody(path, data.copyOfRange(offset, end))
                payload.write(FrameAssembler.delimit(FlipperRpc.request(id, FlipperRpc.F_STORAGE_WRITE_REQUEST, body, hasNext = end < data.size)))
                offset = end
            }
            write(payload.toByteArray())
            val frame = withTimeout(30_000) { channel.receive() }
            if (frame.status != 0) throw FlipperRpcException(frame.status)
        } catch (e: TimeoutCancellationException) {
            throw IllegalStateException("Flipper yanıt vermedi (zaman aşımı)")
        } finally {
            pending.remove(id)
            channel.close()
        }
    }

    suspend fun readFile(path: String): ByteArray {
        val size = try { fileSize(path) } catch (_: Exception) { null }
        if (size != null && size > MAX_READ_BYTES) {
            throw IllegalStateException("Dosya çok büyük (${size / 1024} KB). En çok ${MAX_READ_BYTES / 1024} KB açılır")
        }
        return FlipperRpc.parseReadData(call(FlipperRpc.F_STORAGE_READ_REQUEST, FlipperRpc.pathBody(path), 45_000))
    }

    /**
     * Uygulamayı başlatır. Flipper'da başka bir uygulama açıksa önce onu kapatır: RPC ile açılmışsa
     * app_exit, olmazsa (ör. GPIO uygulaması RPC'den kapanmayı hiç desteklemez — resmi firmware
     * applications/main/gpio bir rpc_system_app_set_callback kaydı tutmaz) GERİ ve SOL tuşlarıyla.
     * GERİ tek başına yetmeyebilir: çoğu resmi uygulamanın (GPIO, NFC, Infrared, RFID, iButton)
     * "Çıkılsın mı?" onay kutusu SOL = Çık, SAĞ = Kal biçimindedir ve GERİ'yi yutarak yeniden aynı
     * kutuyu gösterir; bu yüzden döngüde GERİ'den sonra SOL da denenir.
     */
    suspend fun startApp(name: String, args: String = "") {
        val body = FlipperRpc.appStartBody(name, args)
        suspend fun tryStart(): FlipperRpcException? = try {
            call(FlipperRpc.F_APP_START_REQUEST, body)
            null
        } catch (e: FlipperRpcException) {
            if (e.status != 17 && e.status != 4) throw e
            e
        }
        var busy = tryStart() ?: return
        exitApp()
        delay(600)
        busy = tryStart() ?: return
        repeat(6) {
            pressKey(FlipperRpc.InputKey.BACK)
            delay(300)
            pressKey(FlipperRpc.InputKey.LEFT)
            delay(300)
            busy = tryStart() ?: return
        }
        throw busy
    }

    /** Flipper'da RPC ile açılmış uygulamayı arka planda kapatır (ekrandan çıkarken). */
    fun exitAppAsync() {
        if (isReady) scope.launch { exitApp() }
    }

    suspend fun exitApp() {
        runCatching { call(FlipperRpc.F_APP_EXIT_REQUEST) }
    }

    /** Flipper tuşuna basar: PRESS + (SHORT | LONG) + RELEASE, tek yazmada. */
    suspend fun pressKey(key: Int, long: Boolean = false) {
        val type = if (long) FlipperRpc.InputType.LONG else FlipperRpc.InputType.SHORT
        callBatch(
            listOf(
                FlipperRpc.F_GUI_INPUT_REQUEST to FlipperRpc.inputBody(key, FlipperRpc.InputType.PRESS),
                FlipperRpc.F_GUI_INPUT_REQUEST to FlipperRpc.inputBody(key, type),
                FlipperRpc.F_GUI_INPUT_REQUEST to FlipperRpc.inputBody(key, FlipperRpc.InputType.RELEASE),
            ),
            4000,
        )
    }

    /** Akış zaten açıksa kapatıp yeniden açar: Flipper yeni akışta geçerli ekranı hemen gönderir. */
    suspend fun startScreenStream() {
        try {
            call(FlipperRpc.F_GUI_START_STREAM)
        } catch (e: FlipperRpcException) {
            if (e.status != FlipperRpcException.STREAM_ALREADY_STARTED) throw e
            call(FlipperRpc.F_GUI_STOP_STREAM)
            call(FlipperRpc.F_GUI_START_STREAM)
        }
    }

    suspend fun stopScreenStream() {
        runCatching { call(FlipperRpc.F_GUI_STOP_STREAM, timeoutMs = 3000) }
        _frames.resetReplayCache()
    }

    /** Ekran akışını arka planda kapatır (ekrandan çıkarken, bileşen kapsamı iptal olduğunda). */
    fun stopScreenStreamAsync() {
        if (isReady) scope.launch { stopScreenStream() }
    }

    /** Flipper'ın kendi saatini okur. */
    suspend fun readClock(): java.util.Calendar =
        call(FlipperRpc.F_GET_DATETIME_REQUEST).firstNotNullOfOrNull { FlipperRpc.parseDateTime(it.content) }
            ?: throw IllegalStateException("Flipper saati okunamadı")

    /** Flipper'ın saatini telefonun saatine eşitler. */
    suspend fun syncClock() {
        call(FlipperRpc.F_SET_DATETIME_REQUEST, FlipperRpc.dateTimeBody(java.util.Calendar.getInstance()))
    }

    /** Flipper'da sesli/ışıklı/titreşimli uyarı verir ("Flipper'ı bul"). */
    suspend fun findDevice() {
        call(FlipperRpc.F_ALERT_REQUEST)
    }

    /**
     * Bir Flipper uygulamasını RPC (uzaktan kumanda) modunda açıp dosya yükler. Flipper yalnız boştaki
     * uygulamaya dosya yükler (ikinci yükleme yanıtsız kalır), bu yüzden açık olan önce kapatılır.
     */
    private suspend fun openRpcApp(app: String, path: String) {
        exitApp()
        delay(300)
        startApp(app, "RPC")
        var last: Exception? = null
        repeat(6) {
            delay(if (it == 0) 500 else 400)
            try {
                call(FlipperRpc.F_APP_LOAD_FILE_REQUEST, FlipperRpc.loadFileBody(path))
                return
            } catch (e: FlipperRpcException) {
                last = e
                if (e.status != 21) { // 21: uygulama henüz hazır değil, yeniden dene
                    exitApp()
                    throw e
                }
            }
        }
        exitApp()
        throw last ?: IllegalStateException("$app uygulaması açılamadı")
    }

    /** Infrared uygulamasını uzaktan kumanda modunda açıp bir .ir dosyasını yükler. */
    suspend fun openInfraredRemote(path: String) = openRpcApp(APP_INFRARED, path)

    /** Yüklü uzaktan kumandada adı verilen düğmeyi gönderir (basma + bırakma). */
    suspend fun pressInfraredButton(name: String) {
        call(FlipperRpc.F_APP_BUTTON_PRESS_REQUEST, FlipperRpc.buttonPressBody(name))
        delay(120)
        call(FlipperRpc.F_APP_BUTTON_RELEASE_REQUEST)
    }

    /**
     * Sub-GHz uygulamasını uzaktan kumanda modunda açıp bir .sub dosyasını yükler. Resmi yazılımda
     * her .sub dosyası tek bir sinyal taşır (IR gibi adlı alt düğmeler yok): [sendSubGhz] ile gönderilir.
     */
    suspend fun openSubGhzRemote(path: String) = openRpcApp(APP_SUBGHZ, path)

    /** Yüklü Sub-GHz sinyalini bir kez gönderir (verici başlat + durdur, tek RPC isteğinde). */
    suspend fun sendSubGhz() {
        call(FlipperRpc.F_APP_BUTTON_PRESS_RELEASE_REQUEST, FlipperRpc.buttonPressBody(""), 6000)
    }

    /*
     * Kart/anahtar taklidi: resmi yazılımda iButton, NFC ve 125 kHz RFID uygulamaları RPC modunda dosya
     * yüklenir yüklenmez taklide başlar; durdurmak için [exitApp] çağrılır.
     */

    suspend fun openIButtonEmulate(path: String) = openRpcApp(APP_IBUTTON, path)

    suspend fun openNfcEmulate(path: String) = openRpcApp(APP_NFC, path)

    suspend fun openRfidEmulate(path: String) = openRpcApp(APP_RFID, path)

    // ---- Depolama ve sistem ---------------------------------------------------------------------

    /** SD karttaki bir dosyayı (ya da boş dizini) siler. */
    suspend fun delete(path: String) {
        call(FlipperRpc.F_STORAGE_DELETE_REQUEST, FlipperRpc.pathBody(path))
    }

    /** Flipper'ı yeniden başlatır. Cihaz yanıt vermeden kapanır; bağlantının kopması beklenen sonuçtur. */
    suspend fun reboot() {
        if (!isReady) throw IllegalStateException("Flipper bağlı değil")
        runCatching { call(FlipperRpc.F_REBOOT_REQUEST, timeoutMs = 1500) }
    }

    // ---- GPIO (genişletme pinleri) --------------------------------------------------------------

    suspend fun gpioSetPinMode(pin: Int, output: Boolean) {
        call(FlipperRpc.F_GPIO_SET_PIN_MODE, FlipperRpc.gpioSetPinModeBody(pin, output))
    }

    suspend fun gpioSetInputPull(pin: Int, pull: Int) {
        call(FlipperRpc.F_GPIO_SET_INPUT_PULL, FlipperRpc.gpioSetInputPullBody(pin, pull))
    }

    suspend fun gpioGetPinMode(pin: Int): Boolean? =
        FlipperRpc.parseGpioPinMode(call(FlipperRpc.F_GPIO_GET_PIN_MODE, FlipperRpc.gpioPinBody(pin)))

    /** 8 pinin modunu (çıkış mı) tek yazmada okur; sırayla [FlipperRpc.GPIO_PINS]. */
    suspend fun gpioGetAllModes(): List<Boolean?> =
        callBatch(FlipperRpc.GPIO_PINS.map { (_, _, pin) -> FlipperRpc.F_GPIO_GET_PIN_MODE to FlipperRpc.gpioPinBody(pin) })
            .map { FlipperRpc.parseGpioPinMode(it) }

    suspend fun gpioWritePin(pin: Int, value: Boolean) {
        call(FlipperRpc.F_GPIO_WRITE_PIN, FlipperRpc.gpioWritePinBody(pin, value))
    }

    suspend fun gpioReadPin(pin: Int): Boolean? =
        FlipperRpc.parseGpioValue(call(FlipperRpc.F_GPIO_READ_PIN, FlipperRpc.gpioPinBody(pin)))

    suspend fun gpioGetOtgMode(): Boolean? =
        FlipperRpc.parseGpioOtgMode(call(FlipperRpc.F_GPIO_GET_OTG_MODE))

    suspend fun gpioSetOtgMode(on: Boolean) {
        call(FlipperRpc.F_GPIO_SET_OTG_MODE, FlipperRpc.gpioSetOtgModeBody(on))
    }

    companion object {
        /** Flipper yükleyicisinin tanıdığı uygulama adları (firmware application.fam `name`). */
        const val APP_INFRARED = "Infrared"
        const val APP_SUBGHZ = "Sub-GHz"
        const val APP_IBUTTON = "iButton"
        const val APP_NFC = "NFC"
        const val APP_RFID = "125 kHz RFID"
        const val APP_BADUSB = "Bad USB"
        const val APP_U2F = "U2F"

        private const val DEFAULT_BUFFER = 1024
        private const val MAX_CHUNK = 486
        private const val MAX_RETRY = 3
        private const val MAX_READY_RETRY = 2
        private const val MAX_READ_BYTES = 256 * 1024L
        private const val MAX_WRITE_BYTES = 96 * 1024
        private const val WRITE_CHUNK = 512
    }
}
