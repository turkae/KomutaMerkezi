package com.komuta.merkezi.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.first
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.komuta.merkezi.audio.Feedback
import com.komuta.merkezi.di.AppContainer
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.domain.Phase
import com.komuta.merkezi.flipper.FlipperStatus
import com.komuta.merkezi.ui.inspect3d.Inspect3DOverlay
import com.komuta.merkezi.ui.inspect3d.CaseOpening3D
import com.komuta.merkezi.ui.inspect3d.DeckTextures
import com.komuta.merkezi.ui.components.cyberdeck.LedMode
import com.komuta.merkezi.ui.components.cyberdeck.LedSpec
import com.komuta.merkezi.ui.components.cyberdeck.LedStrip
import com.komuta.merkezi.ui.components.cyberdeck.PowerButton
import com.komuta.merkezi.ui.components.cyberdeck.LocalGlow
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.R
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin
import kotlinx.coroutines.delay
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.OledScreen
import com.komuta.merkezi.ui.components.cyberdeck.PowerLight
import com.komuta.merkezi.ui.screens.boot.BootContent
import com.komuta.merkezi.ui.screens.boot.ShutdownContent
import com.komuta.merkezi.ui.screens.permissions.PermissionScreen
import com.komuta.merkezi.ui.theme.Cd
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp

private typealias Anim = Animatable<Float, AnimationVector1D>

private suspend fun crtOpen(x: Anim, y: Anim) {
    y.snapTo(0.006f)
    x.animateTo(1f, tween(140))
    y.animateTo(1f, tween(280, easing = FastOutSlowInEasing))
}

private suspend fun crtClose(x: Anim, y: Anim) {
    y.animateTo(0.006f, tween(260, easing = FastOutSlowInEasing))
    x.animateTo(0f, tween(160))
    y.snapTo(0f)
}

private data class ZoomSpec(val scale: Float, val cx: Float, val cy: Float)

@Composable
fun KomutaRoot(container: AppContainer, vm: DeckViewModel) {
    val context = LocalContext.current
    val view = LocalView.current
    val feedback = remember(view) { Feedback(context, view, container.sound, container.settings) }
    val scope = rememberCoroutineScope()

    val phase by vm.phase.collectAsState()
    val stack by vm.stack.collectAsState()
    val keyboardFocus by vm.keyboardFocus.collectAsState()
    val manualZoom by vm.manualZoom.collectAsState()
    val zoomLevel by vm.zoomLevel.collectAsState()
    val brightness by container.settings.brightness.collectAsState()
    val ledGlow by container.settings.ledGlow.collectAsState()
    val scanlines by container.settings.scanlines.collectAsState()
    val ble by container.bleRadar.state.collectAsState()
    val wifi by container.wifi.state.collectAsState()
    val nfc by container.nfc.state.collectAsState()
    val flipper by container.flipper.connection.collectAsState()

    val lightMode by container.settings.lightMode.collectAsState()
    val kbLevel by container.settings.kbLevel.collectAsState()
    val caseAnim = remember { CaseAnim(initiallyOpen = phase != Phase.Locked) }
    var ctlOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    val appContext = androidx.compose.ui.platform.LocalContext.current
    val deckImage = androidx.compose.ui.graphics.ImageBitmap.imageResource(R.drawable.art_deck)
    // alt kumanda paneli: kapak açılırken kapalı, açıldıktan sonra tarama efektiyle devreye girer
    val panel = remember { Animatable(if (phase == Phase.Locked || phase == Phase.Unlocking) 0f else 1f) }
    // 3B doku önbelleğini arka planda hazırla (kapak animasyonu takılmasın)
    LaunchedEffect(Unit) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { DeckTextures.get(appContext) } } }
    // klavye ışık motoru
    val litUpTo = remember { Animatable(if (phase == Phase.Running) 2f else -0.3f) }
    val darkFrom = remember { Animatable(-1f) }
    val ember = remember { Animatable(0f) }
    val kbFade = remember { Animatable(1f) }

    val cx = remember { Animatable(0f) }
    val cy = remember { Animatable(0f) }
    val sx = remember { Animatable(0f) }
    val sy = remember { Animatable(0f) }

    LaunchedEffect(phase) {
        when (phase) {
            Phase.Standby, Phase.Locked, Phase.Unlocking, Phase.Locking -> { cx.snapTo(0f); cy.snapTo(0f); sx.snapTo(0f); sy.snapTo(0f) }
            Phase.Booting -> if (cx.value < 1f) crtOpen(cx, cy)
            Phase.Permissions, Phase.Running -> {
                if (cx.value < 1f) crtOpen(cx, cy)
                if (sx.value < 1f) crtOpen(sx, sy)
            }
            Phase.ShuttingDown -> {}
        }
    }

    // Kasa olayları: ses + titreşim + kırmızı alarm
    LaunchedEffect(Unit) {
        vm.caseEvents.collect { e ->
            when (e) {
                is CaseEvent.Accept -> if (e.biometric) feedback.bioOk() else feedback.confirm()
                is CaseEvent.Reject -> {
                    feedback.lockError(e.biometric)
                    scope.launch {
                        repeat(3) {
                            caseAnim.alarm.animateTo(1f, tween(80))
                            caseAnim.alarm.animateTo(0.1f, tween(130))
                        }
                        caseAnim.alarm.animateTo(0f, tween(250))
                    }
                }
                CaseEvent.Key -> {}
            }
        }
    }

    LaunchedEffect(phase) {
        when (phase) {
            Phase.Locked, Phase.Unlocking -> panel.snapTo(0f)
            Phase.Locking -> panel.animateTo(0f, tween(300))
            else -> if (panel.value < 1f) {
                snapshotFlow { caseAnim.lid.value }.first { it >= 0.995f }
                delay(200)
                feedback.relay()
                panel.animateTo(1f, tween(1000, easing = FastOutSlowInEasing))
            }
        }
    }

    // Kilit açma / kapama / ışık sekansları
    LaunchedEffect(phase) {
        when (phase) {
            Phase.Locked -> {
                caseAnim.lid.snapTo(0f); caseAnim.latch.snapTo(0f); caseAnim.pulse.snapTo(0f)
                litUpTo.snapTo(-0.3f); darkFrom.snapTo(-1f); ember.snapTo(0f); kbFade.snapTo(1f)
            }
            Phase.Unlocking -> {
                caseAnim.pulse.animateTo(1f, tween(450))            // amblem + parmak izi halkası cyan
                feedback.latchOpen()                                  // mandallar "klank"
                caseAnim.latch.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
                delay(180)
                feedback.caseOpen()
                coroutineScope {
                    launch { caseAnim.lid.animateTo(1f, tween(1350, easing = FastOutSlowInEasing)) }
                    launch { delay(500); caseAnim.pulse.animateTo(0f, tween(900)) }
                }
                vm.unlockFinished()
            }
            Phase.Standby -> {
                if (litUpTo.value > 0f) {
                    kbFade.animateTo(0f, tween(1200))                 // kor gibi sönme
                }
                litUpTo.snapTo(-0.3f); ember.snapTo(0f); darkFrom.snapTo(-1f); kbFade.snapTo(1f)
            }
            Phase.Booting -> {
                ember.snapTo(0f); darkFrom.snapTo(-1f); kbFade.snapTo(1f)
                litUpTo.snapTo(-0.1f)
                litUpTo.animateTo(1.3f, tween(1300, easing = LinearEasing)) // soldan sağa ışık dalgası
                litUpTo.snapTo(2f)
            }
            Phase.Permissions, Phase.Running -> {
                if (litUpTo.value < 1.9f) litUpTo.snapTo(2f)
                ember.snapTo(0f)
            }
            Phase.ShuttingDown -> ember.animateTo(1f, tween(900))
            Phase.Locking -> {
                darkFrom.snapTo(-0.1f)
                darkFrom.animateTo(1.25f, tween(950, easing = LinearEasing)) // ışıklar sırayla söner
                delay(150)
                feedback.caseClose()
                caseAnim.lid.animateTo(0f, tween(1150, easing = FastOutSlowInEasing))
                feedback.latchClose()                                 // mandallar kilitlenir
                caseAnim.latch.animateTo(0f, tween(260))
                delay(300)
                litUpTo.snapTo(-0.3f); ember.snapTo(0f); darkFrom.snapTo(-1f); kbFade.snapTo(1f)
                vm.lockFinished()
            }
        }
    }

    val on = phase != Phase.Standby && phase != Phase.Locked && phase != Phase.Unlocking && phase != Phase.Locking
    val glow = if (on) ledGlow / 100f else 0.06f
    val current = stack.last()
    val flipperReady = flipper.status == FlipperStatus.READY
    val flipperBusy = flipper.status == FlipperStatus.BONDING || flipper.status == FlipperStatus.CONNECTING || flipper.status == FlipperStatus.DISCOVERING
    val flipperError = flipper.status == FlipperStatus.ERROR
    val names = listOf("BLE", "NFC", "WIFI", "FLP", "PWR")
    val deckStats by vm.stats.collectAsState()
    var radios by remember { mutableStateOf(container.capabilities.snapshot()) }
    LaunchedEffect(on) { while (on) { radios = container.capabilities.snapshot(); delay(2500) } }
    val leds = if (!on) {
        // bekleme / kilitli: kasa kenarında sönük kırmızı LED'ler; güç LED'i yavaş kalp atışı (kapanışta sırayla söner)
        names.mapIndexed { i, n ->
            val dark = phase == Phase.Locking && darkFrom.value > i / 5f
            LedSpec(n, if (dark) LedMode.Off else if (n == "PWR") LedMode.Pulse else LedMode.Dim, Cd.Red)
        }
    } else listOf(
        LedSpec("BLE", when {
            flipperReady -> LedMode.Steady
            ble.scanning -> LedMode.Blink
            radios.bluetoothOn -> LedMode.Dim
            else -> LedMode.Off
        }, Cd.Cyan),
        LedSpec("NFC", when {
            nfc.reading -> LedMode.Fast
            radios.nfcOn -> LedMode.Dim
            else -> LedMode.Off
        }, Cd.Cyan),
        LedSpec("WIFI", when {
            wifi.scanning -> LedMode.Blink
            deckStats?.wifiRssi != null -> LedMode.Steady
            radios.wifiOn -> LedMode.Dim
            else -> LedMode.Off
        }, Cd.Cyan),
        when {
            flipperError -> LedSpec("FLP", LedMode.Fast, Cd.Red)
            flipperReady -> LedSpec("FLP", LedMode.Steady, Cd.Green)
            flipperBusy -> LedSpec("FLP", LedMode.Blink, Cd.Amber)
            else -> LedSpec("FLP", LedMode.Off, Cd.Cyan)
        },
        when {
            flipperError -> LedSpec("PWR", LedMode.Fast, Cd.Red)
            phase == Phase.Running -> LedSpec("PWR", LedMode.Pulse, Cd.Green)
            phase == Phase.Booting || phase == Phase.ShuttingDown -> LedSpec("PWR", LedMode.Blink, Cd.Amber)
            else -> LedSpec("PWR", LedMode.Steady, Cd.Amber)
        },
    )
    val kbLight = KeyboardLight(
        litUpTo = litUpTo.value,
        darkFrom = darkFrom.value,
        ember = ember.value,
        mode = lightMode,
        brightness = (ledGlow / 100f) * kbFade.value,
        rainbow = kbLevel == 4,
    )
    val powerLight = when (phase) {
        Phase.Standby, Phase.Locked, Phase.Unlocking, Phase.Locking -> PowerLight.StandbyBreath
        Phase.Booting, Phase.ShuttingDown -> PowerLight.BootPulse
        else -> PowerLight.OnSteady
    }
    // ---- Zoom -------------------------------------------------------------------------------
    var pinZoom by remember { mutableStateOf(false) }
    LaunchedEffect(phase) { if (phase != Phase.Locked) pinZoom = false }
    var manual by remember { mutableStateOf<ZoomSpec?>(null) }
    LaunchedEffect(zoomLevel, keyboardFocus, phase) { manual = null }
    val baseSpec = when {
        phase == Phase.Locked && pinZoom -> ZoomSpec(2.6f, 560f / ART_W, 1040f / ART_H)
        keyboardFocus -> ZoomSpec(1.65f, 0.5f, 0.43f)
        manualZoom && zoomLevel == 2 -> ZoomSpec(1.9f, 0.5f, 0.26f)
        manualZoom -> ZoomSpec(1.5f, 0.5f, 0.37f)
        else -> ZoomSpec(1f, 0.5f, 0.5f)
    }
    val zoomSpec = manual ?: baseSpec
    val springSpec = if (manual != null) spring<Float>(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)
        else spring<Float>(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow)
    val zoom by animateFloatAsState(zoomSpec.scale, springSpec, label = "zoom")
    val zx by animateFloatAsState(zoomSpec.cx, springSpec, label = "zx")
    val zy by animateFloatAsState(zoomSpec.cy, springSpec, label = "zy")

    val caseState by vm.case.collectAsState()
    val torchState by container.torch.state.collectAsState()
    val torchGlow by animateFloatAsState(if (torchState.lit) 1f else 0f, tween(if (torchState.lit) 50 else 260), label = "torchGlowRoot")

    CompositionLocalProvider(
        LocalFeedback provides feedback,
        LocalContainer provides container,
        LocalDeck provides vm,
        LocalGlow provides glow,
        LocalDeckImage provides deckImage,
    ) {
        val zoomNow by rememberUpdatedState(zoom)
        val zxNow by rememberUpdatedState(zx)
        val zyNow by rememberUpdatedState(zy)
        val canPinch = phase == Phase.Standby || phase == Phase.Booting || phase == Phase.Permissions || phase == Phase.Running
        Box(
            Modifier.fillMaxSize().background(Cd.Obsidian).pointerInput(canPinch) {
                if (!canPinch) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val down = ev.changes.filter { it.pressed }
                        if (down.size >= 2) {
                            val a = down[0]; val b = down[1]
                            val d0 = hypot(a.previousPosition.x - b.previousPosition.x, a.previousPosition.y - b.previousPosition.y)
                            val d1 = hypot(a.position.x - b.position.x, a.position.y - b.position.y)
                            val mx = (a.position.x + b.position.x - a.previousPosition.x - b.previousPosition.x) / 2f
                            val my = (a.position.y + b.position.y - a.previousPosition.y - b.previousPosition.y) / 2f
                            val landP = size.width > size.height
                            val splitP = deckSplit(caseAnim.lid.value)
                            val sEff = size.height / (splitP - TOP_CROP - BOT_CROP)
                            val fP = (size.width / (sEff * ART_W)).coerceIn(1f, STRETCH_MAX)
                            val vw = if (landP) sEff * ART_W * fP else size.width * 1.08f
                            val vh = if (landP) sEff * ART_H else maxOf(size.height.toFloat(), vw * ART_H / ART_W)
                            val cur = manual ?: ZoomSpec(zoomNow, zxNow, zyNow)
                            val ratio = if (d0 > 8f && d1 > 8f) d1 / d0 else 1f
                            val ns = (cur.scale * ratio).coerceIn(1f, 2.8f)
                            manual = if (ns <= 1.02f) ZoomSpec(1f, 0.5f, 0.5f)
                            else ZoomSpec(ns, (cur.cx - mx / (vw * cur.scale)).coerceIn(0.05f, 0.95f), (cur.cy - my / (vh * cur.scale)).coerceIn(0.05f, 0.95f))
                            ev.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (ev.changes.any { it.pressed })
                }
            },
        ) {
            BoxWithConstraints(
                Modifier.fillMaxSize().clipToBounds(),
                contentAlignment = Alignment.Center,
            ) {
                // tam ekran: sahne ekranı boşluksuz doldurur (yanlardan hafif kırpılır, dikeyde esner)
                val ratio = ART_H / ART_W
                // yatay ekran (telefon yan / tablet): solda cihaz (üst bölüm), sağda kumanda paneli; ekranı doldurur
                val land = maxWidth > maxHeight
                val split = deckSplit(caseAnim.lid.value)
                val panelW = minOf(maxWidth * 0.25f, maxHeight * 0.62f)
                val s1 = maxHeight / (split - TOP_CROP - BOT_CROP)
                val winHdp = s1 * (split - TOP_CROP - BOT_CROP)
                val sw = if (land) s1 * ART_W else maxWidth * 1.08f
                val g = StageGeo(sw, if (land) s1 * ART_H else maxOf(maxHeight, sw * ratio))
                // yatay: kumanda paneli açıkken çanta, panelin yanındaki boşluğu bırakacak kadar uzatılır (panel çantayı örtmez);
                // kapalıyken veya kilitliyken çanta tüm genişliği kaplar
                val panelOn = land && caseAnim.lid.value > 0.5f
                val reserveT by animateFloatAsState(if (panelOn && ctlOpen) 1f else 0f, tween(320), label = "ctlReserve")
                val availW = maxWidth - (panelW + 30.dp) * reserveT
                val stretch = if (land) (availW / g.w).coerceIn(0.8f, STRETCH_MAX) else 1f
                val bagW = g.w * stretch
                val bagLeft = (availW - bagW) / 2f
                if (land) LandscapeBackdrop(caseAnim.lid.value, split, bagLeft, bagW, winHdp)
                // dikey: kilit ekranında çanta ekranın tam ortasında durur; kasa açılırken yerine oturur
                val lockT = if (land) 0f else { val x = (caseAnim.lid.value / 0.6f).coerceIn(0f, 1f); 1f - x * x * (3f - 2f * x) }
                val dyCenter = maxHeight * 0.134f * lockT
                if (!land && lockT > 0f) PortraitTopFill(lockT, dyCenter)
                Box(if (land) Modifier.align(Alignment.CenterStart).offset(bagLeft, 0.dp).size(bagW, winHdp).clipToBounds()  else Modifier.fillMaxSize()) {
                Box((if (land) Modifier.align(Alignment.TopCenter).wrapContentSize(Alignment.TopCenter, unbounded = true).size(g.w, g.h).offset(0.dp, -g.y(TOP_CROP)).graphicsLayer { scaleX = stretch } else Modifier.requiredSize(g.w, g.h).align(Alignment.Center).offset(0.dp, dyCenter)).let { if (land) it else it.clipToBounds() }.background(if (land) Color.Transparent else Color.Black)) {
                    Box(
                        Modifier.fillMaxSize().graphicsLayer {
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = zoom
                            scaleY = zoom
                            val vw = size.width
                            val vh = size.height
                            translationX = (vw / 2f - zx * vw * zoom).coerceIn(minOf(vw - vw * zoom, 0f), 0f)
                            val winH = if (land) vh * (split - TOP_CROP - BOT_CROP) / ART_H else vh
                            val tcp = if (land) vh * TOP_CROP / ART_H else 0f
                            val tz = (winH / 2f + tcp - zy * vh * zoom).coerceIn(minOf(winH + tcp - vh * zoom, 0f), 0f)
                            // yatayda sahnenin yalnızca üst 1185 birimi görünür: zoom yokken kaydırma sıfır, yakınlaştıkça hedefe geçer
                            translationY = if (land) tz * ((zoom - 1f) / 0.3f).coerceIn(0f, 1f) else tz
                        },
                    ) {
                        val lid = caseAnim.lid.value

                        // ---- Kasa görselleri: kilitli -> kapak açık -> cihaz (çapraz geçiş) -------------------
                        if (lid < 0.5f) {
                            Image(painterResource(R.drawable.art_locked), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                            // kilit ekranında kumanda tuşları gerekmez: resimdeki alt panel sade bir obsidyen zeminle kapatılır (dikey görünüm)
                            if (!land) Canvas(Modifier.rect(g, 0f, 1340f, ART_W, ART_H)) {
                                drawRect(Brush.verticalGradient(listOf(Color(0xFF0E1218), Color(0xFF080B0F))))
                                var x = -size.height
                                while (x < size.width) {
                                    drawLine(Color.White.copy(alpha = 0.025f), Offset(x, size.height), Offset(x + size.height, 0f), 1.3f)
                                    x += 9.dp.toPx()
                                }
                                drawRect(Cd.Amber.copy(alpha = 0.18f), Offset.Zero, Size(size.width, 1.5f))
                            }
                        }
                        if (lid < 0.999f) {
                            Image(
                                painterResource(R.drawable.art_open), null,
                                Modifier.fillMaxSize().graphicsLayer { alpha = if (lid < 0.5f) lid * 2f else 1f },
                                contentScale = ContentScale.FillBounds,
                            )
                            // kapak aralığından sızan amber/cyan ışık
                            Canvas(Modifier.fillMaxSize()) {
                                val k = sin(lid * PI.toFloat()).coerceAtLeast(0f)
                                if (k > 0f) {
                                    val s = size.width / ART_W
                                    val sy = size.height / ART_H
                                    drawRect(
                                        Brush.horizontalGradient(listOf(Color.Transparent, Cd.Amber.copy(alpha = 0.7f * k), Cd.Cyan.copy(alpha = 0.7f * k), Color.Transparent), 80f * s, 1045f * s),
                                        Offset(0f, 700f * sy), Size(size.width, 150f * sy), blendMode = BlendMode.Plus,
                                    )
                                }
                            }
                        }

                        // ---- Cihaz (standby / çalışıyor) ----------------------------------------------------
                        if (lid > 0.5f) {
                            val deckAlpha = if (lid >= 1f) 1f else ((lid - 0.5f) * 2f).coerceIn(0f, 1f)
                            Box(
                                Modifier.fillMaxSize().graphicsLayer {
                                    alpha = deckAlpha
                                    compositingStrategy = CompositingStrategy.Offscreen
                                },
                            ) {
                                Image(painterResource(R.drawable.art_deck), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)

                                // üç OLED ekran (gerçek içerik)
                                OledScreen(Modifier.rect(g, 62.5f, 208.3f, 192.7f, 639.8f).quadWarp(0f, 0.0202f, 1f, 0.9537f), 140.dp, Cd.Amber, brightness, scanlines, sx.value, sy.value) { LeftShortcutPanel() }
                                OledScreen(Modifier.rect(g, 268f, 218f, 857f, 602f), 320.dp, Cd.Cyan, brightness, scanlines, cx.value, cy.value) {
                                    when (phase) {
                                        Phase.Booting -> BootContent(onFinished = { vm.finishBoot() })
                                        Phase.ShuttingDown -> ShutdownContent(
                                            onShutdownWork = { vm.releaseHardware() },
                                            onFinished = {
                                                scope.launch {
                                                    coroutineScope {
                                                        launch { crtClose(cx, cy) }
                                                        launch { crtClose(sx, sy) }
                                                    }
                                                    vm.enterStandby()
                                                }
                                            },
                                        )
                                        Phase.Running -> CenterRouter(current)
                                        else -> Box(Modifier.fillMaxSize().background(Color.Black))
                                    }
                                }
                                OledScreen(Modifier.rect(g, 930.6f, 208.3f, 1064.2f, 639f).quadWarp(0.0202f, 0f, 0.9514f, 1f), 140.dp, Cd.Amber, brightness, scanlines, sx.value, sy.value) { RightShortcutPanel() }

                                // gövdeye gömülü beyaz fener LED'i (gerçek flaşla senkron)
                                TorchLamp(g, torchGlow)

                                // klavye ışıkları + gerçek tuş bölgeleri
                                KeyboardLightOverlay(Modifier.rect(g, 207f, 811f, 887f, 1014f), kbLight)
                                ArtControls(g, phase == Phase.Running) { "" }
                                ArtKeyboard(g, kbLight) { vm.press(it) }

                                // mikro durum LED'leri
                                LedStrip(leds, glow.coerceAtLeast(0.7f), Modifier.rect(g, 450f, 693f, 690f, 722f))

                                // güç tuşu (referanstaki tuşun üstünde canlı ışık)
                                PowerButton(powerLight, glow, Modifier.disc(g, 918f, 748f, 38f)) { vm.powerPressed() }

                                if (!land) PanelOverlays(g, phase, current, panel.value, vm, feedback)
                            }
                        }

                        // ---- Kapak açılış/kapanış: gerçek menteşe hareketi (3B) ------------------------------
                        if (lid > 0.002f && lid < 0.998f) {
                            CaseOpening3D(lid, caseAnim.latch.value, Modifier.fillMaxSize())
                        }

                        // ---- Kilit katmanı (kapalı kasa) ---------------------------------------------------
                        if (lid < 0.5f) {
                            Box(
                                Modifier.fillMaxSize().graphicsLayer {
                                    alpha = (1f - lid * 2f).coerceIn(0f, 1f)
                                    compositingStrategy = CompositingStrategy.Offscreen
                                },
                            ) {
                                LockedOverlay(
                                    g, caseState, caseAnim, pinZoom, { pinZoom = it },
                                    onFingerprint = { vm.caseFingerprint() },
                                    onDigit = { vm.caseDigit(it) },
                                    onBackspace = { vm.caseBackspace() },
                                    onEnter = { vm.caseEnter() },
                                )
                            }
                        }
                    }
                }
                }
                if (land) FloatingControls(panelW, caseAnim.lid.value, ctlOpen, { ctlOpen = it }, phase, current, panel.value, vm, feedback, deckImage, Modifier.fillMaxSize())
            }
            if (phase == Phase.Running && current != DeckScreen.Inspect && zoom > 1.08f && LocalConfiguration.current.screenWidthDp <= LocalConfiguration.current.screenHeightDp) {
                ZoomControlBar(
                    Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = ((zoom - 1.08f) / 0.25f).coerceIn(0f, 1f) },
                    onKey = { k ->
                        when (k) {
                            DeckKey.Back -> { val atRoot = vm.stack.value.size <= 1; vm.backFromZoom(); if (atRoot) { manual = null; vm.resetZoom() } }
                            DeckKey.Home -> { vm.home(); manual = null; vm.resetZoom() }
                            else -> vm.press(k)
                        }
                    },
                    onZoomIn = { val c = manual ?: ZoomSpec(zoom, zx, zy); manual = c.copy(scale = (c.scale * 1.25f).coerceIn(1f, 2.8f)) },
                    onZoomOut = {
                        val c = manual ?: ZoomSpec(zoom, zx, zy)
                        val ns = c.scale / 1.25f
                        manual = if (ns <= 1.05f) null.also { vm.resetZoom() } else c.copy(scale = ns)
                    },
                    onReset = { manual = null; vm.resetZoom() },
                )
            }
            if (phase == Phase.Running && current == DeckScreen.Inspect) Inspect3DOverlay()
            if (phase == Phase.Permissions) PermissionScreen(vm)
        }
    }
}

/**
 * Yan ekranlar resimde yatık (yamuk) durur. İçerik ve çerçevesi, aynı yamuğa dikey dilimlerle oturtulur:
 * her dilim kendi yüksekliğine ölçeklenir; böylece üst ve alt kenar ekranın eğimini birebir izler.
 * Parametreler: sol-üst, sağ-üst, sol-alt, sağ-alt köşelerin dikey konumu (kutu yüksekliğinin oranı).
 */
@Composable
private fun Modifier.quadWarp(tl: Float, tr: Float, bl: Float, br: Float): Modifier {
    val layer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    return this.drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        val n = 48
        val sw = size.width / n
        for (i in 0 until n) {
            val u = (i + 0.5f) / n
            val top = (tl + (tr - tl) * u) * size.height
            val bot = (bl + (br - bl) * u) * size.height
            val sy = (bot - top) / size.height
            val x0 = i * sw
            clipRect(x0, 0f, minOf(size.width, x0 + sw + 0.9f), size.height) {
                withTransform({
                    translate(0f, top)
                    scale(1f, sy, Offset.Zero)
                }) { drawLayer(layer) }
            }
        }
    }
}

/** Alt kumanda paneli: D-Pad, HOME, KİLİTLE, GERİ, CİHAZI İNCELE ve açılışta panel kapağı. Dikeyde ART_H uzayında, g'ye göre yerleşir. */
@Composable
private fun PanelOverlays(g: StageGeo, phase: Phase, current: DeckScreen, panelProgress: Float, vm: DeckViewModel, feedback: Feedback) {
                                ArtDPad(g) { vm.press(it) }
                                ArtHit(Modifier.disc(g, 692f, 1452f, 80f), round = true) { vm.press(DeckKey.Home) }
                                ArtHit(Modifier.disc(g, 912f, 1452f, 80f), round = true) { vm.lockCase() }
                                ArtBackButton(g) { vm.press(DeckKey.Back) }
                                // CİHAZI İNCELE: sistem kapalıyken sönük
                                if (phase != Phase.Running) {
                                    Box(Modifier.rect(g, 372f, 1755f, 755f, 1883f).background(Color(0xCC07090D), RoundedCornerShape(6.dp)))
                                } else if (current == DeckScreen.Inspect) {
                                    Canvas(Modifier.rect(g, 372f, 1755f, 755f, 1883f)) { drawRect(Cd.Amber.copy(alpha = 0.35f), blendMode = BlendMode.Plus) }
                                }
                                ArtHit(Modifier.rect(g, 372f, 1755f, 755f, 1883f), round = false) {
                                    if (phase == Phase.Running) vm.toggleInspect() else feedback.reject()
                                }

                                // kumanda paneli: kapak açılana kadar kapalı, sonra yukarıdan aşağı tarama ile devreye girer
                                if (panelProgress < 0.999f) {
                                    Canvas(Modifier.rect(g, 0f, 1185f, 1125f, 2000f)) {
                                        val y = size.height * panelProgress
                                        drawRect(Color(0xFF080B10), Offset(0f, y), Size(size.width, size.height - y))
                                        val lineH = size.height * 0.05f
                                        drawRect(
                                            Brush.verticalGradient(listOf(Color.Transparent, Cd.Cyan.copy(alpha = 0.85f), Cd.Amber.copy(alpha = 0.55f), Color.Transparent), y - lineH, y + lineH * 0.2f),
                                            Offset(0f, y - lineH), Size(size.width, lineH * 1.2f), blendMode = BlendMode.Plus,
                                        )
                                    }
                                    Box(Modifier.rect(g, 0f, 1185f, 1125f, 2000f).pointerInput(Unit) { detectTapGestures { } })
                                }
}

/** Yatay görünümde sağdaki panel arka planı: aynı üç resmin alt kısmı (kasa kilitli / kapak açık / cihaz). */
@Composable
private fun PanelBackdrop(lid: Float, modifier: Modifier) {
    val locked = androidx.compose.ui.graphics.ImageBitmap.imageResource(R.drawable.art_locked)
    val open = androidx.compose.ui.graphics.ImageBitmap.imageResource(R.drawable.art_open)
    val deck = androidx.compose.ui.graphics.ImageBitmap.imageResource(R.drawable.art_deck)
    Canvas(modifier) {
        val dst = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt())
        fun draw(img: androidx.compose.ui.graphics.ImageBitmap, split: Float, a: Float) {
            val y0 = (img.height * split / ART_H).toInt()
            drawImage(
                img, androidx.compose.ui.unit.IntOffset(0, y0), androidx.compose.ui.unit.IntSize(img.width, img.height - y0),
                androidx.compose.ui.unit.IntOffset.Zero, dst, alpha = a, filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
            )
        }
        if (lid < 0.5f) draw(locked, SPLIT_CASE, 1f)
        if (lid < 0.999f) draw(open, SPLIT_CASE, if (lid < 0.5f) lid * 2f else 1f)
        if (lid > 0.5f) draw(deck, SPLIT_DECK, if (lid >= 1f) 1f else ((lid - 0.5f) * 2f).coerceIn(0f, 1f))
    }
}

/** Yatayda cihaz/kumanda bölme çizgisi (referans uzayı): kapalı/aralık kasada 1351, açık cihazda 1190. */
private const val SPLIT_CASE = 1351f
private const val SPLIT_DECK = 1190f

private fun deckSplit(lid: Float): Float {
    val t = ((lid - 0.3f) / 0.4f).coerceIn(0f, 1f)
    val sm = t * t * (3f - 2f * t)
    return SPLIT_CASE + (SPLIT_DECK - SPLIT_CASE) * sm
}

/** Yatayda cihazın üstündeki boş arka plan payı (referans uzayı); kırpılarak çanta daha büyük gösterilir. */
private const val TOP_CROP = 150f
private const val BOT_CROP = 25f
private const val BAG_MAX = 0.96f
/** Yatayda çanta yatay uzatma üst sınırı (orantı bozulmasın diye); kalan boşluk kenar uzatmasıyla dolar. */
private const val STRETCH_MAX = 2.1f
private const val PANEL_FRAC = 0.28f

/** Yatayda çantanın üzerinde yüzen, açılıp kapanabilen kompakt kumanda paneli (sağ alt). Kilitliyken görünmez. */
@Composable
private fun FloatingControls(
    panelW: androidx.compose.ui.unit.Dp, lid: Float, open: Boolean, onOpen: (Boolean) -> Unit, phase: Phase, current: DeckScreen, panelProgress: Float,
    vm: DeckViewModel, feedback: Feedback, deckImage: androidx.compose.ui.graphics.ImageBitmap, modifier: Modifier,
) {
    if (lid <= 0.5f) return
    val t by animateFloatAsState(if (open) 1f else 0f, tween(260), label = "ctlOpen")
    val vis = ((lid - 0.5f) * 2f).coerceIn(0f, 1f)
    val panelH = ART_H - SPLIT_DECK
    val g2 = StageGeo(panelW, panelW * (ART_H / ART_W))
    val shape = RoundedCornerShape(14.dp)
    Box(modifier) {
        if (t > 0.01f) Box(
            Modifier
                .align(Alignment.CenterEnd).padding(end = 14.dp)
                .size(panelW, g2.y(panelH))
                .graphicsLayer {
                    alpha = 0.93f * vis * t
                    scaleX = 0.85f + 0.15f * t; scaleY = 0.85f + 0.15f * t
                    transformOrigin = TransformOrigin(1f, 1f)
                }
                .shadow(14.dp, shape)
                .clip(shape)
                .border(1.dp, Cd.Amber.copy(alpha = 0.40f), shape),
        ) {
            PanelBackdrop(1f, Modifier.fillMaxSize())
            Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).size(g2.w, g2.h).offset(0.dp, -g2.y(SPLIT_DECK))) {
                CompositionLocalProvider(LocalDeckImage provides deckImage) { PanelOverlays(g2, phase, current, panelProgress, vm, feedback) }
            }
            // kapatma tutamacı (sağ üst)
            Box(
                Modifier.align(Alignment.TopEnd).padding(5.dp).size(26.dp)
                    .background(Color(0xCC070B10), CircleShape).border(1.dp, Cd.Amber.copy(alpha = 0.6f), CircleShape)
                    .pointerInput(Unit) { detectTapGestures { feedback.button(); onOpen(false) } },
                contentAlignment = Alignment.Center,
            ) { Text("▾", color = Cd.Amber, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
        }
        if (t < 0.99f) Box(
            Modifier
                .align(Alignment.BottomEnd).padding(14.dp)
                .graphicsLayer { alpha = vis * (1f - t) }
                .shadow(8.dp, RoundedCornerShape(22.dp))
                .background(Color(0xE60B1016), RoundedCornerShape(22.dp))
                .border(1.dp, Cd.Amber.copy(alpha = 0.55f), RoundedCornerShape(22.dp))
                .pointerInput(Unit) { detectTapGestures { feedback.button(); onOpen(true) } }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) { Text("▣ KUMANDA", color = Cd.Amber, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = com.komuta.merkezi.ui.theme.Mono) }
    }
}

/**
 * Yatayda çantanın iki yanı siyah kalmasın diye: resmin kenar sütunları (arka plan gradyanı) boşluğa uzatılır.
 * Böylece çanta ekran yüksekliğine sığarken zemin kesintisiz ekranı doldurur.
 */
@Composable
private fun LandscapeBackdrop(lid: Float, split: Float, bagLeft: androidx.compose.ui.unit.Dp, bagW: androidx.compose.ui.unit.Dp, winH: androidx.compose.ui.unit.Dp) {
    val locked = androidx.compose.ui.graphics.ImageBitmap.imageResource(R.drawable.art_locked)
    val open = androidx.compose.ui.graphics.ImageBitmap.imageResource(R.drawable.art_open)
    val deck = androidx.compose.ui.graphics.ImageBitmap.imageResource(R.drawable.art_deck)
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Color(0xFF0C1015))
        val top = ((size.height - winH.toPx()) / 2f)
        val wh = winH.toPx()
        val l = bagLeft.toPx(); val r = l + bagW.toPx()
        fun strip(img: androidx.compose.ui.graphics.ImageBitmap, a: Float) {
            val y0 = (img.height * TOP_CROP / ART_H).toInt()
            val y1 = (img.height * (split - BOT_CROP) / ART_H).toInt()
            val sw = 6
            val sh = androidx.compose.ui.unit.IntSize(sw, y1 - y0)
            if (l > 1f) drawImage(img, androidx.compose.ui.unit.IntOffset(0, y0), sh, androidx.compose.ui.unit.IntOffset(0, top.toInt()), androidx.compose.ui.unit.IntSize(l.toInt() + 1, wh.toInt()), alpha = a)
            if (r < size.width - 1f) drawImage(img, androidx.compose.ui.unit.IntOffset(img.width - sw, y0), sh, androidx.compose.ui.unit.IntOffset(r.toInt(), top.toInt()), androidx.compose.ui.unit.IntSize((size.width - r).toInt() + 1, wh.toInt()), alpha = a)
        }
        if (lid < 0.5f) strip(locked, 1f)
        if (lid < 0.999f) strip(open, if (lid < 0.5f) lid * 2f else 1f)
        if (lid > 0.5f) strip(deck, if (lid >= 1f) 1f else ((lid - 0.5f) * 2f).coerceIn(0f, 1f))
    }
}

/** Dikey kilit ekranında çanta aşağı ortalandığında üstte açılan şeridi resmin üst satırlarıyla doldurur. */
@Composable
private fun PortraitTopFill(lockT: Float, dy: androidx.compose.ui.unit.Dp) {
    val locked = androidx.compose.ui.graphics.ImageBitmap.imageResource(R.drawable.art_locked)
    Canvas(Modifier.fillMaxSize()) {
        val h = dy.toPx() + 2f
        drawRect(Color(0xFF0E1218), Offset.Zero, Size(size.width, h))
        drawImage(
            locked, androidx.compose.ui.unit.IntOffset(0, 0), androidx.compose.ui.unit.IntSize(locked.width, 6),
            androidx.compose.ui.unit.IntOffset.Zero, androidx.compose.ui.unit.IntSize(size.width.toInt(), h.toInt()), alpha = lockT.coerceIn(0f, 1f),
        )
    }
}
