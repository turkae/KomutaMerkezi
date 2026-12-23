package com.komuta.merkezi.data.ir

/**
 * Flipper `.ir` dosyasındaki tek sinyal. [body], `name:` satırından sonraki alanlardır (`type`, `protocol`,
 * `address`, `command` ya da ham sinyal için `frequency`, `duty_cycle`, `data`); aynen korunur.
 */
data class IrSignal(val name: String, val body: String)

/** Flipper IR dosya biçimi (hem "IR signals file" hem evrensel "IR library file"). */
object IrFile {
    fun parse(text: String): List<IrSignal> {
        val out = ArrayList<IrSignal>()
        var name: String? = null
        val body = StringBuilder()
        fun flush() {
            val n = name
            if (n != null && body.isNotEmpty()) out += IrSignal(n, body.toString())
            name = null
            body.setLength(0)
        }
        text.lineSequence().forEach { raw ->
            val line = raw.trimEnd('\r', ' ')
            when {
                line.startsWith("#") -> flush()
                line.startsWith("name:") -> { flush(); name = line.substringAfter(':').trim() }
                name != null && line.isNotBlank() -> body.append(line).append('\n')
            }
        }
        flush()
        return out
    }

    /** Uzaktan kumanda dosyası üretir; [rename] düğme adını belirler (Flipper düğmeyi adıyla basar). */
    fun build(signals: List<IrSignal>, rename: (Int, IrSignal) -> String = { _, s -> s.name }): String = buildString {
        append("Filetype: IR signals file\nVersion: 1\n")
        signals.forEachIndexed { i, s -> append("#\nname: ").append(rename(i, s)).append('\n').append(s.body) }
    }

    /** Ham (mark/space, µs) sinyal. İlk değer mark'tır; sondaki boşluk dosyaya yazılmaz. */
    fun raw(name: String, timings: IntArray, frequency: Int = 38_000): IrSignal {
        val data = if (timings.size % 2 == 0) timings.copyOf(timings.size - 1) else timings
        return IrSignal(name, "type: raw\nfrequency: $frequency\nduty_cycle: 0.330000\ndata: ${data.joinToString(" ")}\n")
    }
}
