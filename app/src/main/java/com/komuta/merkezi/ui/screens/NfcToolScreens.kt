package com.komuta.merkezi.ui.screens

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.MenuEntry
import com.komuta.merkezi.ui.components.cyberdeck.MenuList
import com.komuta.merkezi.ui.components.cyberdeck.MonoLine
import com.komuta.merkezi.ui.components.cyberdeck.Notice
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.components.cyberdeck.moveSelection
import com.komuta.merkezi.ui.theme.Cd
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val MAX_CONTENT = 200

/** Kendi boş/yazılabilir NFC etiketine metin ya da bağlantı (NDEF) yazar. Kart kopyalama yapmaz. */
@Composable
fun NfcWriteScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val context = LocalContext.current
    val nfc by c.nfc.state.collectAsState()
    var text by rememberSaveable { mutableStateOf("") }
    var isLink by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableIntStateOf(1) }

    DisposableEffect(Unit) {
        val activity = context.findActivity()
        if (activity != null) c.nfc.enable(activity)
        onDispose {
            c.nfc.cancelWrite()
            activity?.let { c.nfc.disable(it) }
        }
    }

    fun message(): NdefMessage {
        val value = text.trim()
        val record = if (isLink) NdefRecord.createUri(if (':' in value) value else "https://$value")
        else NdefRecord.createTextRecord("tr", value)
        return NdefMessage(arrayOf(record))
    }

    val usable = nfc.available && nfc.enabled
    val rows = listOf(
        MenuEntry("Tür", if (isLink) "BAĞLANTI" else "METİN"),
        MenuEntry(if (text.isEmpty()) "İçerik: klavyeden yazın" else text.takeLast(34), "${text.length}"),
        MenuEntry(if (nfc.writeArmed) "Yazmayı İptal Et" else "Etikete Yaz", enabled = nfc.writeArmed || (usable && text.isNotBlank())),
    )

    fun activate(i: Int) {
        selected = i
        when (i) {
            0 -> { isLink = !isLink; c.nfc.cancelWrite() }
            1 -> deck.setKeyboardFocus(true)
            2 -> when {
                nfc.writeArmed -> c.nfc.cancelWrite()
                !usable -> {}
                text.isBlank() -> deck.setKeyboardFocus(true)
                else -> { deck.setKeyboardFocus(false); c.nfc.armWrite(message()) }
            }
        }
    }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, rows.size)
            DeckKey.Ok, DeckKey.Enter ->
                if (!nfc.enabled && nfc.available) deck.settingsOpener?.invoke(Settings.ACTION_NFC_SETTINGS)
                else activate(if (selected == 1) 2 else selected)
            is DeckKey.Text -> if (text.length < MAX_CONTENT) { text += key.value; c.nfc.cancelWrite() }
            DeckKey.Backspace -> if (text.isNotEmpty()) { text = text.dropLast(1); c.nfc.cancelWrite() }
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("NDEF YAZ", if (nfc.writeArmed) "BEKLİYOR" else null)
        val result = nfc.writeResult
        when {
            !nfc.available -> Notice("Bu cihazda NFC donanımı yok.", Cd.Red)
            !nfc.enabled -> Notice("NFC KAPALI — OK ile NFC ayarlarını aç", Cd.Amber)
            nfc.writeArmed -> Notice("Etiketi telefonun arkasına yaklaştırın ve sabit tutun.", Cd.Cyan)
            result != null -> Notice(result, if (result.startsWith("HATA")) Cd.Red else Cd.Green)
            else -> Notice("Etiketteki mevcut NDEF içeriğinin üzerine yazılır.", Cd.Amber)
        }
        MenuList(rows, selected, Modifier.weight(1f), { selected = it }, ::activate)
        KeyHint("Yazın · ▲▼ seç · OK/Enter uygula · ◀ geri")
    }
}

/** Telefonla okunan etiketlerin geçmişi. */
@Composable
fun NfcHistoryScreen() {
    val c = LocalContainer.current
    val history by c.nfc.history.collectAsState()
    var selected by remember { mutableIntStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }
    val time = remember { SimpleDateFormat("d MMM HH:mm", Locale("tr", "TR")) }

    val rows = history.map { MenuEntry(it.uid, time.format(Date(it.timeMs))) } +
        MenuEntry(if (confirmClear) "Onayla: geçmişi sil" else "Geçmişi Temizle", enabled = history.isNotEmpty())
    val sel = selected.coerceIn(0, rows.size - 1)

    fun activate(i: Int) {
        selected = i
        if (i < history.size) { confirmClear = false; return }
        if (history.isEmpty()) return
        if (confirmClear) { c.nfc.clearHistory(); confirmClear = false; selected = 0 }
        else confirmClear = true
    }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> { selected = moveSelection(key, sel, rows.size); confirmClear = false }
            DeckKey.Ok, DeckKey.Enter -> activate(sel)
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("OKUMA GEÇMİŞİ", "${history.size}")
        val record = history.getOrNull(sel)
        if (record != null) {
            MonoLine(record.type, Cd.Amber, 10)
            MonoLine("UID ${record.uid}", Cd.Cyan, 9)
            MonoLine(record.ndef?.let { "NDEF $it" } ?: "NDEF içeriği yok", Cd.Text, 9)
        } else if (history.isEmpty()) {
            Notice("Henüz kart okunmadı. RFID / NFC ▸ Oku ile okunan etiketler burada saklanır.", Cd.Cyan)
        }
        MenuList(rows, sel, Modifier.weight(1f), { selected = it }, ::activate)
        KeyHint("▲▼ seç · OK · ◀ geri")
    }
}
