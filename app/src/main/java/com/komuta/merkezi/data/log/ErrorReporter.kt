package com.komuta.merkezi.data.log

import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ReportKind(val label: String) { CRASH("ÇÖKME"), ERROR("HATA"), DESIGN("TASARIM") }

data class ErrorReport(
    val id: Long,
    val time: String,
    val kind: ReportKind,
    val source: String,
    val title: String,
    val detail: String,
    val count: Int = 1,
    /** Çökmeyi yeni açılışta bir kez göstermek için. */
    val seen: Boolean = false,
)

/**
 * Uygulama genelindeki gerçek hata kaydı: çökmeler, yakalanan istisnalar, donanım/ağ hataları ve çalışma anında
 * tespit edilen tasarım sorunları (taşan metin vb.). Diske yazılır, yeniden açılışta da görünür.
 */
object ErrorReporter {
    private val stamp = SimpleDateFormat("dd.MM HH:mm:ss", Locale("tr"))
    private val _reports = MutableStateFlow<List<ErrorReport>>(emptyList())
    val reports: StateFlow<List<ErrorReport>> = _reports.asStateFlow()

    private var file: File? = null
    private var header = ""
    private var nextId = 1L
    private val designKeys = HashSet<String>()

    fun init(context: Context) {
        file = File(context.filesDir, "error_reports.json")
        val version = try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        } catch (_: Exception) { "?" }
        header = "Komuta Merkezi $version · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        load()
    }

    val deviceHeader: String get() = header

    @Synchronized
    private fun load() {
        val f = file ?: return
        if (!f.exists()) return
        try {
            val arr = JSONArray(f.readText())
            val list = ArrayList<ErrorReport>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list += ErrorReport(
                    o.getLong("id"), o.getString("time"), ReportKind.valueOf(o.getString("kind")), o.getString("source"),
                    o.getString("title"), o.getString("detail"), o.optInt("count", 1), o.optBoolean("seen", false),
                )
            }
            _reports.value = list
            nextId = (list.maxOfOrNull { it.id } ?: 0L) + 1
        } catch (_: Exception) {
            f.delete()
        }
    }

    @Synchronized
    private fun persist() {
        val f = file ?: return
        try {
            val arr = JSONArray()
            for (r in _reports.value) {
                arr.put(
                    JSONObject().put("id", r.id).put("time", r.time).put("kind", r.kind.name).put("source", r.source)
                        .put("title", r.title).put("detail", r.detail).put("count", r.count).put("seen", r.seen),
                )
            }
            f.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }

    /** Aynı kaynak+başlık tekrarlanırsa sayaç artar (gürültü olmasın). */
    @Synchronized
    fun report(kind: ReportKind, source: String, title: String, detail: String = "", seen: Boolean = kind != ReportKind.CRASH) {
        val list = _reports.value
        val dup = list.indexOfFirst { it.kind == kind && it.source == source && it.title == title }
        val next = if (dup >= 0) {
            list.toMutableList().also { it[dup] = it[dup].copy(count = it[dup].count + 1, time = stamp.format(Date())) }
        } else {
            (list + ErrorReport(nextId++, stamp.format(Date()), kind, source, title, detail, 1, seen)).takeLast(MAX)
        }
        _reports.value = next
        persist()
    }

    fun error(source: String, title: String, t: Throwable? = null) =
        report(ReportKind.ERROR, source, title, t?.stackTraceToString()?.take(3000) ?: "")

    /** Çalışma anında ölçülen gerçek tasarım sorunu; aynı anahtar için yalnız bir kez raporlanır. */
    fun design(key: String, source: String, title: String, detail: String) {
        synchronized(designKeys) { if (!designKeys.add(key)) return }
        report(ReportKind.DESIGN, source, title, detail)
    }

    fun recordCrash(thread: String, t: Throwable) {
        report(ReportKind.CRASH, thread, t.javaClass.simpleName + ": " + (t.message ?: "").take(160), t.stackTraceToString().take(4000), seen = false)
    }

    fun unseenCrash(): ErrorReport? = _reports.value.lastOrNull { it.kind == ReportKind.CRASH && !it.seen }

    @Synchronized
    fun markSeen() {
        _reports.value = _reports.value.map { it.copy(seen = true) }
        persist()
    }

    @Synchronized
    fun clear() {
        _reports.value = emptyList()
        synchronized(designKeys) { designKeys.clear() }
        persist()
    }

    fun format(r: ErrorReport): String = buildString {
        appendLine("[${r.kind.label}] ${r.time}${if (r.count > 1) "  (x${r.count})" else ""}")
        appendLine("Kaynak: ${r.source}")
        appendLine("Başlık: ${r.title}")
        if (r.detail.isNotBlank()) { appendLine(); appendLine(r.detail) }
        appendLine(); append(header)
    }

    fun formatAll(list: List<ErrorReport> = _reports.value): String =
        if (list.isEmpty()) "Kayıtlı hata yok.\n$header"
        else list.joinToString("\n\n————————————\n\n") { format(it) }

    private const val MAX = 120
}
