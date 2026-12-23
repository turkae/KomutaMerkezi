package com.komuta.merkezi.data.flipper

import java.util.Locale

/** Flipper kayıt dosyalarının (.sub, .nfc, .rfid, .ibtn) "Anahtar: değer" satırlarını okunur hâle getirir. */
object FlipperKeyFile {
    /** Kartı/sinyali tanıtan alanlar önce gösterilir. */
    private val order = listOf("Frequency", "Protocol", "Device type", "Key type", "UID", "ATQA", "SAK", "Data", "Rom Data", "Key", "Bit", "Preset")
    private val hidden = setOf("Filetype", "Version")

    fun describe(text: String): List<Pair<String, String>> {
        val fields = text.lineSequence()
            .take(MAX_LINES)
            .filterNot { it.startsWith("#") }
            .mapNotNull { line ->
                val at = line.indexOf(':')
                if (at <= 0) return@mapNotNull null
                val key = line.substring(0, at).trim()
                val value = line.substring(at + 1).trim()
                if (key in hidden || value.isEmpty()) null else key to value
            }
            .toList()
        return fields
            .sortedBy { (k, _) -> order.indexOf(k).let { if (it < 0) order.size else it } }
            .map { (k, v) -> k to pretty(k, v) }
    }

    private fun pretty(key: String, value: String): String = when (key) {
        "Frequency" -> value.toLongOrNull()?.let { String.format(Locale.US, "%.2f MHz", it / 1_000_000.0) } ?: value
        "Preset" -> value.removePrefix("FuriHalSubGhzPreset").removeSuffix("Async")
        else -> value
    }

    private const val MAX_LINES = 64
}
