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
import androidx.compose.ui.draw.clipToBounds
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
import com.komuta.merkezi.ui.components.cyberdeck.ControlPanel
import com.komuta.merkezi.ui.components.cyberdeck.DeckChassis
import com.komuta.merkezi.ui.components.cyberdeck.KeyboardLight
import com.komuta.merkezi.ui.components.cyberdeck.LedMode
import com.komuta.merkezi.ui.components.cyberdeck.LedSpec
import kotlinx.coroutines.delay
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.LocalGlow
import com.komuta.merkezi.ui.components.cyberdeck.MechanicalKeyboard
import com.komuta.merkezi.ui.components.cyberdeck.OledScreen
import com.komuta.merkezi.ui.components.cyberdeck.PowerLight
import com.komuta.merkezi.ui.components.cyberdeck.rememberCarbonBrush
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
    val brightness by container.settings.brightness.collectAsState()
    val ledGlow by container.settings.ledGlow.collectAsState()
    val scanlines by container.settings.scanlines.collectAsState()
    val ble by container.bleRadar.state.collectAsState()
    val wifi by container.wifi.state.collectAsState()
    val nfc by container.nfc.state.collectAsState()
    val flipper by container.flipper.connection.collectAsState()

    val lightMode by container.settings.lightMode.collectAsState()
    val caseAnim = remember { CaseAnim(initiallyOpen = phase != Phase.Locked) }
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
                feedback.lidMotor()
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
                feedback.lidMotor()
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
    val zoomSpec = when {
        keyboardFocus || manualZoom -> ZoomSpec(1.72f, 0.5f, 0.655f)
        current == DeckScreen.Inspect -> ZoomSpec(1.55f, 0.5f, 0.30f)
        else -> ZoomSpec(1f, 0.5f, 0.5f)
    }
    val springSpec = spring<Float>(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow)
    val zoom by animateFloatAsState(zoomSpec.scale, springSpec, label = "zoom")
    val zx by animateFloatAsState(zoomSpec.cx, springSpec, label = "zx")
    val zy by animateFloatAsState(zoomSpec.cy, springSpec, label = "zy")

    val flipperReady = flipper.status == FlipperStatus.READY
    val flipperBusy = flipper.status == FlipperStatus.BONDING || flipper.status == FlipperStatus.CONNECTING || flipper.status == FlipperStatus.DISCOVERING
    val flipperError = flipper.status == FlipperStatus.ERROR
    val names = listOf("BLE", "NFC", "WIFI", "FLP", "PWR")
    val leds = if (!on) {
        // bekleme / kilitli: kasa kenarında sönük kırmızı mikro LED'ler (kapanışta sırayla söner)
        names.mapIndexed { i, n ->
            val dark = phase == Phase.Locking && darkFrom.value > i / 5f
            LedSpec(n, if (dark) LedMode.Off else LedMode.Steady, Cd.Red)
        }
    } else listOf(
        LedSpec("BLE", if (flipperReady) LedMode.Steady else if (ble.scanning) LedMode.Blink else LedMode.Off, Cd.Cyan),
        LedSpec("NFC", if (nfc.reading) LedMode.Blink else LedMode.Off, Cd.Cyan),
        LedSpec("WIFI", if (wifi.scanning) LedMode.Blink else LedMode.Off, Cd.Cyan),
        when {
            flipperError -> LedSpec("FLP", LedMode.Fast, Cd.Red)
            flipperReady -> LedSpec("FLP", LedMode.Steady, Cd.Cyan)
            flipperBusy -> LedSpec("FLP", LedMode.Blink, Cd.Cyan)
            else -> LedSpec("FLP", LedMode.Off, Cd.Cyan)
        },
        if (flipperError) LedSpec("PWR", LedMode.Fast, Cd.Red) else LedSpec("PWR", LedMode.Steady, if (phase == Phase.Running) Cd.Green else Cd.Amber),
    )
    val kbLight = KeyboardLight(
        litUpTo = litUpTo.value,
        darkFrom = darkFrom.value,
        ember = ember.value,
        mode = lightMode,
        brightness = (ledGlow / 100f) * kbFade.value,
    )
    val powerLight = when (phase) {
        Phase.Standby, Phase.Locked, Phase.Unlocking, Phase.Locking -> PowerLight.StandbyBreath
        Phase.Booting, Phase.ShuttingDown -> PowerLight.BootPulse
        else -> PowerLight.OnSteady
    }
    val carbon = rememberCarbonBrush()

    CompositionLocalProvider(
        LocalFeedback provides feedback,
        LocalContainer provides container,
        LocalDeck provides vm,
        LocalGlow provides glow,
    ) {
        Box(Modifier.fillMaxSize().background(Cd.Obsidian)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clipToBounds()) {
                    DeckChassis(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                transformOrigin = TransformOrigin(0f, 0f)
                                scaleX = zoom
                                scaleY = zoom
                                val vw = size.width
                                val vh = size.height
                                translationX = (vw / 2f - zx * vw * zoom).coerceIn(vw - vw * zoom, 0f)
                                translationY = (vh / 2f - zy * vh * zoom).coerceIn(vh - vh * zoom, 0f)
                            },
                        leds = leds,
                        glow = glow,
                        powerLight = powerLight,
                        onPower = { vm.powerPressed() },
                        left = {
                            OledScreen(Modifier.fillMaxSize(), 140.dp, Cd.Amber, brightness, scanlines, sx.value, sy.value) { LeftShortcutPanel() }
                        },
                        center = {
                            OledScreen(Modifier.fillMaxSize(), 320.dp, Cd.Cyan, brightness, scanlines, cx.value, cy.value) {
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
                        },
                        right = {
                            OledScreen(Modifier.fillMaxSize(), 140.dp, Cd.Amber, brightness, scanlines, sx.value, sy.value) { RightShortcutPanel() }
                        },
                        keyboard = {
                            MechanicalKeyboard(Modifier.fillMaxSize(), glow, kbLight) { vm.press(it) }
                        },
                    )
                    if (phase == Phase.Locked || phase == Phase.Unlocking || phase == Phase.Locking) {
                        CaseLayer(vm, caseAnim, feedbackFingerprint = { vm.caseFingerprint() })
                    }
                }
                ControlPanel(
                    modifier = Modifier.weight(1f),
                    glow = glow,
                    inspectActive = current == DeckScreen.Inspect,
                    onKey = { vm.press(it) },
                    onInspect = { if (phase == Phase.Running) vm.toggleInspect() else feedback.reject() },
                    onLock = { vm.lockCase() },
                )
            }
            if (phase == Phase.Permissions) PermissionScreen(vm)
        }
    }
}
