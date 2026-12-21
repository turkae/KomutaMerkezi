package com.komuta.merkezi.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Alignment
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
import com.komuta.merkezi.ui.components.cyberdeck.CaseBase
import com.komuta.merkezi.ui.components.cyberdeck.CaseTop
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
 * Cyberdeck karesini örten kapalı kasa. Üst yarı (kapak) üst menteşe etrafında 3B perspektifle kalkar
 * (graphicsLayer rotationX + cameraDistance), ön gövde aşağı kayıp solar; aralıktan sıcak amber/cyan ışık sızar.
 * Alt kontrol paneli (D-Pad, HOME, KİLİTLE, CİHAZI İNCELE) kasanın dışında görünür kalır.
 */
@Composable
fun CaseLayer(vm: DeckViewModel, anim: CaseAnim, feedbackFingerprint: () -> Unit) {
    val state by vm.case.collectAsState()
    val lid = anim.lid.value
    if (lid >= 0.995f) return
    val light = LidLight(latch = anim.latch.value, pulse = anim.pulse.value, alarm = anim.alarm.value)

    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
        val half = maxWidth * 0.5f
        // ön gövde (OLED, mandallar, parmak izi, tuş takımı)
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(maxHeight - half)
                .graphicsLayer {
                    val k = ((lid - 0.25f) / 0.6f).coerceIn(0f, 1f)
                    translationY = k * size.height * 0.7f
                    alpha = 1f - k
                },
        ) {
            CaseBase(
                Modifier.fillMaxSize(), state, light,
                onFingerprint = feedbackFingerprint,
                onDigit = { vm.caseDigit(it) },
                onBackspace = { vm.caseBackspace() },
                onEnter = { vm.caseEnter() },
            )
        }
        // kapağın altından sızan ışık huzmesi
        Canvas(Modifier.fillMaxSize()) {
            val k = sin(lid * PI.toFloat()).coerceAtLeast(0f)
            if (k > 0f) {
                val y = half.toPx() * (1f - lid * 0.9f)
                val band = size.height * 0.14f
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Cd.Amber.copy(alpha = 0.55f * k), Cd.Cyan.copy(alpha = 0.7f * k), Cd.Amber.copy(alpha = 0.35f * k), Color.Transparent),
                        y - band, y + band,
                    ),
                    Offset(0f, y - band), androidx.compose.ui.geometry.Size(size.width, band * 2),
                )
            }
        }
        // kapak
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(half)
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    rotationX = lid * 86f
                    cameraDistance = 22f * density
                    alpha = if (lid > 0.9f) ((0.995f - lid) / 0.095f).coerceIn(0f, 1f) else 1f
                },
        ) {
            CaseTop(Modifier.fillMaxSize(), light)
            Canvas(Modifier.fillMaxSize()) { drawRect(Color.Black.copy(alpha = lid * 0.55f)) }
        }
    }
}
