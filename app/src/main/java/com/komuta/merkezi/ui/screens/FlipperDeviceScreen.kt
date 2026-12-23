package com.komuta.merkezi.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.flipper.FlipperInfo
import com.komuta.merkezi.flipper.FlipperStatus
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.MenuEntry
import com.komuta.merkezi.ui.components.cyberdeck.MenuList
import com.komuta.merkezi.ui.components.cyberdeck.MonoLine
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.components.cyberdeck.moveSelection
import com.komuta.merkezi.ui.theme.Cd
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private class DeviceAction(val label: String, val detail: String? = null, val run: () -> Unit)

/** Cihazın verdiği tüm alanlar (device_info + power_info), anahtar sırasıyla. */
private fun fieldRows(info: FlipperInfo?): List<MenuEntry> =
    info?.raw.orEmpty().toSortedMap().map { (k, v) -> MenuEntry(k, v) }

/** Flipper'ın kimliği, yazılımı, pili, SD kartı ve cihaz işlemleri. */
@Composable
fun FlipperDeviceScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val conn by c.flipper.connection.collectAsState()
    val info by c.flipper.info.collectAsState()
    val infoError by c.flipper.infoError.collectAsState()
    val counts by c.flipper.byteCounts.collectAsState()
    val ready = conn.status == FlipperStatus.READY
    val scope = rememberCoroutineScope()
    var selected by remember { mutableIntStateOf(0) }
    var showFields by remember { mutableStateOf(false) }
    var rebootArmed by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    fun task(label: String, block: suspend () -> String) {
        status = "$label…"
        scope.launch {
            try {
                status = block()
                feedback.confirm()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = "HATA: ${e.message}"
                feedback.reject()
            }
        }
    }

    val actions = if (!ready) {
        listOf(DeviceAction("Bağlantı Ekranını Aç") { deck.navigate(DeckScreen.FlipperManager) })
    } else {
        listOf(
            DeviceAction("Flipper'ı Bul", "ses + ışık") {
                task("Uyarı gönderiliyor") { c.flipper.client.findDevice(); "Flipper uyarı verdi" }
            },
            DeviceAction("Saati Eşitle", "▶") { deck.navigate(DeckScreen.ClockSet) },
            DeviceAction("Bağlantıyı Test Et", "ping") {
                task("Ping") {
                    val ms = c.flipper.client.ping() ?: throw IllegalStateException("yanıt yok")
                    "Flipper yanıt verdi: $ms ms · TX ${counts.first}B / RX ${counts.second}B"
                }
            },
            DeviceAction("Bilgileri Yenile") {
                task("Bilgiler okunuyor") {
                    c.flipper.client.refreshInfo() ?: throw IllegalStateException("bilgi okunamadı")
                    "Bilgiler güncellendi"
                }
            },
            DeviceAction("Tüm Cihaz Alanları", "${info?.raw?.size ?: 0}") { showFields = true; selected = 0 },
            DeviceAction(if (rebootArmed) "Onayla: yeniden başlat" else "Yeniden Başlat", if (rebootArmed) "tekrar OK" else null) {
                if (!rebootArmed) rebootArmed = true
                else {
                    rebootArmed = false
                    task("Yeniden başlatılıyor") { c.flipper.client.reboot(); "Komut gönderildi; bağlantı kopacak" }
                }
            },
            DeviceAction("Bağlantıyı Kes") { c.flipper.disconnect() },
        )
    }
    val fields = if (showFields && ready) fieldRows(info) else null
    val count = fields?.size ?: actions.size
    val sel = selected.coerceIn(0, (count - 1).coerceAtLeast(0))

    fun activate(i: Int) {
        selected = i
        val action = actions.getOrNull(i) ?: return
        // Başka satıra geçilirse yeniden başlatma onayı düşer
        if (!action.label.contains("aşlat")) rebootArmed = false
        action.run()
    }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> { selected = moveSelection(key, sel, count); rebootArmed = false }
            DeckKey.Ok, DeckKey.Enter -> if (fields == null) activate(sel)
            DeckKey.Left -> if (fields != null) { showFields = false; selected = 0 } else deck.back()
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        ScreenHeader("FLIPPER · CİHAZ", if (ready) "BAĞLI" else "BAĞLI DEĞİL")
        if (fields != null) {
            MenuList(fields, sel, Modifier.weight(1f), { selected = it }, { selected = it })
            KeyHint("▲▼ gezin · ◀ geri")
            return@Column
        }
        if (ready) {
            val i = info
            MonoLine("● ${conn.deviceName ?: "Flipper"}  ·  ${i?.hardwareModel ?: "—"}  ·  donanım ${i?.hardwareVersion ?: "—"}", Cd.Green, 9)
            MonoLine("YAZILIM ${i?.firmwareVersion ?: "—"} ${i?.firmwareOrigin ?: ""}  ·  ${i?.firmwareBuildDate ?: ""}", Cd.Text, 9)
            MonoLine(
                "PİL ${i?.batteryPercent?.let { "%$it" } ?: "—"} ${i?.batteryState ?: ""}" +
                    (i?.batteryTemp?.let { "  ·  $it°C" } ?: "") + "  ·  RADYO ${i?.radioStack ?: "—"}",
                Cd.Cyan, 9,
            )
            MonoLine(
                if (i?.sdPresent == true) "SD boş ${(i.sdFree ?: 0) / 1_048_576} / ${(i.sdTotal ?: 0) / 1_048_576} MB" else "SD yok / okunamadı",
                Cd.Amber, 9,
            )
            if (i == null) MonoLine("BİLGİ OKUNAMADI: ${infoError ?: "okunuyor…"}", Cd.Red, 8)
        } else {
            MonoLine("Cihaz bilgisi için Flipper'a bağlanın", Cd.Amber, 10)
        }
        MenuList(actions.map { MenuEntry(it.label, it.detail) }, sel, Modifier.weight(1f), { selected = it }, ::activate)
        status?.let { MonoLine(it, if (it.startsWith("HATA")) Cd.Red else Cd.Green, 9) }
        KeyHint("▲▼ seç · OK uygula · ◀ geri")
    }
}
