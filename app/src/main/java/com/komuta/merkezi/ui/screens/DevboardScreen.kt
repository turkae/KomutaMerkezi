package com.komuta.merkezi.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.data.devboard.DevboardInfo
import com.komuta.merkezi.data.devboard.DevboardNetwork
import com.komuta.merkezi.data.devboard.DevboardSettings
import com.komuta.merkezi.data.devboard.DevboardUart
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.MonoLine
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val tabs = listOf("BİLGİ", "AĞLAR", "SERİ", "LED", "AYAR")
private const val TAB_INFO = 0
private const val TAB_NETWORKS = 1
private const val TAB_SERIAL = 2
private const val TAB_LED = 3

private enum class Field(val label: String, val secret: Boolean = false) {
    Host("Kart adresi"),
    Command("Komut"),
    ApSsid("Kartın ağ adı"),
    ApPass("Kartın ağ parolası", true),
    StaSsid("Bağlanılacak ağ"),
    StaPass("O ağın parolası", true),
    Hostname("Cihaz adı"),
}

/** Listedeki tek satır: dokununca ya da OK ile [action] çalışır. */
private class Item(val title: String, val value: String = "", val color: Color = Cd.Text, val action: (() -> Unit)? = null)

@Composable
fun DevboardScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = c.devboard

    var tab by remember { mutableIntStateOf(TAB_INFO) }
    var selected by remember { mutableIntStateOf(0) }
    var host by remember { mutableStateOf(client.host) }
    var info by remember { mutableStateOf<DevboardInfo?>(null) }
    var networks by remember { mutableStateOf<List<DevboardNetwork>?>(null) }
    var settings by remember { mutableStateOf<DevboardSettings?>(null) }
    var baud by remember { mutableStateOf<Int?>(null) }
    var uart by remember { mutableStateOf<DevboardUart?>(null) }
    val output = remember { mutableStateListOf<String>() }
    var editing by remember { mutableStateOf<Field?>(null) }
    var buffer by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var rebootArmed by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            uart?.close()
            deck.setKeyboardFocus(false)
        }
    }

    fun task(label: String, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        status = "$label…"
        scope.launch {
            try {
                block()
                if (status == "$label…") status = null
                feedback.confirm()
            } catch (e: Exception) {
                status = "HATA: ${e.message ?: e.javaClass.simpleName}"
                feedback.reject()
            } finally {
                busy = false
            }
        }
    }

    fun connect() = task("Karta bağlanılıyor") {
        client.host = host
        info = client.info()
    }

    fun appendOutput(chunk: String) {
        val parts = chunk.replace("\r", "").split('\n')
        if (output.isEmpty()) output.add("")
        output[output.lastIndex] = output.last() + parts.first()
        output.addAll(parts.drop(1))
        while (output.size > 200) output.removeAt(0)
    }

    fun toggleUart() {
        val open = uart
        if (open != null) {
            uart = null
            open.close()
            status = "Seri port kapatıldı"
            return
        }
        task("Seri port açılıyor") {
            baud = client.baudRate()
            val session = client.openUart()
            uart = session
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { session.readLoop { chunk -> scope.launch { appendOutput(chunk) } } }
                } catch (e: Exception) {
                    status = "HATA: seri port koptu: ${e.message}"
                }
                if (uart === session) uart = null
                session.close()
            }
        }
    }

    fun edit(field: Field, current: String) {
        editing = field
        buffer = current
        deck.setKeyboardFocus(true)
    }

    fun commit() {
        val field = editing ?: return
        val value = buffer
        editing = null
        deck.setKeyboardFocus(false)
        when (field) {
            Field.Host -> { host = value.trim(); info = null; settings = null; networks = null }
            Field.Command -> task("Gönderiliyor") { (uart ?: error("Seri port kapalı")).sendLine(value) }
            Field.ApSsid -> settings = settings?.copy(apSsid = value)
            Field.ApPass -> settings = settings?.copy(apPass = value)
            Field.StaSsid -> settings = settings?.copy(staSsid = value)
            Field.StaPass -> settings = settings?.copy(staPass = value)
            Field.Hostname -> settings = settings?.copy(hostname = value)
        }
    }

    fun editItem(field: Field, current: String): Item {
        val shown = when {
            editing == field -> "$buffer▌"
            field.secret && current.isNotEmpty() -> "••••••"
            else -> current.ifEmpty { "(boş)" }
        }
        return Item(field.label, shown, if (editing == field) Cd.Amber else Cd.Text) {
            if (editing == field) commit() else edit(field, current)
        }
    }

    fun led(name: String, color: Color, r: Int, g: Int, b: Int) = Item("● $name", "", color) {
        task("LED ayarlanıyor") { client.led(r, g, b) }
    }

    // Başka bir istek sürerken AYAR sekmesi açılırsa okuma, o istek bitince bir kez yapılır (hatada yinelenmez)
    var autoLoad by remember(tab, info != null) { mutableStateOf(true) }
    LaunchedEffect(tab, info != null, busy) {
        if (autoLoad && !busy && tab == tabs.lastIndex && info != null && settings == null) {
            autoLoad = false
            task("Ayarlar okunuyor") { settings = client.settings() }
        }
    }

    val items: List<Item> = buildList {
        when (tab) {
            TAB_INFO -> {
                add(editItem(Field.Host, host))
                add(Item("BAĞLAN / YENİLE", "", Cd.Green) { connect() })
                add(Item("Telefonun WiFi ayarlarını aç", "", Cd.Cyan) {
                    context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                })
                val i = info
                if (i == null) {
                    add(Item("1) Kartı Flipper'a tak ya da USB ile besle", color = Cd.TextDim))
                    add(Item("2) Telefonu 'blackmagic' ağına bağla", "parola: iamwitcher", Cd.TextDim))
                    add(Item("3) BAĞLAN'a dokun", color = Cd.TextDim))
                } else {
                    add(Item("Yazılım sürümü", i.version))
                    add(Item("Derleme tarihi", i.buildDate))
                    add(Item("Çip", i.model))
                    add(Item("Boş bellek", "${i.freeHeap / 1024} KB"))
                    add(Item("IP adresi", i.ip))
                    add(Item("MAC adresi", i.mac))
                    add(Item(if (rebootArmed) "Emin misin? Tekrar dokun" else "Kartı yeniden başlat", "", Cd.Red) {
                        if (!rebootArmed) rebootArmed = true else {
                            rebootArmed = false
                            task("Yeniden başlatılıyor") { client.reboot(); info = null; settings = null }
                        }
                    })
                }
            }
            TAB_NETWORKS -> {
                add(Item("AĞLARI TARA", "", Cd.Green) { task("Kart ağları tarıyor") { networks = client.networks() } })
                networks?.let { list ->
                    if (list.isEmpty()) add(Item("Ağ bulunamadı", color = Cd.TextDim))
                    for (n in list) {
                        add(Item(n.ssid.ifEmpty { "(gizli ağ)" }, "K${n.channel} ${n.rssi}dBm ${n.auth}", if (n.auth == "OPEN" || n.auth == "WEP") Cd.Red else Cd.Text))
                    }
                }
            }
            TAB_SERIAL -> {
                add(Item(if (uart == null) "SERİ PORTU AÇ" else "SERİ PORTU KAPAT", baud?.let { "$it baud" } ?: "", if (uart == null) Cd.Green else Cd.Red) { toggleUart() })
                if (uart != null) add(editItem(Field.Command, ""))
                add(Item("Hız değiştir", "9600 → 230400", Cd.Cyan) {
                    task("Seri hız ayarlanıyor") {
                        val rates = listOf(9600, 19200, 38400, 57600, 115200, 230400)
                        val next = rates[(rates.indexOf(client.baudRate()) + 1) % rates.size]
                        client.setBaudRate(next)
                        baud = next
                    }
                })
                add(Item("Ekranı temizle", "", Cd.TextDim) { output.clear() })
            }
            TAB_LED -> {
                add(led("Kırmızı", Cd.Red, 255, 0, 0))
                add(led("Yeşil", Cd.Green, 0, 255, 0))
                add(led("Mavi", Color(0xFF4C7DFF), 0, 0, 255))
                add(led("Sarı", Cd.Amber, 255, 180, 0))
                add(led("Turkuaz", Cd.Cyan, 0, 255, 255))
                add(led("Beyaz", Color.White, 255, 255, 255))
                add(led("LED'i kapat", Cd.TextDim, 0, 0, 0))
            }
            else -> {
                val s = settings
                if (s == null) {
                    add(Item("Ayarları oku", "", Cd.Green) { task("Ayarlar okunuyor") { client.host = host; settings = client.settings() } })
                } else {
                    val modes = listOf("AP" to "Kendi ağını yayar", "STA" to "Mevcut ağa bağlanır", "Disabled" to "WiFi kapalı")
                    val mode = modes.indexOfFirst { it.first == s.wifiMode }.coerceAtLeast(0)
                    add(Item("WiFi modu", modes[mode].second, Cd.Cyan) { settings = s.copy(wifiMode = modes[(mode + 1) % modes.size].first) })
                    add(editItem(Field.ApSsid, s.apSsid))
                    add(editItem(Field.ApPass, s.apPass))
                    add(editItem(Field.StaSsid, s.staSsid))
                    add(editItem(Field.StaPass, s.staPass))
                    add(editItem(Field.Hostname, s.hostname))
                    add(Item("USB modu", if (s.usbMode == "DAP") "DAPLink" else "Black Magic", Cd.Cyan) {
                        settings = s.copy(usbMode = if (s.usbMode == "DAP") "BM" else "DAP")
                    })
                    add(Item("KAYDET", "yeniden başlatınca geçerli", Cd.Green) {
                        task("Kaydediliyor") {
                            client.saveSettings(s)
                            status = "Kaydedildi. BİLGİ sekmesinden kartı yeniden başlatın"
                        }
                    })
                }
            }
        }
    }

    fun openTab(i: Int) {
        tab = i
        selected = 0
        rebootArmed = false
        editing = null
        deck.setKeyboardFocus(false)
    }

    OnDeckKey { key ->
        if (editing != null) {
            when (key) {
                is DeckKey.Text -> buffer += key.value
                DeckKey.Backspace -> buffer = buffer.dropLast(1)
                DeckKey.Enter, DeckKey.Ok -> commit()
                else -> {}
            }
            return@OnDeckKey
        }
        when (key) {
            DeckKey.Up, DeckKey.Down -> if (items.isNotEmpty()) selected = (selected + (if (key == DeckKey.Down) 1 else -1) + items.size) % items.size
            DeckKey.Left -> if (tab == 0) deck.back() else openTab(tab - 1)
            DeckKey.Right -> openTab((tab + 1) % tabs.size)
            DeckKey.Ok, DeckKey.Enter -> items.getOrNull(selected)?.action?.invoke()
            else -> {}
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(tab) { listState.scrollToItem(0) }
    KeepVisible(listState, selected)
    val outputState = rememberLazyListState()
    LaunchedEffect(output.size, output.lastOrNull()) { if (output.isNotEmpty()) outputState.scrollToItem(output.lastIndex) }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("WiFi GELİŞTİRME KARTI", if (info != null) "BAĞLI" else "BAĞLI DEĞİL")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            tabs.forEachIndexed { i, name ->
                Box(
                    Modifier.weight(1f)
                        .background(if (i == tab) Cd.Amber.copy(alpha = 0.25f) else Color(0xFF10161E), RoundedCornerShape(4.dp))
                        .border(0.8.dp, if (i == tab) Cd.Amber else Cd.Cyan.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
                        .clickable(remember { MutableInteractionSource() }, null) { openTab(i) }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(name, style = hudText(10, if (i == tab) Cd.Amber else Cd.Text, FontWeight.Bold, mono = true), maxLines = 1)
                }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            itemsIndexed(items) { i, item ->
                ItemRow(item, i == selected) {
                    selected = i
                    item.action?.invoke()
                }
            }
        }
        if (tab == TAB_SERIAL && output.isNotEmpty()) {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().background(Color(0xFF05080B)).padding(4.dp),
                state = outputState,
            ) {
                itemsIndexed(output) { _, line -> Text(line, style = hudText(9, Cd.Green, mono = true)) }
            }
        }
        status?.let { MonoLine(it, if (it.startsWith("HATA")) Cd.Red else Cd.Green, 9) }
        KeyHint(if (editing != null) "Klavyeden yaz · ENTER onayla" else "◀▶ sekme · ↑↓ seç · OK/dokun uygula")
    }
}

/** Yalnız seçili satır ekran dışındaysa kaydırır; dokunulan liste parmağın altından kaymaz. */
@Composable
internal fun KeepVisible(state: LazyListState, index: Int) {
    LaunchedEffect(index) {
        val layout = state.layoutInfo
        if (layout.visibleItemsInfo.isEmpty()) return@LaunchedEffect
        val fullyVisible = layout.visibleItemsInfo.any { it.index == index && it.offset >= 0 && it.offset + it.size <= layout.viewportEndOffset }
        if (!fullyVisible) state.scrollToItem(index)
    }
}

@Composable
private fun ItemRow(item: Item, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) Cd.Amber.copy(alpha = 0.14f) else Color(0xFF0B1A24), RoundedCornerShape(4.dp))
            .border(if (selected) 1.2.dp else 0.5.dp, if (selected) Cd.Amber else Cd.Cyan.copy(alpha = 0.25f), RoundedCornerShape(4.dp))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(item.title, style = hudText(11, item.color), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (item.value.isNotEmpty()) Text(item.value, style = hudText(10, Cd.Cyan, mono = true), maxLines = 1)
    }
}
