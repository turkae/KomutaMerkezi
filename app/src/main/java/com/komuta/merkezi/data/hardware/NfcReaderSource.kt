package com.komuta.merkezi.data.hardware

import android.app.Activity
import android.content.Context
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.MifareClassic
import android.nfc.tech.MifareUltralight
import android.nfc.tech.Ndef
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
)

/** Android NfcAdapter okuyucu modu ile gerçek kart / etiket okuma. */
class NfcReaderSource(private val context: Context, private val log: LogBus) {
    private val adapter: NfcAdapter? = NfcAdapter.getDefaultAdapter(context)
    private val _state = MutableStateFlow(NfcState(adapter != null, adapter?.isEnabled == true))
    val state: StateFlow<NfcState> = _state.asStateFlow()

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

fun ByteArray.hex(sep: String = " "): String = joinToString(sep) { "%02X".format(it) }

/** "0x0010: AA BB CC DD" biçiminde hex dump satırları üretir. */
fun hexDumpLines(data: ByteArray, bytesPerRow: Int = 4, maxRows: Int = 64): List<String> =
    data.toList().chunked(bytesPerRow).take(maxRows).mapIndexed { i, row ->
        "%04X ".format(i * bytesPerRow) + row.joinToString(" ") { "%02X".format(it) }
    }
