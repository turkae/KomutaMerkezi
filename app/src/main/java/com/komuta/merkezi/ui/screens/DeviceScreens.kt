package com.komuta.merkezi.ui.screens

import com.komuta.merkezi.ui.components.cyberdeck.motionFloat
import com.komuta.merkezi.flipper.FlipperStatus
import com.komuta.merkezi.data.hardware.FlipperIrSender
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.data.hardware.IrPreset
import com.komuta.merkezi.data.hardware.TorchMode
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.ui.components.cyberdeck.BarMeter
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
import com.komuta.merkezi.ui.theme.hudText

/** Gerçek kamera flaşı: AÇIK / STROBE / SOS. Gerçekçi el feneri çizimi + açma/kapama düğmesi. */
@Composable
fun TorchScreen() {
    val c = LocalContainer.current
    val feedback = LocalFeedback.current
    val state by c.torch.state.collectAsState()
    val modes = TorchMode.entries
    var selected by remember { mutableIntStateOf(modes.indexOf(state.mode).coerceAtLeast(0)) }

    fun activate(i: Int) {
        selected = i
        c.torch.apply(modes[i])
    }
    fun toggle() {
        if (!state.available) { feedback.reject(); return }
        feedback.toggle()
        activate(if (state.mode == TorchMode.OFF) modes.indexOf(TorchMode.ON) else 0)
    }
    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, modes.size)
            DeckKey.Ok, DeckKey.Enter -> activate(selected)
            is DeckKey.Text -> if (key.value == " ") toggle()
            else -> {}
        }
    }
    Row(Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Flashlight(state.lit, state.available, Modifier.weight(0.9f).fillMaxSize()) { toggle() }
        Column(Modifier.weight(1.1f).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            ScreenHeader("FENER", if (state.lit) "IŞIK AÇIK" else "KAPALI")
            if (!state.available) Notice("Bu cihazda kamera flaşı bulunamadı", Cd.Red)
            state.message?.let { Notice(it, Cd.Amber) }
            MenuList(
                modes.map { MenuEntry(it.label + if (it == state.mode) "  ●" else "", enabled = state.available) },
                selected, Modifier.weight(1f), { selected = it }, ::activate,
            )
            KeyHint("↑↓ seç · OK uygula · BOŞLUK aç/kapa")
        }
    }
}

/** Metal gövdeli el feneri: düğmeye basınca lens parlar, ışık huzmesi ve toz parçacıkları belirir. */
@Composable
private fun Flashlight(lit: Boolean, available: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val glow by androidx.compose.animation.core.animateFloatAsState(
        if (lit) 1f else 0f, androidx.compose.animation.core.tween(if (lit) 90 else 260), label = "torchGlow",
    )
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "torchDust")
    val phase by t.motionFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(5000, easing = androidx.compose.animation.core.LinearEasing)), label = "p", still = 0f)
    Box(modifier.border(1.dp, Cd.Amber.copy(alpha = 0.35f)).background(Color(0xFF05080C)), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            // ışık huzmesi (yukarı doğru koni)
            if (glow > 0f) {
                val headY = h * 0.30f
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(cx - w * 0.14f, headY)
                    lineTo(cx - w * 0.62f, 0f)
                    lineTo(cx + w * 0.62f, 0f)
                    lineTo(cx + w * 0.14f, headY)
                    close()
                }
                drawPath(
                    path,
                    Brush.verticalGradient(
                        listOf(Color(0x00FFF6D8), Color(0x66FFF3CC).copy(alpha = 0.40f * glow), Color(0xFFFFFFFF).copy(alpha = 0.92f * glow)),
                        startY = 0f, endY = headY,
                    ),
                    blendMode = androidx.compose.ui.graphics.BlendMode.Plus,
                )
                drawCircle(
                    Brush.radialGradient(listOf(Color.White.copy(alpha = 0.85f * glow), Color(0xFFFFE9A8).copy(alpha = 0.35f * glow), Color.Transparent), Offset(cx, headY), w * 0.55f),
                    w * 0.55f, Offset(cx, headY), blendMode = androidx.compose.ui.graphics.BlendMode.Plus,
                )
                // havada süzülen toz
                for (i in 0 until 14) {
                    val f = (phase + i * 0.0713f) % 1f
                    val px = cx + (kotlin.math.sin(i * 12.9898f) * 0.5f) * w * 0.7f * (1f - f * 0.3f)
                    val py = headY * (1f - f)
                    drawCircle(Color.White.copy(alpha = 0.55f * glow * (1f - f)), 1.6f + (i % 3), Offset(px, py))
                }
            }
            // gövde
            val bodyW = w * 0.34f
            val headW = w * 0.52f
            val headTop = h * 0.30f
            val headH = h * 0.14f
            val metal = Brush.horizontalGradient(listOf(Color(0xFF1B1F26), Color(0xFF8C939C), Color(0xFFD7DCE2), Color(0xFF6B727B), Color(0xFF1B1F26)))
            // tutamak
            drawRoundRect(metal, Offset(cx - bodyW / 2, headTop + headH - 2f), Size(bodyW, h * 0.64f - headH), CornerRadius(14f))
            // tırtıklı bantlar
            for (i in 0 until 7) {
                val y = h * 0.58f + i * h * 0.04f
                drawLine(Color.Black.copy(alpha = 0.55f), Offset(cx - bodyW / 2 + 3f, y), Offset(cx + bodyW / 2 - 3f, y), 2f)
            }
            // baş
            drawRoundRect(metal, Offset(cx - headW / 2, headTop), Size(headW, headH), CornerRadius(10f))
            // lens / reflektör
            val lensC = Offset(cx, headTop + 2f)
            drawOval(
                Brush.radialGradient(
                    listOf(Color.White.copy(alpha = 0.25f + 0.75f * glow), Color(0xFFFFE08A).copy(alpha = 0.20f + 0.6f * glow), Color(0xFF2A2F36)),
                    lensC, headW * 0.5f,
                ),
                Offset(cx - headW * 0.42f, headTop - headH * 0.30f), Size(headW * 0.84f, headH * 0.6f),
            )
            drawOval(Color.Black.copy(alpha = 0.5f), Offset(cx - headW * 0.42f, headTop - headH * 0.30f), Size(headW * 0.84f, headH * 0.6f), style = Stroke(2f))
            // düğme yuvası
            val bc = Offset(cx, h * 0.52f)
            drawCircle(Color(0xFF0B0D10), 15f, bc)
            drawCircle(if (available) (if (lit) Cd.Green else Cd.Red).copy(alpha = if (lit) 0.45f + 0.55f * glow else 0.55f) else Cd.TextDim, 10f, bc)
            drawCircle(Color.White.copy(alpha = 0.35f), 10f, bc, style = Stroke(1.5f))
        }
        // düğme dokunuş bölgesi
        Box(
            Modifier.align(Alignment.Center).padding(top = 6.dp).size(46.dp).clickable(remember { MutableInteractionSource() }, null) { onToggle() },
        )
        Text(
            if (lit) "AÇIK" else "KAPALI", style = hudText(9, if (lit) Cd.Green else Cd.TextDim, FontWeight.Bold, mono = true),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp),
        )
    }
}

/** Kızılötesi ekranının hangi görünümle açılacağı (AION menüsündeki ilgili satır). */
enum class IrView {
    /** Hazır Komutlar: tüm liste (favoriler üstte), özel NEC kodu, Toplu TV Kapat, Flipper kumandası. */
    All,

    /** Favoriler: yalnız ★'lı hazır komutlar. */
    Favorites,

    /** Toplu TV Kapat: tam liste, imleç Toplu TV Kapat satırında (OK'a basılana kadar bir şey gönderilmez). */
    FocusSweep,
}

/** Kızılötesi: gerçek ConsumerIrManager (protokolüne göre kodlanır). Verici yoksa Flipper'dan gönderilir. */
@Composable
fun InfraredScreen(view: IrView = IrView.All) {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val ir = c.infrared
    val favorites by c.settings.irFavorites.collectAsState()
    // Favoriler en üstte, sonra geri kalan hazır komutlar (sıra sabit kalsın diye orijinal index saklanır)
    val favOnly = view == IrView.Favorites
    val favFirst = ir.presets.withIndex().sortedByDescending { it.value.name in favorites }
        .let { l -> if (favOnly) l.filter { it.value.name in favorites } else l }
    val presets = favFirst.map { it.value }
    // Favoriler görünümünde yalnız ★'lı komutlar listelenir; özel kod / toplu kapat / Flipper satırları yoktur.
    val customIndex = if (favOnly) -1 else presets.size
    val sweepIndex = if (favOnly) -1 else presets.size + 1
    val openRemoteIndex = if (favOnly) -1 else presets.size + 2
    // Cihaz ağacından favorilenen komutlar yalnız Favoriler sayfasında, hazır favorilerin ardından gelir
    val commandFavorites = if (!favOnly) emptyList() else favorites.filter { it.startsWith(COMMAND_FAVORITE) }.sorted()
        .mapNotNull { com.komuta.merkezi.data.ir.IrDeviceType.parseKey(it.removePrefix(COMMAND_FAVORITE)) }
    val rows = if (favOnly) presets.size + commandFavorites.size else openRemoteIndex + 1
    fun openCommandFavorite(i: Int) { commandFavorites.getOrNull(i - presets.size)?.let { (t, f) -> deck.openIrCommand(t, f) } }
    var selected by remember { mutableIntStateOf(if (view == IrView.FocusSweep) sweepIndex else 0) }
    androidx.compose.runtime.LaunchedEffect(rows) { if (selected >= rows) selected = (rows - 1).coerceAtLeast(0) }
    var field by remember { mutableIntStateOf(0) }
    var addr by remember { mutableStateOf("04") }
    var cmd by remember { mutableStateOf("08") }
    var status by remember { mutableStateOf<String?>(null) }
    var sweepJob by remember { mutableStateOf<Job?>(null) }
    var sweepProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val scope = rememberCoroutineScope()
    // Telefonda verici yoksa ve Flipper bağlıysa komutlar Flipper'dan gönderilir
    val flipper by c.flipper.connection.collectAsState()
    val viaFlipper = !ir.available && flipper.status == FlipperStatus.READY
    val canSend = ir.available || viaFlipper
    val sender = remember { FlipperIrSender(c.flipper.client) }
    var sending by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { sender.close() } }

    fun parse(s: String) = s.toIntOrNull(16) ?: 0
    fun sendViaFlipper(i: Int) {
        if (sending) return
        sending = true
        val buttons = presets + IrPreset("Özel", parse(addr), parse(cmd))
        status = "Flipper'dan gönderiliyor…"
        scope.launch {
            try {
                sender.send(buttons, i)
                status = "GÖNDERİLDİ (Flipper)  ${buttons[i].name}"
                feedback.confirm()
            } catch (e: Exception) {
                status = "HATA: ${e.message}"
                feedback.reject()
            } finally {
                sending = false
            }
        }
    }
    fun send(i: Int) {
        if (viaFlipper) { sendViaFlipper(i); return }
        if (!ir.available) { feedback.reject(); status = "IR vericisi yok"; return }
        val p = if (i < presets.size) presets[i] else IrPreset("Özel", parse(addr), parse(cmd))
        val r = ir.send(p.protocol, p.address, p.command)
        status = if (r.isSuccess) "GÖNDERİLDİ  ${p.protocol} 0x%02X / 0x%02X".format(p.address, p.command) else "HATA: ${r.exceptionOrNull()?.message}"
        if (r.isSuccess) feedback.confirm() else feedback.reject()
    }

    fun toggleFavorite() {
        if (selected < presets.size) {
            c.settings.toggleIrFavorite(presets[selected].name)
            feedback.button()
        }
    }

    /** "Toplu TV Kapat": yaygın marka güç kodlarını ~220ms arayla sırayla gönderir; ESC ile durur. */
    fun startSweep() {
        if (!canSend) { feedback.reject(); status = "IR vericisi yok"; return }
        if (sweepJob?.isActive == true || sending) return
        sweepJob = scope.launch {
            val list = ir.universalPower
            for ((i, p) in list.withIndex()) {
                if (!isActive) break
                sweepProgress = (i + 1) to list.size
                status = "GÖNDERİLİYOR ${i + 1}/${list.size}: ${p.name}"
                if (viaFlipper) {
                    try {
                        sender.send(list, i)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        sweepProgress = null
                        status = "HATA: ${e.message}"
                        feedback.reject()
                        return@launch
                    }
                } else {
                    val r = ir.send(p.protocol, p.address, p.command)
                    if (r.isFailure) {
                        sweepProgress = null
                        status = "HATA: ${r.exceptionOrNull()?.message}"
                        feedback.reject()
                        return@launch
                    }
                }
                delay(220)
            }
            sweepProgress = null
            status = "TOPLU GÜÇ TAMAMLANDI (${list.size} kod)"
            feedback.confirm()
        }
    }
    fun stopSweep() {
        sweepJob?.cancel(); sweepJob = null; sweepProgress = null
        status = "DURDURULDU"
    }

    OnDeckKey { key ->
        if (sweepProgress != null) {
            if (key == DeckKey.Esc) stopSweep()
            return@OnDeckKey
        }
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, rows)
            DeckKey.Left -> if (selected == customIndex && field == 1) field = 0 else deck.back()
            DeckKey.Right -> if (selected == customIndex) field = 1
            DeckKey.Esc -> deck.back()
            DeckKey.Ok, DeckKey.Enter -> when (selected) {
                sweepIndex -> startSweep()
                openRemoteIndex -> deck.navigate(DeckScreen.Remote)
                else -> if (selected in presets.indices || selected == customIndex) { send(selected); deck.setKeyboardFocus(false) }
                else openCommandFavorite(selected)
            }
            DeckKey.Backspace -> if (selected == customIndex) { if (field == 0) addr = addr.dropLast(1) else cmd = cmd.dropLast(1) }
            is DeckKey.Text -> when {
                selected == customIndex -> {
                    val ch = key.value.uppercase().firstOrNull()
                    if (ch != null && (ch in '0'..'9' || ch in 'A'..'F')) {
                        deck.setKeyboardFocus(true)
                        if (field == 0) addr = (addr + ch).takeLast(2) else cmd = (cmd + ch).takeLast(2)
                    }
                }
                key.value == "f" || key.value == "F" -> toggleFavorite()
            }
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader(if (favOnly) "KIZILÖTESİ · FAVORİLER" else if (view == IrView.FocusSweep) "KIZILÖTESİ · TOPLU TV KAPAT" else "KIZILÖTESİ · HAZIR KOMUTLAR", "${if (ir.available) "VERİCİ HAZIR" else if (viaFlipper) "FLIPPER İLE" else "VERİCİ YOK"}  ★${favorites.size}")
        if (viaFlipper) Notice("Telefonda IR vericisi yok: komutlar Flipper Zero'dan gönderilir.", Cd.Cyan)
        else if (!ir.available) Notice("Bu cihazda IR vericisi yok. Flipper Zero'yu bağlayın; komutlar ondan gönderilir.", Cd.Amber)
        if (sweepProgress != null) {
            val (done, total) = sweepProgress!!
            Notice("TOPLU TV KAPAT çalışıyor: $done/$total\nESC ile durdurun", Cd.Cyan)
            BarMeter(done.toFloat() / total, Cd.Cyan, Modifier.fillMaxWidth())
        } else {
            val entries = buildList {
                presets.forEach { add(MenuEntry((if (it.name in favorites) "★ " else "") + it.name, "0x%02X/0x%02X".format(it.address, it.command), canSend)) }
                commandFavorites.forEach { (t, f) -> add(MenuEntry("★ ${t.label} · ${f.label}", "cihaz ağacı")) }
                if (!favOnly) {
                    add(MenuEntry("Özel NEC kodu", "ADRES ${addr.padStart(2, '0')} KOMUT ${cmd.padStart(2, '0')}", canSend))
                    add(MenuEntry("Toplu TV Kapat", "${ir.universalPower.size} kod", canSend))
                    add(MenuEntry("Flipper Kumanda'yı Aç"))
                }
            }
            if (favOnly && presets.isEmpty() && commandFavorites.isEmpty()) Notice("Henüz favori yok. Hazır Komutlar'da bir komutun üzerinde F tuşuna basarak ★ ekleyin.", Cd.Amber)
            MenuList(entries, selected, Modifier.weight(1f), { selected = it }, { i ->
                selected = i
                when (i) {
                    sweepIndex -> startSweep()
                    openRemoteIndex -> deck.navigate(DeckScreen.Remote)
                    else -> if (i in presets.indices || i == customIndex) send(i) else openCommandFavorite(i)
                }
            })
            if (selected == customIndex) {
                Row(Modifier.fillMaxWidth().border(0.8.dp, Cd.Amber).padding(4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Text("ADRES: ${addr.padStart(2, '0')}${if (field == 0) "▌" else ""}", style = hudText(11, if (field == 0) Cd.Amber else Cd.TextDim, mono = true))
                    Text("KOMUT: ${cmd.padStart(2, '0')}${if (field == 1) "▌" else ""}", style = hudText(11, if (field == 1) Cd.Amber else Cd.TextDim, mono = true))
                }
            }
        }
        status?.let { MonoLine(it, if (it.startsWith("HATA") || it.contains("yok")) Cd.Red else Cd.Green, 9) }
        KeyHint(if (sweepProgress != null) "ESC durdur" else "OK gönder · F favori · özel kodda ◀▶ alan · hex tuşları")
    }
}

