package com.komuta.merkezi.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.data.notify.NotificationStore
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.flipper.FlipperStatus
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.MenuEntry
import com.komuta.merkezi.ui.components.cyberdeck.MenuList
import com.komuta.merkezi.ui.components.cyberdeck.MonoLine
import com.komuta.merkezi.ui.components.cyberdeck.Notice
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.components.cyberdeck.moveSelection
import com.komuta.merkezi.ui.theme.Cd
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/* AION Saat → Saati Ayarla, Bildirim Filtreleri ve Sistem → Ayarlar → WiFi Unut, Sıfırla. */

private class Act(val label: String, val detail: String? = null, val enabled: Boolean = true, val run: () -> Unit)

@Composable
private fun ActScreen(
    title: String,
    rows: List<Act>,
    hint: String = "▲▼ seç · OK uygula · ◀ geri",
    notice: String? = null,
    noticeColor: Color = Cd.Cyan,
    status: String? = null,
) {
    var selected by remember { mutableIntStateOf(0) }
    val sel = selected.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, sel, rows.size)
            DeckKey.Ok, DeckKey.Enter -> rows.getOrNull(sel)?.takeIf { it.enabled }?.run?.invoke()
            else -> {}
        }
    }
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader(title, "${sel + 1}/${rows.size}")
        notice?.let { Notice(it, noticeColor) }
        MenuList(rows.map { MenuEntry(it.label, it.detail, it.enabled) }, sel, Modifier.weight(1f), { selected = it }) { i ->
            rows.getOrNull(i)?.takeIf { it.enabled }?.run?.invoke()
        }
        status?.let { MonoLine(it, if (it.startsWith("HATA")) Cd.Red else Cd.Green, 9) }
        KeyHint(hint)
    }
}

private fun open(context: android.content.Context, action: String): Boolean =
    runCatching { context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

@Composable
fun ClockSetScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val connection by c.flipper.connection.collectAsState()
    val ready = connection.status == FlipperStatus.READY
    val format = remember { SimpleDateFormat("d MMM yyyy  HH:mm:ss", Locale("tr", "TR")) }
    val now by produceState(System.currentTimeMillis()) { while (true) { value = System.currentTimeMillis(); delay(500) } }
    var drift by remember { mutableStateOf<Long?>(null) } // Flipper - telefon (ms)
    var status by remember { mutableStateOf<String?>(null) }

    suspend fun readFlipper() {
        try {
            drift = c.flipper.client.readClock().timeInMillis - System.currentTimeMillis()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            status = "HATA: ${e.message}"
        }
    }
    LaunchedEffect(ready) { if (ready) readFlipper() else drift = null }

    val flipperLine = drift?.let {
        val seconds = it / 1000
        "Flipper: ${format.format(Calendar.getInstance().apply { timeInMillis = now + it }.time)}  (fark ${if (seconds > 0) "+" else ""}$seconds sn)"
    } ?: if (ready) "Flipper saati okunuyor…" else "Flipper bağlı değil"

    ActScreen(
        "SAATİ AYARLA",
        listOf(
            Act("Telefon saat ayarları", "Android ▶") {
                if (!open(context, Settings.ACTION_DATE_SETTINGS)) status = "HATA: ayar ekranı açılamadı"
            },
            Act("Flipper saatini eşitle", "telefondan", ready) {
                scope.launch {
                    try {
                        c.flipper.client.syncClock()
                        readFlipper()
                        status = "Flipper saati telefonla eşitlendi"
                        feedback.confirm()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        status = "HATA: ${e.message}"
                        feedback.reject()
                    }
                }
            },
            Act("Geri") { deck.back() },
        ),
        notice = "Telefon: ${format.format(now)}\n$flipperLine\nAndroid, uygulamaların telefon saatini değiştirmesine izin vermez; telefon saati sistem ayarından değişir.",
        status = status,
    )
}

@Composable
fun NotifyFiltersScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val context = LocalContext.current
    val items by NotificationStore.items.collectAsState()
    val hidden by c.settings.notifyHidden.collectAsState()
    val content by c.settings.notifyContent.collectAsState()
    val ongoing by c.settings.notifyOngoing.collectAsState()
    val granted by produceState(NotificationStore.accessGranted(context)) {
        while (true) { delay(1000); value = NotificationStore.accessGranted(context) }
    }
    // Uygulama listesi: şu an bildirimi olanlar ve daha önce gizlenenler
    val apps = (items.map { it.packageName to it.appName } + hidden.filter { h -> items.none { it.packageName == h } }.map { it to it })
        .distinctBy { it.first }.sortedBy { it.second.lowercase() }
    val rows = listOf(
        Act("Bildirim erişimi", if (granted) "AÇIK ▶" else "KAPALI ▶") {
            if (!open(context, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) feedback.reject()
        },
        Act("İçeriği göster", if (content) "AÇIK" else "KAPALI") { c.settings.setNotifyContent(!content); feedback.toggle() },
        Act("Süren bildirimler", if (ongoing) "GÖSTER" else "GİZLE") { c.settings.setNotifyOngoing(!ongoing); feedback.toggle() },
    ) + apps.map { (pkg, name) ->
        Act(name, if (pkg in hidden) "gizli" else "gösteriliyor") { c.settings.toggleNotifyHidden(pkg); feedback.toggle() }
    } + Act("Geri") { deck.back() }
    ActScreen(
        "BİLDİRİM FİLTRELERİ", rows,
        notice = if (granted) "Bildirimler yalnız bellekte tutulur, kaydedilmez."
        else "Erişim kapalı. Android anahtarı gri gösterirse: Ayarlar > Uygulamalar > Komuta Merkezi > ⋮ > Kısıtlanmış ayarlara izin ver.",
        noticeColor = if (granted) Cd.Cyan else Cd.Amber,
    )
}

@Composable
fun WifiForgetScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val context = LocalContext.current
    val networks by c.labScopeStore.networks.collectAsState()
    var armed by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    fun confirm(id: String, action: () -> Unit) {
        if (armed == id) {
            action(); armed = null; feedback.confirm()
        } else {
            armed = id; feedback.button(); status = "Silmek için OK'a bir kez daha basın"
        }
    }
    val rows = listOf(
        Act("Telefonun kayıtlı ağları", "Android ▶") {
            if (!open(context, Settings.ACTION_WIFI_SETTINGS)) status = "HATA: WiFi ayarları açılamadı"
        },
    ) + networks.map { n ->
        Act("Unut: ${n.ssid}", if (armed == n.id) "OK = sil" else n.label) {
            confirm(n.id) { c.labScopeStore.removeNetwork(n.id); status = "${n.ssid} unutuldu" }
        }
    } + Act("Geri") { deck.back() }
    ActScreen(
        "WiFi UNUT", rows,
        notice = "Bu uygulamanın sakladığı tek WiFi bilgisi laboratuvar kapsamındaki ağlardır (denetim kaydı korunur). " +
            "Telefonun kayıtlı ağlarını Android yalnız kendi ayar ekranından unutturur.",
        status = status,
    )
}

@Composable
fun ResetScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    var done by remember { mutableStateOf(false) }
    ActScreen(
        "SIFIRLA",
        listOf(
            Act("Vazgeç") { deck.back() },
            Act("Evet, ayarları sıfırla", null, !done) {
                c.settings.resetAll()
                done = true
                feedback.confirm()
            },
        ),
        notice = "Silinir: görünüm ve ses ayarları, favoriler, oyun rekorları, IR kayıtları, klima seçimi, bildirim filtreleri, güvenli ağ referansları.\n" +
            "Korunur: PIN ve kilit, laboratuvar kapsamı, denetim kaydı, notlar, hata kayıtları.",
        noticeColor = Cd.Amber,
        status = if (done) "Ayarlar varsayılana döndürüldü" else null,
    )
}
