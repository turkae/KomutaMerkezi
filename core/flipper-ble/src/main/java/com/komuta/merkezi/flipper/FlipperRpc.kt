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
        fun describe(status: Int): String = when (status) {
            0 -> "tamam"
            1 -> "genel hata"
            2 -> "komut çözümlenemedi"
            3 -> "bilinmeyen komut"
            4 -> "yanlış parametre"
            5 -> "meşgul"
            6 -> "uygulama kilitli"
            7 -> "depolama yok"
            8 -> "dosya/dizin yok"
            9 -> "zaten var"
            10 -> "iç depolama hatası"
            11 -> "geçersiz depolama adı"
            12 -> "geçersiz parametre"
            13 -> "yalnızca okunabilir"
            else -> "bilinmeyen"
        }
    }
}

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
    val radioStack: String? get() = find("radio_stack_type", "radio.stack.type")
    val batteryPercent: Int?
        get() = raw.entries.firstOrNull { it.key.contains("charge", true) && it.key.contains("level", true) }
            ?.value?.trim()?.toIntOrNull()
    val batteryTemp: String?
        get() = raw.entries.firstOrNull { it.key.contains("temp", true) && it.key.contains("gauge", true) }?.value
    val sdPresent: Boolean get() = sdTotal != null
}

object FlipperRpc {
    // flipper.proto "Main" içindeki içerik (oneof) alan numaraları
    const val F_PING_REQUEST = 5
    const val F_STORAGE_LIST_REQUEST = 7
    const val F_STORAGE_READ_REQUEST = 9
    const val F_APP_START_REQUEST = 16
    const val F_GUI_INPUT_REQUEST = 23
    const val F_STORAGE_INFO_REQUEST = 28
    const val F_DEVICE_INFO_REQUEST = 32

    object InputKey { const val UP = 0; const val DOWN = 1; const val RIGHT = 2; const val LEFT = 3; const val OK = 4; const val BACK = 5 }
    object InputType { const val PRESS = 0; const val RELEASE = 1; const val SHORT = 2; const val LONG = 3 }

    fun request(commandId: Int, field: Int, body: ByteArray = ByteArray(0)): ByteArray =
        ProtoWriter().apply {
            uint(1, commandId.toLong())
            bytes(field, body)
        }.toByteArray()

    fun pathBody(path: String): ByteArray = ProtoWriter().apply { string(1, path) }.toByteArray()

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
