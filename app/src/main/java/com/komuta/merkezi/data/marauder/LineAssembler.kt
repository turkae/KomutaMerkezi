package com.komuta.merkezi.data.marauder

import java.io.ByteArrayOutputStream

/** Seri hattan gelen tek satır. [corrupt]: okunamayan bayt içeriyor ya da satır sonu gelmeden taştı. */
data class SerialLine(val text: String, val corrupt: Boolean = false)

/**
 * Parça parça gelen baytları satırlara böler.
 * - Satır sonu `\n` (Arduino println `\r\n` gönderir).
 * - Marauder her komuttan sonra satır sonu olmadan "> " istemi basar; sonraki satırın başından atılır.
 * - `[BUF/BEGIN] … [BUF/CLOSE]` arasındaki ikili paket kaydı atlanır (uygulama istemez, gelirse bozmasın).
 */
class LineAssembler(private val maxLine: Int = 1024) {
    private val buffer = ByteArrayOutputStream()
    private var inBinary = false
    private var tail = ""

    fun reset() {
        buffer.reset()
        inBinary = false
        tail = ""
    }

    fun feed(bytes: ByteArray, length: Int = bytes.size): List<SerialLine> {
        val out = ArrayList<SerialLine>()
        for (i in 0 until length) {
            val b = bytes[i]
            if (inBinary) {
                tail = (tail + (b.toInt() and 0xFF).toChar()).takeLast(END.length)
                if (tail == END) {
                    inBinary = false
                    tail = ""
                }
                continue
            }
            if (b == '\n'.code.toByte()) {
                flush(overflow = false)?.let(out::add)
                continue
            }
            buffer.write(b.toInt())
            if (b == ']'.code.toByte() && buffer.toString("ISO-8859-1").endsWith(BEGIN)) {
                val before = buffer.toByteArray().let { it.copyOf(it.size - BEGIN.length) }
                buffer.reset()
                buffer.write(before)
                flush(overflow = false)?.let(out::add)
                inBinary = true
                continue
            }
            if (buffer.size() >= maxLine) flush(overflow = true)?.let(out::add)
        }
        return out
    }

    private fun flush(overflow: Boolean): SerialLine? {
        if (buffer.size() == 0) return null
        var text = buffer.toString("UTF-8").trimEnd('\r')
        buffer.reset()
        while (text.startsWith("> ")) text = text.substring(2)
        if (text.isBlank() || text == ">") return null
        val bad = text.any { it == '�' || (it < ' ' && it != '\t') }
        return SerialLine(text, corrupt = bad || overflow)
    }

    private companion object {
        const val BEGIN = "[BUF/BEGIN]"
        const val END = "[BUF/CLOSE]"
    }
}
