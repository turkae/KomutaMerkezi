package com.komuta.merkezi.data.hardware

import android.app.Activity
import android.content.Context
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.MifareClassic
import android.nfc.tech.MifareUltralight
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.nfc.tech.NfcA
import com.komuta.merkezi.data.log.LogBus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NfcTagInfo(
    val uid: String,
    val technologies: List<String>,
    val type: String,
    val atqa: String?,
    val sak: String?,
    val ndef: String?,
    val dump: ByteArray,
    val dumpNote: String,
    val timeMs: Long,
)

data class NfcState(
    val available: Boolean,
    val enabled: Boolean,
    val reading: Boolean = false,
    val tag: NfcTagInfo? = null,
    val message: String? = null,
    /** Yazma modu açık: sıradaki etikete yazılacak. */
    val writeArmed: Boolean = false,
    /** Son yazma sonucu; "HATA" ile başlıyorsa başarısız. */
    val writeResult: String? = null,
)

/** Telefonla okunan bir etiketin geçmiş kaydı. */
data class NfcRecord(val timeMs: Long, val uid: String, val type: String, val ndef: String?)

/** Android NfcAdapter okuyucu modu ile gerçek kart / etiket okuma. */
class NfcReaderSource(private val context: Context, private val log: LogBus) {
    private val adapter: NfcAdapter? = NfcAdapter.getDefaultAdapter(context)
    private val _state = MutableStateFlow(NfcState(adapter != null, adapter?.isEnabled == true))
    val state: StateFlow<NfcState> = _state.asStateFlow()

    private val prefs = context.getSharedPreferences("komuta_nfc", Context.MODE_PRIVATE)
    private val _history = MutableStateFlow(NfcHistoryCodec.decode(prefs.getString(HISTORY_KEY, "").orEmpty()))
    /** Okunan etiketler, en yeni önde. Yalnız bu telefonda saklanır. */
    val history: StateFlow<List<NfcRecord>> = _history.asStateFlow()

    @Volatile private var pendingWrite: NdefMessage? = null

    /** Sıradaki etikete [message] yazılır (bir kez). Okuyucu modu açık olmalıdır. */
    fun armWrite(message: NdefMessage) {
        pendingWrite = message
        _state.value = _state.value.copy(writeArmed = true, writeResult = null)
    }

    fun cancelWrite() {
        pendingWrite = null
        _state.value = _state.value.copy(writeArmed = false, writeResult = null)
    }

    fun clearHistory() {
        _history.value = emptyList()
        prefs.edit().remove(HISTORY_KEY).apply()
    }

    private fun remember(info: NfcTagInfo) {
        val next = (listOf(NfcRecord(info.timeMs, info.uid, info.type, info.ndef)) + _history.value.filter { it.uid != info.uid }).take(HISTORY_LIMIT)
        _history.value = next
        prefs.edit().putString(HISTORY_KEY, NfcHistoryCodec.encode(next)).apply()
    }

    /** Boş ya da yazılabilir NDEF etiketine yazar ve geri okuyarak doğrular. */
    private fun write(tag: Tag, message: NdefMessage): String {
        val ndef = Ndef.get(tag)
        if (ndef != null) {
            ndef.use {
                it.connect()
                if (!it.isWritable) return "HATA: etiket salt okunur"
                if (message.byteArrayLength > it.maxSize) return "HATA: içerik sığmıyor (${message.byteArrayLength}/${it.maxSize} B)"
                it.writeNdefMessage(message)
                val back = it.ndefMessage?.toByteArray()
                return if (back != null && back.contentEquals(message.toByteArray())) "Yazıldı ve doğrulandı (${message.byteArrayLength} B)"
                else "HATA: geri okuma yazılanla uyuşmuyor"
            }
        }
        val blank = NdefFormatable.get(tag) ?: return "HATA: bu etiket NDEF desteklemiyor"
        blank.use {
            it.connect()
            it.format(message)
        }
        return "Etiket biçimlendirildi ve yazıldı (${message.byteArrayLength} B)"
    }

    fun refresh() {
        _state.value = _state.value.copy(available = adapter != null, enabled = adapter?.isEnabled == true)
    }

    fun clear() {
        _state.value = _state.value.copy(tag = null, message = null)
    }

    fun enable(activity: Activity) {
        val a = adapter
        if (a == null) {
            _state.value = NfcState(false, false, message = "Bu cihazda NFC yok")
            return
        }
        refresh()
        if (!a.isEnabled) {
            _state.value = _state.value.copy(message = "NFC kapalı - ayarlardan açın")
            return
        }
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or
            NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_NFC_BARCODE
        a.enableReaderMode(activity, { tag -> onTag(tag) }, flags, null)
        _state.value = _state.value.copy(reading = true, message = null)
        log.ok("NFC", "Okuyucu modu açıldı")
    }

    fun disable(activity: Activity) {
        try {
            adapter?.disableReaderMode(activity)
        } catch (_: Exception) {
        }
        _state.value = _state.value.copy(reading = false)
    }

    private fun onTag(tag: Tag) {
        pendingWrite?.let { message ->
            val result = try {
                write(tag, message)
            } catch (e: Exception) {
                "HATA: ${e.message ?: "etiket erken uzaklaştı"}"
            }
            pendingWrite = null
            _state.value = _state.value.copy(writeArmed = false, writeResult = result)
            if (result.startsWith("HATA")) log.warn("NFC", result) else log.ok("NFC", result)
            return
        }
        val uid = tag.id.hex(":")
        val techs = tag.techList.map { it.substringAfterLast('.') }
        var atqa: String? = null
        var sak: String? = null
        var type = "Bilinmeyen"
        var dump = ByteArray(0)
        var note = "Ham veri okunamadı (yalnızca UID)"
        var ndefText: String? = null

        try {
            NfcA.get(tag)?.let {
                atqa = it.atqa.hex("")
                sak = "%02X".format(it.sak.toInt() and 0xFF)
                type = "ISO 14443-3A"
            }
            MifareUltralight.get(tag)?.let { mu ->
                type = when (mu.type) {
                    MifareUltralight.TYPE_ULTRALIGHT_C -> "MIFARE Ultralight C"
                    MifareUltralight.TYPE_ULTRALIGHT -> "MIFARE Ultralight / NTAG"
                    else -> "MIFARE Ultralight ailesi"
                }
                mu.connect()
                val buf = java.io.ByteArrayOutputStream()
                var page = 0
                while (page < 256) {
                    val chunk = try { mu.readPages(page) } catch (_: Exception) { break }
                    buf.write(chunk)
                    page += 4
                }
                mu.close()
                dump = buf.toByteArray()
                note = "${dump.size / 4} sayfa okundu"
            }
            MifareClassic.get(tag)?.let { mc ->
                type = "MIFARE Classic ${mc.size}B"
                mc.connect()
                val buf = java.io.ByteArrayOutputStream()
                var okSectors = 0
                for (s in 0 until mc.sectorCount) {
                    val auth = try { mc.authenticateSectorWithKeyA(s, MifareClassic.KEY_DEFAULT) } catch (_: Exception) { false }
                    if (!auth) continue
                    okSectors++
                    val first = mc.sectorToBlock(s)
                    for (b in 0 until mc.getBlockCountInSector(s)) buf.write(mc.readBlock(first + b))
                }
                mc.close()
                dump = buf.toByteArray()
                note = "$okSectors/${mc.sectorCount} sektör varsayılan anahtarla okundu"
            }
            IsoDep.get(tag)?.let { iso ->
                if (type == "Bilinmeyen" || type.startsWith("ISO 14443-3A")) type = "ISO 14443-4 (IsoDep)"
                val hist = iso.historicalBytes ?: iso.hiLayerResponse
                if (hist != null && dump.isEmpty()) {
                    dump = hist
                    note = "Tarihsel baytlar (ATS)"
                }
            }
            Ndef.get(tag)?.let { ndef ->
                ndef.connect()
                val msg = ndef.ndefMessage ?: ndef.cachedNdefMessage
                ndefText = msg?.records?.joinToString(" | ") { describe(it) }
                ndef.close()
            }
        } catch (e: Exception) {
            note = "Okuma kısmen başarısız: ${e.message ?: e.javaClass.simpleName}"
            log.warn("NFC", note)
        }

        val info = NfcTagInfo(uid, techs, type, atqa, sak, ndefText, dump, note, System.currentTimeMillis())
        _state.value = _state.value.copy(tag = info, message = null)
        remember(info)
        log.ok("NFC", "Kart okundu UID=$uid ($type)")
    }

    private fun describe(r: NdefRecord): String {
        return try {
            when {
                r.tnf == NdefRecord.TNF_WELL_KNOWN && r.type.contentEquals(NdefRecord.RTD_TEXT) -> {
                    val status = r.payload[0].toInt()
                    val langLen = status and 0x3F
                    String(r.payload, 1 + langLen, r.payload.size - 1 - langLen, if (status and 0x80 == 0) Charsets.UTF_8 else Charsets.UTF_16)
                }
                r.tnf == NdefRecord.TNF_WELL_KNOWN && r.type.contentEquals(NdefRecord.RTD_URI) ->
                    r.toUri()?.toString() ?: "URI"
                else -> "TNF${r.tnf} ${r.payload.size}B"
            }
        } catch (_: Exception) {
            "kayıt çözülemedi"
        }
    }
}

/** Geçmiş kayıtlarının satır biçimi: zaman, UID, tür, NDEF (sekme ile ayrık). */
internal object NfcHistoryCodec {
    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    fun encode(records: List<NfcRecord>): String =
        records.joinToString("\n") { "${it.timeMs}\t${clean(it.uid)}\t${clean(it.type)}\t${clean(it.ndef.orEmpty())}" }

    fun decode(text: String): List<NfcRecord> = text.lineSequence().mapNotNull { line ->
        val p = line.split('\t')
        val time = p.getOrNull(0)?.toLongOrNull()
        if (p.size != 4 || time == null) null else NfcRecord(time, p[1], p[2], p[3].ifEmpty { null })
    }.toList()
}

private const val HISTORY_KEY = "history"
private const val HISTORY_LIMIT = 30

fun ByteArray.hex(sep: String = " "): String = joinToString(sep) { "%02X".format(it) }

/** "0x0010: AA BB CC DD" biçiminde hex dump satırları üretir. */
fun hexDumpLines(data: ByteArray, bytesPerRow: Int = 4, maxRows: Int = 64): List<String> =
    data.toList().chunked(bytesPerRow).take(maxRows).mapIndexed { i, row ->
        "%04X ".format(i * bytesPerRow) + row.joinToString(" ") { "%02X".format(it) }
    }
