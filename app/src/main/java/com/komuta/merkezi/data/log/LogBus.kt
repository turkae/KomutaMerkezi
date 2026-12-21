package com.komuta.merkezi.data.log

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LogLevel(val tag: String) { INFO("BİLGİ"), OK("TAMAM"), WARN("UYARI"), ERROR("HATA") }

data class LogLine(val time: String, val level: LogLevel, val source: String, val message: String)

/** Uygulama genelindeki canlı sistem günlüğü (sağ ekranda ve Terminal'de gösterilir). */
class LogBus {
    private val format = SimpleDateFormat("HH:mm:ss", Locale("tr"))
    private val _lines = MutableStateFlow<List<LogLine>>(emptyList())
    val lines: StateFlow<List<LogLine>> = _lines.asStateFlow()

    @Synchronized
    fun log(source: String, message: String, level: LogLevel = LogLevel.INFO) {
        val next = _lines.value + LogLine(format.format(Date()), level, source, message)
        _lines.value = if (next.size > MAX) next.takeLast(MAX) else next
        if (level == LogLevel.ERROR) ErrorReporter.report(ReportKind.ERROR, source, message)
    }

    fun info(source: String, message: String) = log(source, message, LogLevel.INFO)
    fun ok(source: String, message: String) = log(source, message, LogLevel.OK)
    fun warn(source: String, message: String) = log(source, message, LogLevel.WARN)
    fun error(source: String, message: String) = log(source, message, LogLevel.ERROR)

    private companion object { const val MAX = 400 }
}
