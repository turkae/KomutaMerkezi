package com.komuta.merkezi.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import com.komuta.merkezi.ui.components.cyberdeck.CaseLid
import com.komuta.merkezi.ui.components.cyberdeck.LidLight
import com.komuta.merkezi.ui.theme.Cd
import kotlin.math.PI
import kotlin.math.sin

/** Kasa animasyon durumu: kapak açıklığı, mandal, neon titreşim, alarm. */
class CaseAnim(initiallyOpen: Boolean) {
    /** 0 = kapak kapalı, 1 = tamamen kalkmış. */
    val lid = Animatable(if (initiallyOpen) 1f else 0f)
    /** 0 = mandallar kilitli, 1 = açık. */
    val latch = Animatable(if (initiallyOpen) 1f else 0f)
    val pulse = Animatable(0f)
    val alarm = Animatable(0f)
}

/**
 * Cyberdeck'in üstünü örten kapalı kasa kapağı. Kapak üst menteşe etrafında 3B perspektifle kalkar
 * (graphicsLayer rotationX + cameraDistance); aralıktan sıcak amber/cyan ışık sızar.
 */
@Composable
fun CaseLayer(vm: DeckViewModel, anim: CaseAnim, feedbackFingerprint: () -> Unit) {
    val state by vm.case.collectAsState()
    val lid = anim.lid.value
    if (lid >= 0.995f) return

    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
        // kapağın altından sızan ışık huzmesi
        Canvas(Modifier.fillMaxSize()) {
            val k = sin(lid * PI.toFloat()).coerceAtLeast(0f)
            if (k > 0f) {
                val y = size.height * (1f - lid).coerceIn(0f, 1f)
                val band = size.height * 0.16f
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Cd.Amber.copy(alpha = 0.55f * k), Cd.Cyan.copy(alpha = 0.7f * k), Cd.Amber.copy(alpha = 0.35f * k), Color.Transparent),
                        y - band, y + band,
                    ),
                    Offset(0f, y - band), androidx.compose.ui.geometry.Size(size.width, band * 2),
                )
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    rotationX = lid * 86f
                    cameraDistance = 22f * density
                    alpha = if (lid > 0.9f) ((0.995f - lid) / 0.095f).coerceIn(0f, 1f) else 1f
                },
        ) {
            CaseLid(
                Modifier.fillMaxSize(),
                state,
                LidLight(latch = anim.latch.value, pulse = anim.pulse.value, alarm = anim.alarm.value),
                onFingerprint = feedbackFingerprint,
                onDigit = { vm.caseDigit(it) },
                onBackspace = { vm.caseBackspace() },
                onEnter = { vm.caseEnter() },
            )
            // açıldıkça kapak kararır
            Canvas(Modifier.fillMaxSize()) { drawRect(Color.Black.copy(alpha = lid * 0.55f)) }
        }
    }
}
