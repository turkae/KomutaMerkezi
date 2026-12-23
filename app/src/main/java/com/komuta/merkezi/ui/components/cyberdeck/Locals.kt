package com.komuta.merkezi.ui.components.cyberdeck

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import com.komuta.merkezi.audio.Feedback
import com.komuta.merkezi.di.AppContainer
import com.komuta.merkezi.ui.screens.DeckViewModel

val LocalFeedback = staticCompositionLocalOf<Feedback> { error("Feedback sağlanmadı") }
val LocalContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer sağlanmadı") }
val LocalDeck = staticCompositionLocalOf<DeckViewModel> { error("DeckViewModel sağlanmadı") }

/** Neon parlama şiddeti 0..1 (Ayarlar > LED yoğunluğu). */
val LocalGlow = compositionLocalOf { 0.8f }

/** Ayarlar > Hareketi azalt: sürekli süsleme animasyonları sabit bir karede durur. */
val LocalReduceMotion = compositionLocalOf { false }
