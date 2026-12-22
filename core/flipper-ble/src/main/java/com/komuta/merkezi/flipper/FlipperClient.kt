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
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import com.komuta.merkezi.flipper.proto.FrameAssembler
import kotlinx.coroutines.CoroutineScope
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

    private val _events = MutableStateFlow<List<String>>(emptyList())
    /** Bağlantı adımlarının son kayıtları (teşhis için ekranda ve günlükte gösterilir). */
    val events: StateFlow<List<String>> = _events.asStateFlow()

    private fun ev(text: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        _events.value = (_events.value + "$t $text").takeLast(12)
    }

    private var gatt: BluetoothGatt? = null
    private var triedExplicitBond = false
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
        assembler.reset()
        freeBuffer = DEFAULT_BUFFER
        _info.value = null
    }

    private fun closeGatt() {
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
        freeBuffer = DEFAULT_BUFFER
        _info.value = null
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
        // Eski önbelleği temizle (Flipper yazılımı güncellenmişse eski servis listesi kalabilir)
        try { g.javaClass.getMethod("refresh").invoke(g) } catch (_: Exception) { }
        if (!g.discoverServices()) fail("Servis keşfi başlatılamadı")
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
                failAllPending()
                freeBuffer = DEFAULT_BUFFER
                try { g.close() } catch (_: Exception) { }
                if (gatt === g) gatt = null
                writeChar = null; notifyChar = null; flowChar = null
                _info.value = null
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
                if (authIssue && !isBonded()) {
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
        val ok = if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            g.writeDescriptor(cccd)
        }
        if (!ok) {
            if (next === notifyChar) fail("Bildirimler açılamadı", true) else enableNextNotification(g)
        }
    }

    private fun onFlowRead(g: BluetoothGatt, uuid: java.util.UUID, value: ByteArray, status: Int) {
        if (gatt !== g || uuid != FlipperUuids.FLOW_CONTROL) return
        if (status == BluetoothGatt.GATT_SUCCESS) updateFlow(value)
        if (!isReady) becomeReady()
    }

    private fun becomeReady() {
        stepJob?.cancel()
        timeoutJob?.cancel(); timeoutJob = null
        attempts = 0
        assembler.reset()
        ev("RPC oturumu hazır (MTU $mtu, tampon $freeBuffer)")
        _state.value = FlipperConnectionState(FlipperStatus.READY, targetName, target?.address, "RPC oturumu hazır")
        scope.launch { refreshInfo() }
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
        val g = gatt ?: throw IllegalStateException("Bağlı değil")
        val c = writeChar ?: throw IllegalStateException("Bağlı değil")
        val chunkSize = (mtu - 3).coerceIn(20, MAX_CHUNK)
        writeMutex.withLock {
            var offset = 0
            while (offset < data.size) {
                val end = minOf(data.size, offset + chunkSize)
                val chunk = data.copyOfRange(offset, end)
                waitForBuffer(chunk.size)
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
                freeBuffer = (freeBuffer - chunk.size).coerceAtLeast(0)
                _traffic.tryEmit(FlipperTraffic(true, chunk))
                offset = end
            }
        }
    }

    /** Flipper'ın RX tamponunda [needed] bayt yer açılana dek bekler (en çok 2,5 sn; sonra yine de dener). */
    private suspend fun waitForBuffer(needed: Int) {
        if (flowChar == null || freeBuffer >= needed) return
        try {
            withTimeout(2500) {
                while (freeBuffer < needed) flowSignal.receive()
            }
        } catch (_: TimeoutCancellationException) {
            freeBuffer = DEFAULT_BUFFER
        }
    }

    /**
     * Birden çok RPC isteğini tek yazmada gönderir ve her birinin (has_next zinciri dahil) tüm yanıt çerçevelerini toplar.
     */
    suspend fun callBatch(requests: List<Pair<Int, ByteArray>>, timeoutMs: Long = 10_000): List<List<RpcFrame>> {
        if (!isReady) throw IllegalStateException("Flipper bağlı değil")
        val ids = requests.map { nextId.incrementAndGet() }
        val channels = ids.map { Channel<RpcFrame>(Channel.UNLIMITED) }
        ids.forEachIndexed { i, id -> pending[id] = channels[i] }
        try {
            val payload = ByteArrayOutputStream()
            requests.forEachIndexed { i, (field, body) ->
                payload.write(FrameAssembler.delimit(FlipperRpc.request(ids[i], field, body)))
            }
            write(payload.toByteArray())
            return withTimeout(timeoutMs) {
                channels.map { channel ->
                    val frames = ArrayList<RpcFrame>()
                    while (true) {
                        val frame = channel.receive()
                        if (frame.status != 0) throw FlipperRpcException(frame.status)
                        frames += frame
                        if (!frame.hasNext) break
                    }
                    frames
                }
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

    suspend fun refreshInfo(): FlipperInfo? = try {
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
        FlipperInfo(device + power, sd?.first?.takeIf { it > 0 }, sd?.second).also { _info.value = it }
    } catch (e: Exception) {
        null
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

    suspend fun readFile(path: String): ByteArray {
        val size = try { fileSize(path) } catch (_: Exception) { null }
        if (size != null && size > MAX_READ_BYTES) {
            throw IllegalStateException("Dosya çok büyük (${size / 1024} KB). En çok ${MAX_READ_BYTES / 1024} KB açılır")
        }
        return FlipperRpc.parseReadData(call(FlipperRpc.F_STORAGE_READ_REQUEST, FlipperRpc.pathBody(path), 45_000))
    }

    /** Uygulamayı başlatır; başka (RPC ile açılmış) uygulama açıksa önce kapatıp bir kez daha dener. */
    suspend fun startApp(name: String, args: String = "") {
        try {
            call(FlipperRpc.F_APP_START_REQUEST, FlipperRpc.appStartBody(name, args))
        } catch (e: FlipperRpcException) {
            if (e.status != 17 && e.status != 4) throw e
            runCatching { call(FlipperRpc.F_APP_EXIT_REQUEST) }
            delay(600)
            call(FlipperRpc.F_APP_START_REQUEST, FlipperRpc.appStartBody(name, args))
        }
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

    suspend fun startScreenStream() {
        call(FlipperRpc.F_GUI_START_STREAM)
    }

    suspend fun stopScreenStream() {
        runCatching { call(FlipperRpc.F_GUI_STOP_STREAM, timeoutMs = 3000) }
    }

    /** Ekran akışını arka planda kapatır (ekrandan çıkarken, bileşen kapsamı iptal olduğunda). */
    fun stopScreenStreamAsync() {
        if (isReady) scope.launch { stopScreenStream() }
    }

    /** Flipper'ın saatini telefonun saatine eşitler. */
    suspend fun syncClock() {
        call(FlipperRpc.F_SET_DATETIME_REQUEST, FlipperRpc.dateTimeBody(java.util.Calendar.getInstance()))
    }

    /** Flipper'da sesli/ışıklı/titreşimli uyarı verir ("Flipper'ı bul"). */
    suspend fun findDevice() {
        call(FlipperRpc.F_ALERT_REQUEST)
    }

    /** Infrared uygulamasını uzaktan kumanda modunda açıp bir .ir dosyasını yükler. */
    suspend fun openInfraredRemote(path: String) {
        startApp("Infrared", "RPC")
        var last: Exception? = null
        repeat(6) {
            delay(if (it == 0) 500 else 400)
            try {
                call(FlipperRpc.F_APP_LOAD_FILE_REQUEST, FlipperRpc.loadFileBody(path))
                return
            } catch (e: FlipperRpcException) {
                last = e
                if (e.status != 21) throw e // uygulama henüz hazır değil: yeniden dene
            }
        }
        throw last ?: IllegalStateException("Infrared uygulaması açılamadı")
    }

    /** Yüklü uzaktan kumandada adı verilen düğmeyi gönderir (basma + bırakma). */
    suspend fun pressInfraredButton(name: String) {
        call(FlipperRpc.F_APP_BUTTON_PRESS_REQUEST, FlipperRpc.buttonPressBody(name))
        delay(120)
        call(FlipperRpc.F_APP_BUTTON_RELEASE_REQUEST)
    }

    private companion object {
        const val DEFAULT_BUFFER = 1024
        const val MAX_CHUNK = 486
        const val MAX_RETRY = 3
        const val MAX_READ_BYTES = 256 * 1024L
    }
}
