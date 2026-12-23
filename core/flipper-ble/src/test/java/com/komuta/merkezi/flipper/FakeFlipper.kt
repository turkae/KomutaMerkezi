package com.komuta.merkezi.flipper

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothProfile
import com.komuta.merkezi.flipper.proto.FrameAssembler
import com.komuta.merkezi.flipper.proto.ProtoReader
import com.komuta.merkezi.flipper.proto.ProtoWriter
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowBluetoothGatt
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Resmi Flipper yazılımının (serial_service.c, rpc_app.c, rpc_gui.c) davranışını taklit eden sahte cihaz:
 * TX yalnız INDICATE, akış denetimi hakkı tam sıfırlanınca yenilenir, ikinci .ir yüklemesi yanıtsız kalır.
 */
object FakeFlipper {
    private const val BUFFER = 1024

    var exec = Executors.newSingleThreadScheduledExecutor()
    lateinit var service: BluetoothGattService
    lateinit var rx: BluetoothGattCharacteristic
    lateinit var tx: BluetoothGattCharacteristic
    lateinit var flow: BluetoothGattCharacteristic

    @Volatile var mtu = 247
    @Volatile var connectCount = 0
    @Volatile var budget = BUFFER
    @Volatile var violations = 0
    @Volatile var txCccd: ByteArray? = null
    @Volatile var flowCccd: ByteArray? = null
    /** İlk N bağlantıda yanıtlar kaybolur. */
    @Volatile var muteConnections = 0
    /** İlk bağlantıda ilk istekte bağlantı kopar. */
    @Volatile var dropOnFirstRequest = false
    @Volatile var appOpen: String? = null
    @Volatile var rpcApp = false
    @Volatile var loadedFile: String? = null
    /** Elle açılmış uygulamadan çıkmak için gereken GERİ sayısı. */
    @Volatile var backsNeeded = 0
    /** true ise GERİ uygulamayı kapatmaz, yalnız "Çıkılsın mı?" onayını gösterir; SOL ile onaylanır
     * (GPIO/NFC/Infrared/iButton gibi resmi uygulamaların gerçek davranışı). */
    @Volatile var needsExitConfirm = false
    @Volatile var exitConfirmShown = false
    @Volatile var streaming = false
    @Volatile var listFrames = 2
    @Volatile var listFrameDelayMs = 0L
    val buttons = java.util.Collections.synchronizedList(ArrayList<String>())
    /** Gönderilen (press+release ile tetiklenen) Sub-GHz dosyaları. */
    val subghzSent = java.util.Collections.synchronizedList(ArrayList<String>())
    /** GPIO pin durumu: true = ÇIKIŞ. Gerçek yazılımda varsayılan durum tanımsız; testler kendi ayarlar. */
    val pinMode = java.util.Collections.synchronizedMap(HashMap<Int, Boolean>())
    /** ÇIKIŞ pinlerinde yazılan değer, GİRİŞ pinlerinde testin önceden ayarladığı (dış dünya) değer. */
    val pinValue = java.util.Collections.synchronizedMap(HashMap<Int, Boolean>())
    @Volatile var otgMode = false
    val written = java.util.Collections.synchronizedMap(HashMap<String, ByteArray>())
    val deleted = java.util.Collections.synchronizedList(ArrayList<String>())
    private val partial = HashMap<Int, ByteArray>()
    @Volatile var writeFrames = 0
    private var assembler = FrameAssembler()

    fun reset() {
        exec.shutdownNow()
        exec = Executors.newSingleThreadScheduledExecutor()
        mtu = 247; connectCount = 0; budget = BUFFER; violations = 0; txCccd = null; flowCccd = null
        muteConnections = 0; dropOnFirstRequest = false; appOpen = null; rpcApp = false; loadedFile = null
        backsNeeded = 0; needsExitConfirm = false; exitConfirmShown = false; streaming = false; listFrames = 2; listFrameDelayMs = 0; buttons.clear()
        subghzSent.clear(); pinMode.clear(); pinValue.clear(); otgMode = false; written.clear(); deleted.clear(); partial.clear(); writeFrames = 0
        assembler = FrameAssembler()
        service = BluetoothGattService(FlipperUuids.SERIAL_SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        rx = BluetoothGattCharacteristic(
            FlipperUuids.SERIAL_WRITE,
            BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE or BluetoothGattCharacteristic.PROPERTY_READ,
            0,
        )
        tx = BluetoothGattCharacteristic(FlipperUuids.SERIAL_NOTIFY, BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_INDICATE, 0)
        flow = BluetoothGattCharacteristic(FlipperUuids.FLOW_CONTROL, BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY, 0)
        for (c in listOf(tx, flow)) c.addDescriptor(BluetoothGattDescriptor(FlipperUuids.CCCD, BluetoothGattDescriptor.PERMISSION_WRITE))
        service.addCharacteristic(rx)
        service.addCharacteristic(tx)
        service.addCharacteristic(flow)
    }

    fun newConnection() {
        connectCount++
        budget = BUFFER
        txCccd = null; flowCccd = null
        streaming = false
        assembler = FrameAssembler()
    }

    private fun be32(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
    fun flowValue() = be32(BUFFER)

    private fun notify(gatt: BluetoothGatt, cb: BluetoothGattCallback, c: BluetoothGattCharacteristic, value: ByteArray) {
        if (android.os.Build.VERSION.SDK_INT >= 33) cb.onCharacteristicChanged(gatt, c, value)
        else {
            @Suppress("DEPRECATION")
            c.value = value
            @Suppress("DEPRECATION")
            cb.onCharacteristicChanged(gatt, c)
        }
    }

    /** Telefondan gelen yazma. Gerçek cihazdaki gibi yeni akış hakkı, yazma onayından ÖNCE gelebilir. */
    fun onWrite(gatt: BluetoothGatt, cb: BluetoothGattCallback, data: ByteArray) {
        if (data.size > budget || data.size > mtu - 3) violations++
        budget -= minOf(budget, data.size)
        if (dropOnFirstRequest && connectCount == 1) {
            cb.onConnectionStateChange(gatt, 8, BluetoothProfile.STATE_DISCONNECTED)
            return
        }
        val responses = ArrayList<Pair<ByteArray, Long>>()
        for (msg in assembler.feed(data)) responses += handle(msg)
        if (budget == 0) {
            budget = BUFFER
            if (flowCccd != null) notify(gatt, cb, flow, be32(BUFFER))
        }
        cb.onCharacteristicWrite(gatt, rx, BluetoothGatt.GATT_SUCCESS)
        if (connectCount <= muteConnections) return
        // Flipper yalnız INDICATE: yanlış CCCD değeri yazıldıysa hiçbir şey gelmez
        if (txCccd?.contentEquals(BluetoothGattDescriptor.ENABLE_INDICATION_VALUE) != true) return
        var at = 0L
        for ((bytes, gap) in responses) {
            at += gap
            exec.schedule({
                var off = 0
                while (off < bytes.size) {
                    val end = minOf(bytes.size, off + minOf(mtu - 3, 243))
                    notify(gatt, cb, tx, bytes.copyOfRange(off, end))
                    off = end
                }
            }, at, TimeUnit.MILLISECONDS)
        }
    }

    private fun frame(id: Int, field: Int, content: ByteArray = ByteArray(0), status: Int = 0, hasNext: Boolean = false): Pair<ByteArray, Long> =
        FrameAssembler.delimit(
            ProtoWriter().apply {
                uint(1, id.toLong())
                if (status != 0) uint(2, status.toLong())
                if (hasNext) bool(3, true)
                bytes(field, content)
            }.toByteArray(),
        ) to 0L

    private fun kv(k: String, v: String) = ProtoWriter().apply { string(1, k); string(2, v) }.toByteArray()

    private fun screen() = frame(0, FlipperRpc.F_GUI_SCREEN_FRAME, ProtoWriter().apply { bytes(1, ByteArray(1024) { (it % 7).toByte() }) }.toByteArray())

    private fun handle(message: ByteArray): List<Pair<ByteArray, Long>> {
        var id = 0
        var field = 0
        var body = ByteArray(0)
        for (f in ProtoReader.parse(message)) {
            if (f.number == 1 && f.wire == 0) id = f.varint.toInt()
            else if (f.wire == 2) { field = f.number; body = f.bytes }
        }
        val args = ProtoReader.parse(body)
        fun str(n: Int) = args.firstOrNull { it.number == n }?.string().orEmpty()
        fun num(n: Int) = args.firstOrNull { it.number == n }?.varint?.toInt() ?: 0
        fun ok() = listOf(frame(id, 4))
        fun err(s: Int) = listOf(frame(id, 4, status = s))
        fun pairs(field: Int, items: List<Pair<String, String>>) =
            items.mapIndexed { i, p -> frame(id, field, kv(p.first, p.second), hasNext = i < items.lastIndex) }
        return when (field) {
            FlipperRpc.F_PING_REQUEST -> listOf(frame(id, 6, body))
            FlipperRpc.F_DEVICE_INFO_REQUEST -> pairs(33, listOf(
                "hardware_name" to "Testo", "hardware_model" to "Flipper Zero", "hardware_ver" to "12",
                "firmware_version" to "1.3.4", "firmware_origin_fork" to "Official",
                "radio_stack_type" to "1", "radio_stack_major" to "1", "radio_stack_minor" to "20", "radio_stack_sub" to "0",
            ))
            FlipperRpc.F_POWER_INFO_REQUEST -> pairs(45, listOf("charge_level" to "87", "charge_state" to "charging", "battery_temp" to "27"))
            FlipperRpc.F_STORAGE_INFO_REQUEST -> listOf(frame(id, 29, ProtoWriter().apply { uint(1, 32_000_000_000); uint(2, 16_000_000_000) }.toByteArray()))
            FlipperRpc.F_STORAGE_LIST_REQUEST -> {
                val reqPath = str(1)
                val ext = when {
                    reqPath.contains("subghz") -> ".sub"
                    reqPath.contains("ibutton") -> ".ibtn"
                    else -> ".ir"
                }
                (0 until listFrames).map { i ->
                    val entry = ProtoWriter().apply { message(1) { uint(1, 0); string(2, "dosya$i$ext"); uint(3, 10) } }.toByteArray()
                    frame(id, 8, entry, hasNext = i < listFrames - 1).first to listFrameDelayMs
                }
            }
            FlipperRpc.F_APP_START_REQUEST -> if (appOpen != null) err(17) else {
                appOpen = str(1); rpcApp = str(2) == "RPC"; loadedFile = null; ok()
            }
            FlipperRpc.F_APP_EXIT_REQUEST -> if (appOpen != null && rpcApp) { appOpen = null; loadedFile = null; ok() } else err(21)
            FlipperRpc.F_APP_LOAD_FILE_REQUEST -> when {
                appOpen == null || !rpcApp -> err(21)
                loadedFile != null -> emptyList() // gerçek Infrared uygulaması ikinci yüklemeye yanıt vermez
                else -> { loadedFile = str(1); ok() }
            }
            FlipperRpc.F_APP_BUTTON_PRESS_REQUEST -> if (loadedFile == null) err(21) else { buttons += "$loadedFile:${str(1)}"; ok() }
            FlipperRpc.F_APP_BUTTON_RELEASE_REQUEST -> ok()
            FlipperRpc.F_APP_BUTTON_PRESS_RELEASE_REQUEST -> if (loadedFile == null) err(21) else { subghzSent += loadedFile!!; ok() }
            FlipperRpc.F_GPIO_SET_PIN_MODE -> {
                val pin = num(1); val isOutput = num(2) == 0
                pinMode[pin] = isOutput
                if (isOutput) pinValue[pin] = false
                ok()
            }
            FlipperRpc.F_GPIO_SET_INPUT_PULL -> ok()
            FlipperRpc.F_STORAGE_DELETE_REQUEST -> if (str(1) in deleted) err(7) else { deleted += str(1); ok() }
            FlipperRpc.F_GET_DATETIME_REQUEST -> {
                val dt = ProtoWriter().apply { uint(1, 13); uint(2, 5); uint(3, 9); uint(4, 23); uint(5, 12); uint(6, 2026); uint(7, 3) }.toByteArray()
                listOf(frame(id, FlipperRpc.F_GET_DATETIME_RESPONSE, ProtoWriter().apply { bytes(1, dt) }.toByteArray()))
            }
            FlipperRpc.F_STORAGE_WRITE_REQUEST -> {
                val file = args.first { it.number == 2 }.bytes
                val part = ProtoReader.parse(file).first { it.number == 4 }.bytes
                val more = ProtoReader.parse(message).any { it.number == 3 && it.varint != 0L }
                partial[id] = (partial[id] ?: ByteArray(0)) + part
                // Gerçek firmware gibi: yanıt yalnız son parçadan sonra
                if (more) emptyList() else { written[str(1)] = partial.remove(id)!!; writeFrames++; ok() }
            }
            FlipperRpc.F_GPIO_GET_PIN_MODE -> {
                val isOutput = pinMode[num(1)] == true
                listOf(frame(id, FlipperRpc.F_GPIO_GET_PIN_MODE_RESPONSE, ProtoWriter().apply { uint(1, if (isOutput) 0L else 1L) }.toByteArray()))
            }
            FlipperRpc.F_GPIO_READ_PIN -> {
                val pin = num(1)
                if (pinMode[pin] == true) err(58)
                else listOf(frame(id, FlipperRpc.F_GPIO_READ_PIN_RESPONSE, ProtoWriter().apply { uint(2, if (pinValue[pin] == true) 1L else 0L) }.toByteArray()))
            }
            FlipperRpc.F_GPIO_WRITE_PIN -> {
                val pin = num(1)
                if (pinMode[pin] != true) err(58)
                else { pinValue[pin] = num(2) != 0; ok() }
            }
            FlipperRpc.F_GPIO_GET_OTG_MODE ->
                listOf(frame(id, FlipperRpc.F_GPIO_GET_OTG_MODE_RESPONSE, ProtoWriter().apply { uint(1, if (otgMode) 1L else 0L) }.toByteArray()))
            FlipperRpc.F_GPIO_SET_OTG_MODE -> { otgMode = num(1) != 0; ok() }
            FlipperRpc.F_GUI_START_STREAM -> if (streaming) err(19) else { streaming = true; ok() + screen() }
            FlipperRpc.F_GUI_STOP_STREAM -> { streaming = false; ok() }
            FlipperRpc.F_GUI_INPUT_REQUEST -> {
                if (num(2) == FlipperRpc.InputType.SHORT && appOpen != null && !rpcApp) {
                    when (num(1)) {
                        FlipperRpc.InputKey.BACK ->
                            if (needsExitConfirm) exitConfirmShown = true
                            else if (--backsNeeded <= 0) appOpen = null
                        // Gerçek firmware: "Çıkılsın mı?" onayında SOL = Çık, SAĞ = Kal
                        FlipperRpc.InputKey.LEFT ->
                            if (needsExitConfirm && exitConfirmShown) { appOpen = null; exitConfirmShown = false }
                    }
                }
                ok()
            }
            else -> ok()
        }
    }
}

@Implements(BluetoothGatt::class)
class FakeGattShadow : ShadowBluetoothGatt() {
    @RealObject
    lateinit var real: BluetoothGatt

    private fun later(ms: Long = 5, block: (BluetoothGattCallback) -> Unit) {
        FakeFlipper.exec.schedule({ block(gattCallback) }, ms, TimeUnit.MILLISECONDS)
    }

    override fun setGattCallback(bluetoothGattCallback: BluetoothGattCallback?) {
        super.setGattCallback(bluetoothGattCallback)
        FakeFlipper.newConnection()
        later(30) { it.onConnectionStateChange(real, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED) }
    }

    @Implementation
    override fun requestMtu(mtu: Int): Boolean {
        later { it.onMtuChanged(real, FakeFlipper.mtu, BluetoothGatt.GATT_SUCCESS) }
        return true
    }

    @Implementation
    override fun discoverServices(): Boolean {
        later { it.onServicesDiscovered(real, BluetoothGatt.GATT_SUCCESS) }
        return true
    }

    @Implementation
    override fun getService(uuid: java.util.UUID): BluetoothGattService? =
        if (uuid == FlipperUuids.SERIAL_SERVICE) FakeFlipper.service else null

    @Implementation
    override fun setCharacteristicNotification(characteristic: BluetoothGattCharacteristic, enable: Boolean): Boolean = true

    private fun descriptorWritten(d: BluetoothGattDescriptor, value: ByteArray) {
        if (d.characteristic === FakeFlipper.tx) FakeFlipper.txCccd = value.copyOf() else FakeFlipper.flowCccd = value.copyOf()
        later { it.onDescriptorWrite(real, d, BluetoothGatt.GATT_SUCCESS) }
    }

    @Implementation
    override fun writeDescriptor(descriptor: BluetoothGattDescriptor): Boolean {
        @Suppress("DEPRECATION")
        descriptorWritten(descriptor, descriptor.value)
        return true
    }

    @Implementation(minSdk = 33)
    fun writeDescriptor(descriptor: BluetoothGattDescriptor, value: ByteArray): Int {
        descriptorWritten(descriptor, value)
        return 0
    }

    @Implementation
    fun readCharacteristic(characteristic: BluetoothGattCharacteristic): Boolean {
        later {
            if (android.os.Build.VERSION.SDK_INT >= 33) it.onCharacteristicRead(real, characteristic, FakeFlipper.flowValue(), BluetoothGatt.GATT_SUCCESS)
            else {
                @Suppress("DEPRECATION")
                characteristic.value = FakeFlipper.flowValue()
                @Suppress("DEPRECATION")
                it.onCharacteristicRead(real, characteristic, BluetoothGatt.GATT_SUCCESS)
            }
        }
        return true
    }

    @Implementation
    override fun writeCharacteristic(characteristic: BluetoothGattCharacteristic): Boolean {
        @Suppress("DEPRECATION")
        val data = characteristic.value.copyOf()
        later(1) { FakeFlipper.onWrite(real, it, data) }
        return true
    }

    @Implementation(minSdk = 33)
    override fun writeCharacteristic(characteristic: BluetoothGattCharacteristic, value: ByteArray, writeType: Int): Int {
        val data = value.copyOf()
        later(1) { FakeFlipper.onWrite(real, it, data) }
        return 0
    }

    @Implementation
    override fun disconnect() {}

    @Implementation
    override fun close() {}

    @Implementation
    override fun requestConnectionPriority(priority: Int): Boolean = true
}
