package com.komuta.merkezi.ui.screens

import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.MenuEntry
import com.komuta.merkezi.ui.components.cyberdeck.MenuList
import com.komuta.merkezi.ui.components.cyberdeck.Notice
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.components.cyberdeck.moveSelection
import com.komuta.merkezi.ui.theme.Cd

/*
 * Menü ağacı (docs/AION_ENVANTER.md). Menüdeki her satır gerçek, çalışan bir özelliğe gider;
 * demo ya da "henüz yok" satırı bulunmaz.
 */

/** Menü satırı: [tag] satırın sağında kısa durum etiketi olarak görünür. */
internal class AionItem(
    val label: String,
    val tag: String? = null,
    val enabled: Boolean = true,
    val onOpen: () -> Unit,
)

/** Sayaçlı (n/N) ortak menü ekranı; alt menülerin ve Flipper kategorilerinin ortak iskeleti. */
@Composable
internal fun AionMenu(
    title: String,
    items: List<AionItem>,
    hint: String = "▲▼ seç · OK aç · ◀ geri",
    notice: (@Composable () -> Unit)? = null,
) {
    var selected by remember { mutableIntStateOf(0) }
    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, items.size)
            DeckKey.Ok, DeckKey.Enter -> items.getOrNull(selected)?.onOpen?.invoke()
            else -> {}
        }
    }
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader(title, "${selected + 1}/${items.size}")
        notice?.invoke()
        MenuList(
            items.map { MenuEntry(it.label, it.tag, it.enabled) },
            selected,
            Modifier.weight(1f),
            { selected = it },
            { i -> items[i].onOpen() },
        )
        KeyHint(hint)
    }
}

// ───────────────────────────────────────────── SAAT ─────────────────────────────────────────────

@Composable
fun ClockMenuScreen() {
    val deck = LocalDeck.current
    AionMenu(
        "SAAT",
        listOf(
            AionItem("Saat Ekranı") { deck.navigate(DeckScreen.ClockFace) },
            // Telefon saatini uygulamalar değiştiremez: sistemin tarih ayarı açılır
            AionItem("Saati Ayarla", "Android") { deck.settingsOpener?.invoke(Settings.ACTION_DATE_SETTINGS) },
            AionItem("Bildirim Filtreleri") { deck.navigate(DeckScreen.NotifyFilters) },
            AionItem("Ana Menü") { deck.home() },
        ),
    )
}

// ─────────────────────────────────────────── BLUETOOTH ───────────────────────────────────────────

@Composable
fun BluetoothMenuScreen() {
    val deck = LocalDeck.current
    AionMenu(
        "BLUETOOTH",
        listOf(
            AionItem("BT Tara") { deck.navigate(DeckScreen.BluetoothScan) },
            AionItem("Kayıtlı Cihazlar") { deck.navigate(DeckScreen.BluetoothBonded) },
            AionItem("Ana Menü") { deck.home() },
        ),
        notice = { Notice("BT Tara ve Kayıtlı Cihazlar gerçek Android Bluetooth verisini gösterir (örnek cihaz yok).", Cd.Cyan) },
    )
}

// ─────────────────────────────────────────── KIZILÖTESİ ───────────────────────────────────────────

@Composable
fun InfraredMenuScreen() {
    val deck = LocalDeck.current
    val c = LocalContainer.current
    val favorites by c.settings.irFavorites.collectAsState()
    AionMenu(
        "KIZILÖTESİ",
        listOf(
            AionItem("Öğren") { deck.navigate(DeckScreen.IrLearn) },
            AionItem("Kayıtlı") { deck.navigate(DeckScreen.IrSaved) },
            AionItem("Hazır Komutlar") { deck.navigate(DeckScreen.IrTypes) },
            AionItem("Klima Kontrol") { deck.navigate(DeckScreen.IrAc) },
            AionItem("Toplu TV Kapat") { deck.navigate(DeckScreen.InfraredSweep) },
            AionItem("Favoriler", "${favorites.size}") { deck.navigate(DeckScreen.InfraredFavorites) },
        ),
        hint = "▲▼ seç · OK aç · ◀ geri",
    )
}

// ───────────────────────────────────────────── RFID ─────────────────────────────────────────────

/** Telefonun kendi NFC'si (13,56 MHz). Flipper ile kart işlemleri Flipper merkezindedir. */
@Composable
fun RfidMenuScreen() {
    val deck = LocalDeck.current
    val c = LocalContainer.current
    val history by c.nfc.history.collectAsState()
    AionMenu(
        "RFID / NFC",
        listOf(
            AionItem("Oku") { deck.navigate(DeckScreen.RfidRead) },
            AionItem("Yaz", "NDEF") { deck.navigate(DeckScreen.NfcWrite) },
            AionItem("Kayıtlı", "${history.size}") { deck.navigate(DeckScreen.NfcHistory) },
            AionItem("Ayarlar", "Android") { deck.settingsOpener?.invoke(Settings.ACTION_NFC_SETTINGS) },
            AionItem("Ana Menü") { deck.home() },
        ),
        notice = { Notice("Telefonun NFC'si (13,56 MHz). 125 kHz için Flipper merkezini kullanın.", Cd.Cyan) },
    )
}
