package com.komuta.merkezi.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.data.flipper.FlipperScreenReader
import com.komuta.merkezi.data.flipper.NavStep
import com.komuta.merkezi.data.flipper.ScreenText
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.flipper.FlipperRpc
import com.komuta.merkezi.flipper.FlipperScreenFrame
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
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// ---- Canlı ekran -----------------------------------------------------------------------------------

/** Bir akış karesi: büyütülecek görüntü, ham pikseller ve tanınan yazılar. */
private class Shot(val image: ImageBitmap, val pixels: BooleanArray, val texts: List<ScreenText>)

private fun decodeFlipperFrame(f: FlipperScreenFrame, translate: Boolean): Shot? {
    if (f.data.size < 1024) return null
    val pixels = FlipperScreenReader.pixels(f.data, f.orientation)
    val colors = IntArray(128 * 64) { if (pixels[it]) FLIPPER_LCD_FG else FLIPPER_LCD_BG }
    // Dikey yönelimde yazılar döndüğü için çeviri yapılmaz
    val texts = if (translate && f.orientation <= 1) FlipperScreenReader.read(pixels) else emptyList()
    return Shot(Bitmap.createBitmap(colors, 128, 64, Bitmap.Config.ARGB_8888).asImageBitmap(), pixels, texts)
}

/** Flipper'ın ekranını canlı yansıtır; yön tuşları/OK/GERİ Flipper'a iletilir (gerçek uzaktan kontrol). */
@Composable
fun FlipperLiveScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val conn by c.flipper.connection.collectAsState()
    val ready = conn.status == FlipperStatus.READY
    var shot by remember { mutableStateOf<Shot?>(null) }
    var turkish by rememberSaveable { mutableStateOf(true) }
    var navigation by remember { mutableStateOf<Job?>(null) }
    var longArmed by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var streamNote by remember { mutableStateOf<String?>(null) }
    var pressed by remember { mutableIntStateOf(-1) }
    val queue = remember { Channel<Pair<Int, Boolean>>(8, BufferOverflow.DROP_OLDEST) }
    val scope = rememberCoroutineScope()

    // Ekran akışı: bağlantı hazır olunca başlat, ekrandan çıkınca kapat.
    // İlk kare birkaç saniyede gelmezse (Flipper kilitliyse ya da istek kaybolduysa) yeniden denenir;
    // sonsuza dek "Görüntü bekleniyor" yazısında kalınmaz.
    LaunchedEffect(ready) {
        shot = null
        status = null
        if (!ready) { streamNote = null; return@LaunchedEffect }
        var attempt = 0
        while (isActive && shot == null) {
            streamNote = if (attempt == 0) "Ekran akışı başlatılıyor…" else "Görüntü gelmiyor, yeniden deneniyor ($attempt/3)…"
            var error: String? = null
            try {
                c.flipper.client.startScreenStream()
            } catch (e: Exception) {
                error = e.message
            }
            withTimeoutOrNull(5000) { while (shot == null) delay(120) }
            if (shot != null) break
            attempt++
            if (attempt > 3) {
                streamNote = "Görüntü gelmiyor" + (error?.let { ": $it" } ?: "") +
                    ". Yönetici'den Bağlantıyı Kes deyip yeniden bağlanın"
                return@LaunchedEffect
            }
        }
        streamNote = null
    }
    // Çeviri arka planda yapılır; yetişilemeyen kareler atlanır. Dil değişince son kare yeniden işlenir.
    LaunchedEffect(turkish) {
        c.flipper.client.screenFrames.conflate().collect { f ->
            withContext(Dispatchers.Default) { decodeFlipperFrame(f, turkish) }?.let { shot = it; streamNote = null }
        }
    }
    DisposableEffect(Unit) { onDispose { c.flipper.client.stopScreenStreamAsync() } }

    // Tuş kuyruğu: sırayla gönderilir, taşarsa en eski düşer
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        for ((key, long) in queue) {
            try {
                c.flipper.client.pressKey(key, long)
            } catch (e: Exception) {
                status = "HATA: ${e.message}"
            }
        }
    }

    fun send(key: Int, forceLong: Boolean = false) {
        if (!ready) { feedback.reject(); return }
        navigation?.cancel()
        pressed = key
        val long = longArmed || forceLong
        longArmed = false
        queue.trySend(key to long)
        scope.launch { kotlinx.coroutines.delay(140); if (pressed == key) pressed = -1 }
    }

    /** Dokunulan satıra Flipper tuşlarıyla adım adım gider, seçim ona gelince OK basar. */
    fun goTo(target: ScreenText) {
        navigation?.cancel()
        status = "${target.turkish} açılıyor…"
        navigation = scope.launch {
            var failure = "${target.turkish} satırına gidilemedi"
            try {
                for (attempt in 0 until 20) {
                    val texts = shot?.texts.orEmpty()
                    when (val step = FlipperScreenReader.nextStep(texts, target.source)) {
                        NavStep.Confirm -> {
                            c.flipper.client.pressKey(FlipperRpc.InputKey.OK)
                            status = null
                            return@launch
                        }
                        NavStep.Lost -> break
                        is NavStep.Press -> {
                            c.flipper.client.pressKey(step.key)
                            // Ekran değişmeden sıradaki tuşa basılmaz
                            withTimeoutOrNull(1500) { snapshotFlow { shot?.texts.orEmpty() }.first { it != texts } } ?: break
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e.message ?: failure
            }
            status = "HATA: $failure"
        }
    }

    fun choose(t: ScreenText) {
        val texts = shot?.texts.orEmpty()
        val button = t.buttonKey
        when {
            button != null -> send(button)
            FlipperScreenReader.isHeader(t) || FlipperScreenReader.selected(texts) == null -> send(FlipperRpc.InputKey.OK)
            else -> goTo(t)
        }
    }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up -> send(FlipperRpc.InputKey.UP)
            DeckKey.Down -> send(FlipperRpc.InputKey.DOWN)
            DeckKey.Left -> send(FlipperRpc.InputKey.LEFT)
            DeckKey.Right -> send(FlipperRpc.InputKey.RIGHT)
            DeckKey.Ok, DeckKey.Enter -> send(FlipperRpc.InputKey.OK)
            DeckKey.Backspace -> send(FlipperRpc.InputKey.BACK)
            DeckKey.Esc -> if (ready) send(FlipperRpc.InputKey.BACK) else deck.back()
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        ScreenHeader("FLIPPER EKRANI", if (ready) "CANLI" else "BAĞLI DEĞİL")
        if (!ready) {
            Notice("BAĞLI DEĞİL - Flipper Zero Bekleniyor\nFlipper yöneticisinden bağlanın", Cd.Amber)
        } else {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.aspectRatio(2f, matchHeightConstraintsFirst = true)
                    .background(Color(0xFF0A0600), RoundedCornerShape(4.dp))
                    .border(1.dp, Cd.Amber.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                    .padding(2.dp)
                    // Dokunmatik ekran: satıra dokun = o satırı aç, boş yere = OK, basılı tut = uzun OK, kaydır = yön
                    .pointerInput(ready) {
                        detectTapGestures(
                            onTap = { at ->
                                val hit = textAt(shot?.texts.orEmpty(), at.x * 128f / size.width, at.y * 64f / size.height)
                                if (hit != null) choose(hit) else send(FlipperRpc.InputKey.OK)
                            },
                            onLongPress = { send(FlipperRpc.InputKey.OK, forceLong = true) },
                        )
                    }
                    .pointerInput(ready) {
                        var total = Offset.Zero
                        detectDragGestures(
                            onDragStart = { total = Offset.Zero },
                            onDragEnd = { swipeKey(total.x, total.y, 24.dp.toPx())?.let { send(it) } },
                        ) { change, amount ->
                            change.consume()
                            total += amount
                        }
                    },
            ) {
                val current = shot
                if (current != null) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawIntoCanvas {
                            drawImage(
                                current.image, IntOffset.Zero, IntSize(128, 64),
                                IntOffset.Zero, IntSize(size.width.toInt(), size.height.toInt()),
                                filterQuality = FilterQuality.None,
                            )
                            drawTurkishOverlay(it.nativeCanvas, size.width, current.pixels, current.texts)
                        }
                    }
                } else {
                    Text(
                        streamNote ?: "Görüntü bekleniyor…",
                        style = hudText(10, Cd.Amber, mono = true),
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = 12.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            }
            }
            // Ekrandaki satırların büyük Türkçe düğmeleri
            val items = shot?.texts.orEmpty().filter { !FlipperScreenReader.isHeader(it) }
            if (turkish) {
                val chosen = FlipperScreenReader.selected(items)
                // Yükseklik sabit: düğme yokken de ekran zıplamaz, dokunma noktaları kaymaz
                Row(Modifier.fillMaxWidth().height(32.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (t in items) {
                        val mark = when (t.buttonKey) {
                            FlipperRpc.InputKey.LEFT -> "◀ "
                            FlipperRpc.InputKey.RIGHT -> "▶ "
                            FlipperRpc.InputKey.OK -> "● "
                            else -> ""
                        }
                        ScreenChip(mark + t.turkish, t == chosen) { choose(t) }
                    }
                }
            }
            // Ekran üstü tuşlar (dokunmayla ve D-pad ile aynı işi yapar)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                PadKey("◀", pressed == FlipperRpc.InputKey.LEFT, Modifier.weight(1f)) { send(FlipperRpc.InputKey.LEFT) }
                PadKey("▲", pressed == FlipperRpc.InputKey.UP, Modifier.weight(1f)) { send(FlipperRpc.InputKey.UP) }
                PadKey("▼", pressed == FlipperRpc.InputKey.DOWN, Modifier.weight(1f)) { send(FlipperRpc.InputKey.DOWN) }
                PadKey("▶", pressed == FlipperRpc.InputKey.RIGHT, Modifier.weight(1f)) { send(FlipperRpc.InputKey.RIGHT) }
                PadKey("OK", pressed == FlipperRpc.InputKey.OK, Modifier.weight(1f)) { send(FlipperRpc.InputKey.OK) }
                PadKey("GERİ", pressed == FlipperRpc.InputKey.BACK, Modifier.weight(1f)) { send(FlipperRpc.InputKey.BACK) }
                PadKey("UZUN", longArmed, Modifier.weight(1f)) { longArmed = !longArmed }
                PadKey(if (turkish) "TR" else "EN", turkish, Modifier.weight(1f)) { turkish = !turkish }
            }
        }
        status?.let { MonoLine(it, if (it.startsWith("HATA")) Cd.Red else Cd.Cyan, 9) }
        KeyHint("Satıra dokun=aç · kaydır=yön · basılı tut=uzun OK · ESC=GERİ")
    }
}

/** Kaydırma miktarını Flipper yön tuşuna çevirir; eşikten kısa hareket yok sayılır. */
internal fun swipeKey(dx: Float, dy: Float, threshold: Float): Int? = when {
    maxOf(abs(dx), abs(dy)) < threshold -> null
    abs(dx) > abs(dy) -> if (dx > 0) FlipperRpc.InputKey.RIGHT else FlipperRpc.InputKey.LEFT
    else -> if (dy > 0) FlipperRpc.InputKey.DOWN else FlipperRpc.InputKey.UP
}

@Composable
private fun ScreenChip(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.height(32.dp)
            .background(if (active) Cd.Amber.copy(alpha = 0.35f) else Color(0xFF10161E), RoundedCornerShape(16.dp))
            .border(1.dp, if (active) Cd.Amber else Cd.Cyan.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = hudText(11, if (active) Cd.Amber else Cd.Text, FontWeight.Bold), maxLines = 1)
    }
}

@Composable
private fun PadKey(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Box(
        modifier
            .height(30.dp)
            .background(if (active) Cd.Amber.copy(alpha = 0.35f) else Color(0xFF10161E), RoundedCornerShape(4.dp))
            .border(1.dp, if (active) Cd.Amber else Cd.Cyan.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
            .clickable(src, null) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = hudText(11, if (active) Cd.Amber else Cd.Cyan, FontWeight.Bold, mono = true))
    }
}
