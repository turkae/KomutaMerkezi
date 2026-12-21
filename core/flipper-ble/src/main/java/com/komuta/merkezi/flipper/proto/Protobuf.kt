package com.komuta.merkezi.flipper.proto

import java.io.ByteArrayOutputStream

/** Minimal protobuf (proto3) kodlayıcı: Flipper RPC için yeterli alt küme. */
class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun varint(value: Long) {
        var x = value
        while (true) {
            if ((x and 0x7FL.inv()) == 0L) {
                out.write(x.toInt())
                return
            }
            out.write(((x and 0x7F) or 0x80).toInt())
            x = x ushr 7
        }
    }

    private fun tag(field: Int, wire: Int) = varint(((field shl 3) or wire).toLong())

    fun uint(field: Int, value: Long) {
        tag(field, 0)
        varint(value)
    }

    fun bool(field: Int, value: Boolean) = uint(field, if (value) 1 else 0)

    fun bytes(field: Int, value: ByteArray) {
        tag(field, 2)
        varint(value.size.toLong())
        out.write(value)
    }

    fun string(field: Int, value: String) = bytes(field, value.toByteArray(Charsets.UTF_8))

    fun message(field: Int, block: ProtoWriter.() -> Unit) = bytes(field, ProtoWriter().apply(block).toByteArray())

    fun toByteArray(): ByteArray = out.toByteArray()
}

/** Ayrıştırılmış tek bir protobuf alanı. */
class ProtoField(val number: Int, val wire: Int, val varint: Long, val bytes: ByteArray) {
    fun string(): String = String(bytes, Charsets.UTF_8)
}

object ProtoReader {
    /** Bir varint okur; (değer, yeni konum) döner. Eksik veri varsa null. */
    fun readVarint(data: ByteArray, start: Int): Pair<Long, Int>? {
        var result = 0L
        var shift = 0
        var pos = start
        while (pos < data.size && shift < 70) {
            val b = data[pos++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) return result to pos
            shift += 7
        }
        return null
    }

    fun parse(data: ByteArray): List<ProtoField> {
        val fields = ArrayList<ProtoField>()
        var pos = 0
        while (pos < data.size) {
            val (key, afterKey) = readVarint(data, pos) ?: break
            pos = afterKey
            val number = (key shr 3).toInt()
            when (val wire = (key and 7).toInt()) {
                0 -> {
                    val (v, p) = readVarint(data, pos) ?: return fields
                    pos = p
                    fields += ProtoField(number, wire, v, EMPTY)
                }
                1 -> {
                    if (pos + 8 > data.size) return fields
                    fields += ProtoField(number, wire, 0, data.copyOfRange(pos, pos + 8))
                    pos += 8
                }
                2 -> {
                    val (len, p) = readVarint(data, pos) ?: return fields
                    if (len < 0 || p + len > data.size) return fields
                    fields += ProtoField(number, wire, 0, data.copyOfRange(p, p + len.toInt()))
                    pos = p + len.toInt()
                }
                5 -> {
                    if (pos + 4 > data.size) return fields
                    fields += ProtoField(number, wire, 0, data.copyOfRange(pos, pos + 4))
                    pos += 4
                }
                else -> return fields
            }
        }
        return fields
    }

    private val EMPTY = ByteArray(0)
}

/** Uzunluk-önekli (varint) protobuf akışından tam mesajları ayıklar. */
class FrameAssembler {
    private var buffer = ByteArray(0)

    @Synchronized
    fun feed(chunk: ByteArray): List<ByteArray> {
        buffer += chunk
        val frames = ArrayList<ByteArray>()
        while (true) {
            val (len, start) = ProtoReader.readVarint(buffer, 0) ?: break
            if (len < 0 || len > MAX_FRAME) {
                buffer = ByteArray(0)
                break
            }
            val end = start + len.toInt()
            if (buffer.size < end) break
            frames += buffer.copyOfRange(start, end)
            buffer = buffer.copyOfRange(end, buffer.size)
        }
        return frames
    }

    @Synchronized
    fun reset() {
        buffer = ByteArray(0)
    }

    companion object {
        private const val MAX_FRAME = 1_048_576L

        fun delimit(message: ByteArray): ByteArray {
            val w = ProtoWriter()
            w.varint(message.size.toLong())
            return w.toByteArray() + message
        }
    }
}
