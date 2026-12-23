package com.komuta.merkezi.flipper

import com.komuta.merkezi.flipper.proto.ProtoReader
import com.komuta.merkezi.flipper.proto.ProtoWriter

/** Flipper Zero'nun Bluetooth seri (Serial over BLE) GATT tanımlayıcıları. */
object FlipperUuids {
    val SERIAL_SERVICE: java.util.UUID = java.util.UUID.fromString("8fe5b3d5-2e7f-4a98-2a48-7acc60fe0000")
    /** Telefondan Flipper'a yazma (RX). */
    val SERIAL_WRITE: java.util.UUID = java.util.UUID.fromString("19ed82ae-ed21-4c9d-4145-228e62fe0000")
    /** Flipper'dan telefona bildirim (TX). */
    val SERIAL_NOTIFY: java.util.UUID = java.util.UUID.fromString("19ed82ae-ed21-4c9d-4145-228e61fe0000")
    /** Akış denetimi: Flipper'ın boş RX tampon boyutunu (4 bayt, big-endian) bildirir; okunur + bildirim verir. */
    val FLOW_CONTROL: java.util.UUID = java.util.UUID.fromString("19ed82ae-ed21-4c9d-4145-228e63fe0000")
    val CCCD: java.util.UUID = java.util.UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
}

class RpcFrame(
    val commandId: Int,
    val status: Int,
    val hasNext: Boolean,
    val field: Int,
    val content: ByteArray,
)

class FlipperRpcException(val status: Int) : Exception("Flipper RPC hata kodu: $status (${describe(status)})") {
    companion object {
        const val STREAM_ALREADY_STARTED = 19

        /** flipper.proto -> CommandStatus karşılıkları. */
        fun describe(status: Int): String = when (status) {
            0 -> "tamam"
            1 -> "bilinmeyen hata"
            2 -> "komut çözümlenemedi"
            3 -> "komut desteklenmiyor"
            4 -> "Flipper meşgul"
            5 -> "depolama hazır değil (SD kart takılı mı?)"
            6 -> "dosya/dizin zaten var"
            7 -> "dosya/dizin yok"
            8 -> "geçersiz depolama parametresi"
            9 -> "erişim reddedildi"
            10 -> "geçersiz ad/yol"
            11 -> "depolama iç hatası"
            12 -> "depolama işlevi yok"
            13 -> "dosya zaten açık"
            14 -> "sürekli komut kesildi"
            15 -> "geçersiz parametre"
            16 -> "uygulama başlatılamadı"
            17 -> "Flipper'da başka bir uygulama açık"
            18 -> "dizin boş değil"
            19 -> "ekran akışı zaten açık"
            20 -> "ekran akışı açık değil"
            21 -> "uygulama çalışmıyor ya da uzaktan kumandayı desteklemiyor"
            22 -> "uygulama komutu hata verdi"
            else -> "bilinmeyen"
        }
    }
}

/** Flipper ekran akışı karesi: 128x64, 1 bit/piksel, sayfa-sütun düzeninde 1024 bayt. */
class FlipperScreenFrame(val data: ByteArray, val orientation: Int)

data class FlipperFile(val name: String, val isDirectory: Boolean, val size: Long)

data class FlipperInfo(
    val raw: Map<String, String>,
    val sdTotal: Long?,
    val sdFree: Long?,
) {
    private fun find(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { k -> raw.entries.firstOrNull { it.key.equals(k, true) }?.value?.takeIf { it.isNotBlank() } }

    val hardwareName: String? get() = find("hardware_name", "hardware.name")
    val hardwareModel: String? get() = find("hardware_model", "hardware.model")
    val hardwareVersion: String? get() = find("hardware_ver", "hardware.ver")
    val firmwareVersion: String? get() = find("firmware_version", "firmware.version")
    val firmwareOrigin: String? get() = find("firmware_origin_fork", "firmware.origin.fork")
    /** Radyo yığını sürümü (ör. 1.20.0); sürüm yoksa tür numarası. */
    val radioStack: String?
        get() {
            val major = find("radio_stack_major") ?: return find("radio_stack_type", "radio.stack.type")
            return listOfNotNull(major, find("radio_stack_minor"), find("radio_stack_sub")).joinToString(".")
        }
    val batteryPercent: Int?
        get() = raw.entries.firstOrNull { it.key.contains("charge", true) && it.key.contains("level", true) }
            ?.value?.trim()?.toIntOrNull()
    val hardwareUid: String? get() = find("hardware_uid", "hardware.uid")
    val firmwareBuildDate: String? get() = find("firmware_build_date", "firmware.build.date")
    val firmwareCommit: String? get() = find("firmware_commit", "firmware.commit.hash")
    val batteryState: String?
        get() = raw.entries.firstOrNull { it.key.contains("charge", true) && it.key.contains("state", true) }?.value?.let {
            when (it.trim().lowercase(java.util.Locale.US)) {
                "charging" -> "şarjda"
                "discharging" -> "pilden"
                "charged" -> "dolu"
                else -> it
            }
        }
    val batteryVoltage: String? get() = raw.entries.firstOrNull { it.key.contains("battery", true) && it.key.contains("voltage", true) }?.value
    val batteryTemp: String? get() = find("battery_temp", "power_info_battery_temp", "battery.temp")
    val sdPresent: Boolean get() = sdTotal != null
}

object FlipperRpc {
    // flipper.proto "Main" içindeki içerik (oneof) alan numaraları
    const val F_PING_REQUEST = 5
    const val F_STORAGE_LIST_REQUEST = 7
    const val F_STORAGE_READ_REQUEST = 9
    const val F_STORAGE_WRITE_REQUEST = 11
    const val F_STORAGE_DELETE_REQUEST = 12
    const val F_APP_START_REQUEST = 16
    const val F_GUI_START_STREAM = 20
    const val F_GUI_STOP_STREAM = 21
    const val F_GUI_SCREEN_FRAME = 22
    const val F_GUI_INPUT_REQUEST = 23
    const val F_STORAGE_STAT_REQUEST = 24
    const val F_STORAGE_INFO_REQUEST = 28
    const val F_REBOOT_REQUEST = 31
    const val F_DEVICE_INFO_REQUEST = 32
    const val F_GET_DATETIME_REQUEST = 35
    const val F_GET_DATETIME_RESPONSE = 36
    const val F_SET_DATETIME_REQUEST = 37
    const val F_ALERT_REQUEST = 38
    const val F_POWER_INFO_REQUEST = 44
    const val F_APP_EXIT_REQUEST = 47
    const val F_APP_LOAD_FILE_REQUEST = 48
    const val F_APP_BUTTON_PRESS_REQUEST = 49
    const val F_APP_BUTTON_RELEASE_REQUEST = 50
    const val F_GPIO_SET_PIN_MODE = 51
    const val F_GPIO_SET_INPUT_PULL = 52
    const val F_GPIO_GET_PIN_MODE = 53
    const val F_GPIO_GET_PIN_MODE_RESPONSE = 54
    const val F_GPIO_READ_PIN = 55
    const val F_GPIO_READ_PIN_RESPONSE = 56
    const val F_GPIO_WRITE_PIN = 57
    const val F_GPIO_GET_OTG_MODE = 72
    const val F_GPIO_GET_OTG_MODE_RESPONSE = 73
    const val F_GPIO_SET_OTG_MODE = 74
    const val F_APP_BUTTON_PRESS_RELEASE_REQUEST = 75

    object InputKey { const val UP = 0; const val DOWN = 1; const val RIGHT = 2; const val LEFT = 3; const val OK = 4; const val BACK = 5 }
    object InputType { const val PRESS = 0; const val RELEASE = 1; const val SHORT = 2; const val LONG = 3 }

    /** Flipper Zero'nun 18 pinli genişletme başlığındaki 8 dijital GPIO pini (gpio.proto PB_Gpio.GpioPin). */
    object GpioPin { const val PC0 = 0; const val PC1 = 1; const val PC3 = 2; const val PB2 = 3; const val PB3 = 4; const val PA4 = 5; const val PA6 = 6; const val PA7 = 7 }
    /** (başlık pin numarası, ad). 1 = 5V, 8/11/18 = GND, 9 = 3V3: bunlar GPIO değildir (furi_hal_resources.c). */
    val GPIO_PINS = listOf(2 to "PA7", 3 to "PA6", 4 to "PA4", 5 to "PB3", 6 to "PB2", 7 to "PC3", 15 to "PC1", 16 to "PC0")
        .map { (header, name) -> Triple(header, name, when (name) { "PA7" -> GpioPin.PA7; "PA6" -> GpioPin.PA6; "PA4" -> GpioPin.PA4; "PB3" -> GpioPin.PB3; "PB2" -> GpioPin.PB2; "PC3" -> GpioPin.PC3; "PC1" -> GpioPin.PC1; else -> GpioPin.PC0 }) }
    object GpioPull { const val NO = 0; const val UP = 1; const val DOWN = 2 }

    /** [hasNext]: aynı komutun devam parçası gelecek (flipper.proto -> Main.has_next); parçalı dosya yazımında kullanılır. */
    fun request(commandId: Int, field: Int, body: ByteArray = ByteArray(0), hasNext: Boolean = false): ByteArray =
        ProtoWriter().apply {
            uint(1, commandId.toLong())
            if (hasNext) uint(3, 1)
            bytes(field, body)
        }.toByteArray()

    fun pingBody(data: ByteArray): ByteArray = ProtoWriter().apply { bytes(1, data) }.toByteArray()

    /** AppLoadFileRequest { path = 1 } */
    fun loadFileBody(path: String): ByteArray = pathBody(path)

    /** AppButtonPressRequest { args = 1 (düğme adı); index = 2 } */
    fun buttonPressBody(name: String): ByteArray = ProtoWriter().apply { string(1, name) }.toByteArray()

    /** SetDateTimeRequest { DateTime datetime = 1 } */
    fun dateTimeBody(cal: java.util.Calendar): ByteArray = ProtoWriter().apply {
        message(1) {
            uint(1, cal.get(java.util.Calendar.HOUR_OF_DAY).toLong())
            uint(2, cal.get(java.util.Calendar.MINUTE).toLong())
            uint(3, cal.get(java.util.Calendar.SECOND).toLong())
            uint(4, cal.get(java.util.Calendar.DAY_OF_MONTH).toLong())
            uint(5, (cal.get(java.util.Calendar.MONTH) + 1).toLong())
            uint(6, cal.get(java.util.Calendar.YEAR).toLong())
            // Flipper: 1 = Pazartesi ... 7 = Pazar (Calendar: 1 = Pazar)
            uint(7, (((cal.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7) + 1).toLong())
        }
    }.toByteArray()

    /** GetDateTimeResponse { DateTime datetime = 1 } -> yerel saat; alanlar eksikse null. */
    fun parseDateTime(content: ByteArray): java.util.Calendar? {
        val dt = ProtoReader.parse(content).firstOrNull { it.number == 1 && it.wire == 2 } ?: return null
        val f = ProtoReader.parse(dt.bytes).associate { it.number to it.varint.toInt() }
        val day = f[4] ?: return null
        val month = f[5] ?: return null
        val year = f[6] ?: return null
        return java.util.Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, f[1] ?: 0, f[2] ?: 0, f[3] ?: 0)
        }
    }

    /** Ekran akışı karesi: ScreenFrame { bytes data = 1; orientation = 2 }. */
    fun parseScreenFrame(content: ByteArray): FlipperScreenFrame {
        var data = ByteArray(0)
        var orientation = 0
        for (f in ProtoReader.parse(content)) {
            if (f.number == 1 && f.wire == 2) data = f.bytes
            if (f.number == 2 && f.wire == 0) orientation = f.varint.toInt()
        }
        return FlipperScreenFrame(data, orientation)
    }

    /** StatResponse { File file = 1 } -> dosya boyutu (bulunamazsa null). */
    fun parseStatSize(frames: List<RpcFrame>): Long? {
        val f = frames.firstOrNull() ?: return null
        for (r in ProtoReader.parse(f.content)) {
            if (r.number != 1 || r.wire != 2) continue
            for (p in ProtoReader.parse(r.bytes)) if (p.number == 3 && p.wire == 0) return p.varint
            return 0L
        }
        return null
    }

    fun pathBody(path: String): ByteArray = ProtoWriter().apply { string(1, path) }.toByteArray()

    /** Storage.WriteRequest { path = 1; file = 2 { data = 4 } } */
    fun writeFileBody(path: String, data: ByteArray): ByteArray = ProtoWriter().apply {
        string(1, path)
        message(2) { bytes(4, data) }
    }.toByteArray()

    fun appStartBody(name: String, args: String): ByteArray =
        ProtoWriter().apply {
            string(1, name)
            if (args.isNotEmpty()) string(2, args)
        }.toByteArray()

    fun inputBody(key: Int, type: Int): ByteArray =
        ProtoWriter().apply {
            uint(1, key.toLong())
            uint(2, type.toLong())
        }.toByteArray()

    // ---- GPIO (gpio.proto) ---------------------------------------------------------------------

    fun gpioPinBody(pin: Int): ByteArray = ProtoWriter().apply { uint(1, pin.toLong()) }.toByteArray()

    fun gpioSetPinModeBody(pin: Int, output: Boolean): ByteArray =
        ProtoWriter().apply { uint(1, pin.toLong()); uint(2, if (output) 0L else 1L) }.toByteArray()

    fun gpioSetInputPullBody(pin: Int, pull: Int): ByteArray =
        ProtoWriter().apply { uint(1, pin.toLong()); uint(2, pull.toLong()) }.toByteArray()

    fun gpioWritePinBody(pin: Int, value: Boolean): ByteArray =
        ProtoWriter().apply { uint(1, pin.toLong()); uint(2, if (value) 1L else 0L) }.toByteArray()

    fun gpioSetOtgModeBody(on: Boolean): ByteArray = ProtoWriter().apply { uint(1, if (on) 1L else 0L) }.toByteArray()

    /** GetPinModeResponse.mode (0 = ÇIKIŞ, 1 = GİRİŞ). */
    fun parseGpioPinMode(frames: List<RpcFrame>): Boolean? {
        val f = frames.firstOrNull() ?: return null
        for (p in ProtoReader.parse(f.content)) if (p.number == 1 && p.wire == 0) return p.varint == 0L
        return null
    }

    /** ReadPinResponse { value = 2 } (gpio.proto'da alan numarası 2'dir). */
    fun parseGpioValue(frames: List<RpcFrame>): Boolean? {
        val f = frames.firstOrNull() ?: return null
        for (p in ProtoReader.parse(f.content)) if (p.number == 2 && p.wire == 0) return p.varint != 0L
        return null
    }

    fun parseGpioOtgMode(frames: List<RpcFrame>): Boolean? {
        val f = frames.firstOrNull() ?: return null
        for (p in ProtoReader.parse(f.content)) if (p.number == 1 && p.wire == 0) return p.varint != 0L
        return null
    }

    fun parseFrame(message: ByteArray): RpcFrame {
        var id = 0
        var status = 0
        var hasNext = false
        var field = 0
        var content = ByteArray(0)
        for (f in ProtoReader.parse(message)) {
            when {
                f.number == 1 && f.wire == 0 -> id = f.varint.toInt()
                f.number == 2 && f.wire == 0 -> status = f.varint.toInt()
                f.number == 3 && f.wire == 0 -> hasNext = f.varint != 0L
                f.wire == 2 && field == 0 -> {
                    field = f.number
                    content = f.bytes
                }
            }
        }
        return RpcFrame(id, status, hasNext, field, content)
    }

    fun parseKeyValue(frames: List<RpcFrame>): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for (frame in frames) {
            var key: String? = null
            var value = ""
            for (f in ProtoReader.parse(frame.content)) {
                if (f.number == 1) key = f.string()
                if (f.number == 2) value = f.string()
            }
            if (key != null) map[key] = value
        }
        return map
    }

    /** InfoResponse { total_space = 1; free_space = 2 } */
    fun parseStorageInfo(frames: List<RpcFrame>): Pair<Long, Long>? {
        val f = frames.firstOrNull() ?: return null
        var total = 0L
        var free = 0L
        for (p in ProtoReader.parse(f.content)) {
            if (p.number == 1) total = p.varint
            if (p.number == 2) free = p.varint
        }
        return total to free
    }

    /** ListResponse { repeated File file = 1 }, File { type=1; name=2; size=3 } */
    fun parseFileList(frames: List<RpcFrame>): List<FlipperFile> {
        val files = ArrayList<FlipperFile>()
        for (frame in frames) {
            for (entry in ProtoReader.parse(frame.content)) {
                if (entry.number != 1 || entry.wire != 2) continue
                var type = 0L
                var name = ""
                var size = 0L
                for (p in ProtoReader.parse(entry.bytes)) {
                    when (p.number) {
                        1 -> type = p.varint
                        2 -> name = p.string()
                        3 -> size = p.varint
                    }
                }
                if (name.isNotEmpty()) files += FlipperFile(name, type == 1L, size)
            }
        }
        return files
    }

    /** ReadResponse { File file = 1 }, File.data = 4 */
    fun parseReadData(frames: List<RpcFrame>): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        for (frame in frames) {
            for (r in ProtoReader.parse(frame.content)) {
                if (r.number != 1 || r.wire != 2) continue
                for (p in ProtoReader.parse(r.bytes)) if (p.number == 4 && p.wire == 2) out.write(p.bytes)
            }
        }
        return out.toByteArray()
    }
}
