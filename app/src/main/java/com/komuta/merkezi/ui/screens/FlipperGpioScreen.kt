package com.komuta.merkezi.ui.screens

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.flipper.FlipperRpc
import com.komuta.merkezi.flipper.FlipperStatus
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.MonoLine
import com.komuta.merkezi.ui.components.cyberdeck.Notice
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText
import kotlinx.coroutines.launch

/** Pin satırının bilinen durumu; null = henüz okunmadı. */
private data class PinState(val isOutput: Boolean?, val value: Boolean?)

/**
 * Flipper Zero'nun 8 pinli genişletme başlığını (GPIO) gerçek RPC ile kontrol eder: GİRİŞ/ÇIKIŞ modu,
 * çıkışta 0/1 yazma, girişte okuma ve başlığın 1 numaralı pinindeki 5V (OTG) çıkışı.
 * Kablosuz saldırı işlevi (deauth, sahte erişim noktası vb.) içermez/içermeyecek.
 */
@Composable
fun FlipperGpioScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val conn by c.flipper.connection.collectAsState()
    val ready = conn.status == FlipperStatus.READY
    val states = remember { mutableStateMapOf<Int, PinState>() }
    var otg by remember { mutableStateOf<Boolean?>(null) }
    var selected by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val rows = FlipperRpc.GPIO_PINS.size + 1 // + 5V (OTG) satırı

    suspend fun refreshAll() {
        try {
            val modes = c.flipper.client.gpioGetAllModes()
            FlipperRpc.GPIO_PINS.forEachIndexed { i, (_, _, pin) -> states[pin] = PinState(modes[i], null) }
            otg = c.flipper.client.gpioGetOtgMode()
            status = null
        } catch (e: Exception) {
            status = "HATA: ${e.message}"
        }
    }

    LaunchedEffect(ready) { if (ready) refreshAll() }

    fun toggleMode(pin: Int) {
        val st = states[pin] ?: return
        val toOutput = st.isOutput != true
        scope.launch {
            busy = true
            try {
                c.flipper.client.gpioSetPinMode(pin, toOutput)
                states[pin] = PinState(toOutput, if (toOutput) false else null)
                feedback.confirm()
            } catch (e: Exception) {
                status = "HATA: ${e.message}"; feedback.reject()
            }
            busy = false
        }
    }

    fun writeValue(pin: Int, value: Boolean) {
        scope.launch {
            busy = true
            try {
                c.flipper.client.gpioWritePin(pin, value)
                states[pin] = (states[pin] ?: PinState(true, null)).copy(value = value)
                feedback.confirm()
            } catch (e: Exception) {
                status = "HATA: ${e.message}"; feedback.reject()
            }
            busy = false
        }
    }

    fun readValue(pin: Int) {
        scope.launch {
            busy = true
            try {
                val v = c.flipper.client.gpioReadPin(pin)
                states[pin] = (states[pin] ?: PinState(false, null)).copy(value = v)
            } catch (e: Exception) {
                status = "HATA: ${e.message}"; feedback.reject()
            }
            busy = false
        }
    }

    fun toggleOtg() {
        val next = otg != true
        scope.launch {
            busy = true
            try {
                c.flipper.client.gpioSetOtgMode(next)
                otg = next
                status = if (next) "5V çıkışı AÇIK (pin 1). 3,3V modül bağlamayın" else "5V çıkışı kapatıldı"
                feedback.confirm()
            } catch (e: Exception) {
                status = "HATA: ${e.message}"; feedback.reject()
            }
            busy = false
        }
    }

    fun activate(i: Int) {
        if (i == FlipperRpc.GPIO_PINS.size) { toggleOtg(); return }
        val (_, _, pin) = FlipperRpc.GPIO_PINS[i]
        val st = states[pin]
        when {
            st?.isOutput == true -> writeValue(pin, st.value != true)
            st?.isOutput == false -> readValue(pin)
            else -> toggleMode(pin)
        }
    }

    OnDeckKey { key ->
        if (!ready || busy) return@OnDeckKey
        when (key) {
            DeckKey.Up -> selected = (selected - 1 + rows) % rows
            DeckKey.Down -> selected = (selected + 1) % rows
            DeckKey.Left -> if (selected < FlipperRpc.GPIO_PINS.size) toggleMode(FlipperRpc.GPIO_PINS[selected].third)
            DeckKey.Right, DeckKey.Ok, DeckKey.Enter -> activate(selected)
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("PİNLER (GPIO)", if (ready) "BAĞLI" else "BAĞLI DEĞİL")
        if (!ready) {
            Notice(
                "BAĞLI DEĞİL - Flipper Zero Bekleniyor\nOK ile Flipper yöneticisini aç\nBağlanınca Flipper'ın 8 pinli genişletme başlığı (PA7…PC0) buradan kontrol edilir.",
                Cd.Amber,
                Modifier.clickable(remember { MutableInteractionSource() }, null) { deck.navigate(DeckScreen.FlipperManager) },
            )
            KeyHint("OK/dokun: Flipper Zero Yöneticisi'ne git")
            return@Column
        }
        MonoLine("GİRİŞ pinde OKU, ÇIKIŞ pinde 0/1 — dokunarak veya ◀ ile mod değiştir", Cd.TextDim, 8)
        val listState = rememberLazyListState()
        KeepVisible(listState, selected)
        LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(FlipperRpc.GPIO_PINS.size) { i ->
                val (header, name, pin) = FlipperRpc.GPIO_PINS[i]
                GpioRow(name, header, states[pin], selected == i) { selected = i; activate(i) }
            }
            item {
                OtgRow(otg, selected == FlipperRpc.GPIO_PINS.size) { selected = FlipperRpc.GPIO_PINS.size; activate(selected) }
            }
        }
        status?.let { MonoLine(it, if (it.startsWith("HATA")) Cd.Red else Cd.Green, 9) }
        KeyHint("↑↓ pin seç · ◀ mod değiştir · OK/▶ uygula (yaz/oku)")
    }
}

@Composable
private fun GpioRow(name: String, header: Int, state: PinState?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) Cd.Amber.copy(alpha = 0.14f) else Color(0xFF0B1A24), RoundedCornerShape(4.dp))
            .border(if (selected) 1.2.dp else 0.6.dp, if (selected) Cd.Amber else Cd.Cyan.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(name, style = hudText(12, Cd.Text, FontWeight.Bold, mono = true), modifier = Modifier.width(46.dp))
        Text("pin $header", style = hudText(8, Cd.TextDim, mono = true), modifier = Modifier.width(44.dp))
        val mode = state?.isOutput
        Text(
            when (mode) { true -> "ÇIKIŞ"; false -> "GİRİŞ"; null -> "? (dokun)" },
            style = hudText(10, if (mode == null) Cd.TextDim else Cd.Amber, mono = true),
            modifier = Modifier.width(66.dp),
        )
        Box(Modifier.weight(1f))
        when (mode) {
            true -> Text(
                if (state?.value == true) "1 ●" else "0 ○",
                style = hudText(13, if (state?.value == true) Cd.Green else Cd.TextDim, FontWeight.Bold, mono = true),
            )
            false -> Text(
                when (state?.value) { true -> "YÜKSEK"; false -> "DÜŞÜK"; null -> "OKU" },
                style = hudText(11, if (state?.value != null) Cd.Cyan else Cd.TextDim, mono = true),
            )
            null -> {}
        }
    }
}

@Composable
private fun OtgRow(otg: Boolean?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) Cd.Amber.copy(alpha = 0.14f) else Color(0xFF0B1A24), RoundedCornerShape(4.dp))
            .border(if (selected) 1.2.dp else 0.6.dp, if (selected) Cd.Amber else Cd.Cyan.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("5V", style = hudText(12, Cd.Text, FontWeight.Bold, mono = true), modifier = Modifier.width(46.dp))
        Text("pin 1 güç", style = hudText(8, Cd.TextDim, mono = true), modifier = Modifier.width(60.dp))
        Box(Modifier.weight(1f))
        Box(Modifier.size(10.dp).background(if (otg == true) Cd.Green else Cd.TextDim, RoundedCornerShape(5.dp)))
        Text(if (otg == true) "AÇIK" else "KAPALI", style = hudText(11, if (otg == true) Cd.Green else Cd.TextDim, mono = true))
    }
}
