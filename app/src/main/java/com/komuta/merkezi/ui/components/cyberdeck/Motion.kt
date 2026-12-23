package com.komuta.merkezi.ui.components.cyberdeck

import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState

/** Sürekli animasyon; "Hareketi azalt" açıkken hiç çalışmaz, [still] değerinde durur. */
@Composable
fun InfiniteTransition.motionFloat(
    from: Float,
    to: Float,
    spec: InfiniteRepeatableSpec<Float>,
    label: String,
    still: Float = to,
): State<Float> = if (LocalReduceMotion.current) rememberUpdatedState(still) else animateFloat(from, to, spec, label)
