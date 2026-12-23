package com.komuta.merkezi.ui.screens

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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.data.net.NetworkGuard
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.MenuEntry
import com.komuta.merkezi.ui.components.cyberdeck.MenuList
import com.komuta.merkezi.ui.components.cyberdeck.Notice
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.components.cyberdeck.moveSelection
import com.komuta.merkezi.ui.theme.Cd
import kotlinx.coroutines.delay

/** Sahte ikiz, yayın seli, karma ve araya girme belirtileri için telefonun kendisiyle yapılan pasif kontrol. */
@Composable
fun NetGuardScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val context = LocalContext.current
    val scan by c.wifi.state.collectAsState()
    var baselineVersion by remember { mutableIntStateOf(0) }
    val link by produceState<NetworkGuard.Link?>(null) {
        while (true) { value = runCatching { NetworkGuard.read(context) }.getOrNull(); delay(2000) }
    }
    val granted = rememberPermission { c.permissions.wifiGranted }
    DisposableEffect(granted) {
        if (granted) { c.wifi.start(); c.wifi.scan() }
        onDispose { c.wifi.stop() }
    }

    // Ağ adı okunamıyorsa referans tutulmaz: farklı ağlar karışmasın
    val ssid = link?.ssid
    val baseline = remember(ssid, baselineVersion) { ssid?.let { c.settings.netBaseline(it) } }
    val findings = (NetworkGuard.connection(link, baseline) + NetworkGuard.evilTwin(scan.networks) + NetworkGuard.airspace(scan.networks))
        .sortedByDescending { it.warn }
    val actions = listOf(
        MenuEntry(if (granted) "Yeniden tara" else "WiFi izni ver", if (granted) "${scan.networks.size} ağ" else "ağlar taranamıyor"),
        MenuEntry("Bu ağı güvenli say", ssid ?: "ad okunamıyor", enabled = ssid != null),
        // Deauth çerçeveleri telefonun WiFi'siyle görülemez; izleme kipindeki ESP32 gerekir
        MenuEntry("Deauth / Pineapple algılama", "Marauder ▶"),
        MenuEntry("Geri"),
    )
    val items = actions + findings.map { MenuEntry((if (it.warn) "⚠ " else "") + it.title, it.detail) }
    var selected by remember { mutableIntStateOf(0) }
    val sel = selected.coerceIn(0, items.size - 1)
    fun activate(i: Int) {
        when (i) {
            0 -> { if (granted) c.wifi.scan() else deck.permissionRequester?.invoke(); feedback.button() }
            1 -> link?.let { l ->
                l.ssid?.let { c.settings.saveNetBaseline(it, l.encode()); baselineVersion++; feedback.confirm() }
            }
            2 -> deck.navigate(DeckScreen.Marauder)
            3 -> deck.back()
        }
    }
    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, sel, items.size)
            DeckKey.Ok, DeckKey.Enter -> activate(sel)
            else -> {}
        }
    }
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("SALDIRI TESPİTİ", "${sel + 1}/${items.size}")
        Notice(
            "Uyarılar kanıt değildir. Android, ağ geçidinin MAC adresini vermez: ARP sahteciliği buradan görülemez.",
            if (findings.any { it.warn }) Cd.Amber else Cd.Cyan,
        )
        scan.message?.let { Notice(it, Cd.Amber) }
        MenuList(items, sel, Modifier.weight(1f), { selected = it }, ::activate)
        KeyHint("▲▼ seç · OK uygula · ◀ geri")
    }
}
