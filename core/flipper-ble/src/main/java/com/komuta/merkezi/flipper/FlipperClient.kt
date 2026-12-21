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
import kotlinx.coroutines.TimeoutCancellationException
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class FlipperStatus { DISCONNECTED, BONDING, CONNECTING, DISCOVERING, READY, ERROR }

data class FlipperConnectionState(
    val status: FlipperStatus = FlipperStatus.DISCONNECTED,
    val deviceName: String? = null,
    val address: String? = null,
    val message: String? = null,
)

/** BLE üzerinden gelen/giden ham RPC baytları (hex dump ekranı için). */
class FlipperTraffic(val outgoing: Boolean, val bytes: ByteArray)

/**
 * Flipper Zero ile Serial-over-BLE (RPC / protobuf) konuşan GATT istemcisi.
 * Gerçek eşleştirme (bonding), MTU pazarlığı, bildirim aboneliği ve istek/yanıt eşlemesi yapar.
 */
@SuppressLint("MissingPermission")
class FlipperClient(private val context: Context, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(FlipperConnectionState())
    val state: StateFlow<FlipperConnectionState> = _state.asStateFlow()

    private val _info = MutableStateFlow<FlipperInfo?>(null)
    val info: StateFlow<FlipperInfo?> = _info.asStateFlow()

    private val _traffic = MutableSharedFlow<FlipperTraffic>(extraBufferCapacity = 64)
    val traffic: SharedFlow<FlipperTraffic> = _traffic.asSharedFlow()

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var notifyChar: BluetoothGattCharacteristic? = null
    private var mtu = 23
    private var bondReceiver: BroadcastReceiver? = null

    private val assembler = FrameAssembler()
    private val nextId = AtomicInteger(0)
    private val pending = ConcurrentHashMap<Int, Channel<RpcFrame>>()
    private val writeMutex = Mutex()
    private val writeResults = Channel<Int>(Channel.CONFLATED)

    val isReady: Boolean get() = _state.value.status == FlipperStatus.READY

    // ---- Bağlantı ----------------------------------------------------------------------------

    fun connect(address: String, displayName: String?) {
        disconnect()
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            fail("Bluetooth kapalı")
            return
        }
        val device = try {
            adapter.getRemoteDevice(address)
        } catch (e: IllegalArgumentException) {
            fail("Geçersiz cihaz adresi")
            return
        }
        val name = displayName ?: device.name ?: "Flipper"
        try {
            if (device.bondState == BluetoothDevice.BOND_BONDED) {
                _state.value = FlipperConnectionState(FlipperStatus.CONNECTING, name, address, "GATT bağlanıyor")
                openGatt(device)
            } else {
                _state.value = FlipperConnectionState(
                    FlipperStatus.BONDING, name, address,
                    "Eşleşme isteniyor: Flipper ekranındaki PIN kodunu telefona girin",
                )
                waitForBond(device, name)
                if (!device.createBond()) fail("Eşleşme başlatılamadı")
            }
        } catch (e: SecurityException) {
            fail("Bluetooth izni verilmedi")
        }
    }

    fun disconnect() {
        unregisterBondReceiver()
        failAllPending()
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
        assembler.reset()
        _info.value = null
        _state.value = FlipperConnectionState()
    }

    private fun fail(message: String) {
        unregisterBondReceiver()
        failAllPending()
        gatt?.let {
            try {
                it.disconnect()
                it.close()
            } catch (_: Exception) {
            }
        }
        gatt = null
        _info.value = null
        _state.value = FlipperConnectionState(FlipperStatus.ERROR, _state.value.deviceName, _state.value.address, message)
    }

    private fun failAllPending() {
        pending.values.forEach { it.close(IllegalStateException("Bağlantı koptu")) }
        pending.clear()
    }

    private fun waitForBond(device: BluetoothDevice, name: String) {
        unregisterBondReceiver()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val d = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                }
                if (d?.address != device.address) return
                when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)) {
                    BluetoothDevice.BOND_BONDED -> {
                        unregisterBondReceiver()
                        _state.value = FlipperConnectionState(FlipperStatus.CONNECTING, name, device.address, "Eşleşti, GATT bağlanıyor")
                        openGatt(device)
                    }
                    BluetoothDevice.BOND_NONE -> fail("Eşleşme reddedildi ya da zaman aşımına uğradı")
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

    private fun unregisterBondReceiver() {
        bondReceiver?.let {
            try {
                context.unregisterReceiver(it)
            } catch (_: IllegalArgumentException) {
            }
        }
        bondReceiver = null
    }

    private fun openGatt(device: BluetoothDevice) {
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                _state.value = _state.value.copy(status = FlipperStatus.DISCOVERING, message = "MTU pazarlığı / servis keşfi")
                if (!g.requestMtu(512)) g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                val wasReady = isReady
                failAllPending()
                try {
                    g.close()
                } catch (_: Exception) {
                }
                if (gatt === g) gatt = null
                _info.value = null
                _state.value = if (wasReady || status == BluetoothGatt.GATT_SUCCESS) {
                    FlipperConnectionState(FlipperStatus.DISCONNECTED, _state.value.deviceName, _state.value.address, "Bağlantı sonlandı")
                } else {
                    FlipperConnectionState(FlipperStatus.ERROR, _state.value.deviceName, _state.value.address, "Bağlantı kurulamadı (GATT $status)")
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, newMtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) mtu = newMtu
            g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val service = g.getService(FlipperUuids.SERIAL_SERVICE)
            val w = service?.getCharacteristic(FlipperUuids.SERIAL_WRITE)
            val n = service?.getCharacteristic(FlipperUuids.SERIAL_NOTIFY)
            if (status != BluetoothGatt.GATT_SUCCESS || w == null || n == null) {
                fail("Flipper seri servisi bulunamadı")
                return
            }
            writeChar = w
            notifyChar = n
            g.setCharacteristicNotification(n, true)
            val cccd = n.getDescriptor(FlipperUuids.CCCD)
            if (cccd == null) {
                fail("Bildirim tanımlayıcısı yok")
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
            if (!ok) fail("Bildirimler açılamadı")
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (descriptor.uuid != FlipperUuids.CCCD) return
            if (status == BluetoothGatt.GATT_SUCCESS) {
                assembler.reset()
                _state.value = _state.value.copy(status = FlipperStatus.READY, message = "RPC oturumu hazır")
                scope.launch { refreshInfo() }
            } else {
                fail("Bildirim aboneliği reddedildi (GATT $status)")
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            writeResults.trySend(status)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            handleRx(value)
        }

        @Deprecated("API 33 öncesi")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) {
                @Suppress("DEPRECATION")
                handleRx(characteristic.value ?: return)
            }
        }
    }

    private fun handleRx(bytes: ByteArray) {
        _traffic.tryEmit(FlipperTraffic(false, bytes))
        for (message in assembler.feed(bytes)) {
            val frame = FlipperRpc.parseFrame(message)
            pending[frame.commandId]?.trySend(frame)
        }
    }

    // ---- Yazma / RPC -------------------------------------------------------------------------

    private suspend fun write(data: ByteArray) {
        val g = gatt ?: throw IllegalStateException("Bağlı değil")
        val c = writeChar ?: throw IllegalStateException("Bağlı değil")
        val chunkSize = (mtu - 3).coerceIn(20, 512)
        writeMutex.withLock {
            var offset = 0
            while (offset < data.size) {
                val end = minOf(data.size, offset + chunkSize)
                val chunk = data.copyOfRange(offset, end)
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
                _traffic.tryEmit(FlipperTraffic(true, chunk))
                offset = end
            }
        }
    }

    /** Bir RPC isteği gönderir ve (has_next zinciri dahil) tüm yanıt çerçevelerini toplar. */
    suspend fun call(field: Int, body: ByteArray = ByteArray(0), timeoutMs: Long = 10_000): List<RpcFrame> {
        if (!isReady) throw IllegalStateException("Flipper bağlı değil")
        val id = nextId.incrementAndGet()
        val channel = Channel<RpcFrame>(Channel.UNLIMITED)
        pending[id] = channel
        try {
            write(FrameAssembler.delimit(FlipperRpc.request(id, field, body)))
            return withTimeout(timeoutMs) {
                val frames = ArrayList<RpcFrame>()
                while (true) {
                    val frame = channel.receive()
                    if (frame.status != 0) throw FlipperRpcException(frame.status)
                    frames += frame
                    if (!frame.hasNext) break
                }
                frames
            }
        } catch (e: TimeoutCancellationException) {
            throw IllegalStateException("Flipper yanıt vermedi (zaman aşımı)")
        } finally {
            pending.remove(id)
            channel.close()
        }
    }

    // ---- Yüksek seviye komutlar ----------------------------------------------------------------

    suspend fun refreshInfo(): FlipperInfo? = try {
        val device = FlipperRpc.parseKeyValue(call(FlipperRpc.F_DEVICE_INFO_REQUEST))
        val sd = try {
            FlipperRpc.parseStorageInfo(call(FlipperRpc.F_STORAGE_INFO_REQUEST, FlipperRpc.pathBody("/ext")))
        } catch (_: Exception) {
            null
        }
        FlipperInfo(device, sd?.first?.takeIf { it > 0 }, sd?.second).also { _info.value = it }
    } catch (e: Exception) {
        null
    }

    suspend fun ping(): Boolean = try {
        call(FlipperRpc.F_PING_REQUEST)
        true
    } catch (_: Exception) {
        false
    }

    suspend fun list(path: String): List<FlipperFile> =
        FlipperRpc.parseFileList(call(FlipperRpc.F_STORAGE_LIST_REQUEST, FlipperRpc.pathBody(path)))
            .sortedWith(compareByDescending<FlipperFile> { it.isDirectory }.thenBy { it.name.lowercase() })

    suspend fun readFile(path: String): ByteArray =
        FlipperRpc.parseReadData(call(FlipperRpc.F_STORAGE_READ_REQUEST, FlipperRpc.pathBody(path), 30_000))

    suspend fun startApp(name: String, args: String = "") {
        call(FlipperRpc.F_APP_START_REQUEST, FlipperRpc.appStartBody(name, args))
    }

    suspend fun sendInput(key: Int, type: Int = FlipperRpc.InputType.SHORT) {
        call(FlipperRpc.F_GUI_INPUT_REQUEST, FlipperRpc.inputBody(key, type))
    }

    /** Kayıtlı bir .ir uzak kumandasını Flipper'da açıp [buttonIndex]. düğmeyi tetikler. */
    suspend fun triggerInfraredButton(path: String, buttonIndex: Int) {
        startApp("Infrared", path)
        delay(900)
        repeat(buttonIndex) {
            sendInput(FlipperRpc.InputKey.DOWN)
            delay(120)
        }
        sendInput(FlipperRpc.InputKey.OK)
    }
}
