package com.komuta.merkezi.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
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

    val cx = remember { Animatable(0f) }
    val cy = remember { Animatable(0f) }
    val sx = remember { Animatable(0f) }
    val sy = remember { Animatable(0f) }

    LaunchedEffect(phase) {
        when (phase) {
            Phase.Standby -> { cx.snapTo(0f); cy.snapTo(0f); sx.snapTo(0f); sy.snapTo(0f) }
            Phase.Booting -> if (cx.value < 1f) crtOpen(cx, cy)
            Phase.Permissions, Phase.Running -> {
                if (cx.value < 1f) crtOpen(cx, cy)
                if (sx.value < 1f) crtOpen(sx, sy)
            }
            Phase.ShuttingDown -> {}
        }
    }

    val on = phase != Phase.Standby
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
    val leds = listOf(
        Triple("BLE", on && (ble.scanning || flipperReady), Cd.Cyan),
        Triple("NFC", on && nfc.reading, Cd.Green),
        Triple("WIFI", on && wifi.scanning, Cd.Cyan),
        Triple("FLP", flipperReady, Cd.Green),
        Triple("PWR", on, Cd.Amber),
    )
    val powerLight = when (phase) {
        Phase.Standby -> PowerLight.StandbyBreath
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
                            MechanicalKeyboard(Modifier.fillMaxSize(), glow) { vm.press(it) }
                        },
                    )
                }
                ControlPanel(
                    modifier = Modifier.weight(1f),
                    glow = glow,
                    inspectActive = current == DeckScreen.Inspect,
                    onKey = { vm.press(it) },
                    onInspect = { if (phase == Phase.Running) vm.toggleInspect() else feedback.reject() },
                )
            }
            if (phase == Phase.Permissions) PermissionScreen(vm)
        }
    }
}

@Suppress("unused")
private val keepFill = Modifier.fillMaxWidth()
