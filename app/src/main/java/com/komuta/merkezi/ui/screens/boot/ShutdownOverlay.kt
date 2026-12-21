package com.komuta.merkezi.ui.screens.boot

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.komuta.merkezi.ui.components.cyberdeck.CyberFlag
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.Mono
import com.komuta.merkezi.ui.theme.hudText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

/** Kapanış: "BAĞLANTILAR SONLANDIRILIYOR..." günlüğü + sönümlenen hologram bayrak + güç kapanma sesi. */
@Composable
fun ShutdownContent(onShutdownWork: () -> Unit, onFinished: () -> Unit) {
    val feedback = LocalFeedback.current
    val lines = remember { mutableStateListOf<Pair<String, Color>>() }
    val flagAlpha = remember { Animatable(0f) }
    var glitch by remember { mutableStateOf(0f) }
    var seed by remember { mutableIntStateOf(0) }
    var scan by remember { mutableStateOf(-1f) }
    var titleAlpha by remember { mutableStateOf(1f) }

    LaunchedEffect(Unit) {
        val rnd = Random(System.nanoTime())
        feedback.powerDown()
        onShutdownWork()
        flagAlpha.snapTo(1f)
        val flicker = launch {
            while (true) {
                glitch = rnd.nextFloat() * 0.7f
                seed = rnd.nextInt()
                delay(rnd.nextLong(40, 120))
                glitch = 0f
                delay(rnd.nextLong(80, 240))
            }
        }
        val script = listOf(
            "BAĞLANTILAR SONLANDIRILIYOR..." to Cd.Red,
            "[ KAPATILDI ] Flipper Zero BLE köprüsü" to Cd.Amber,
            "[ KAPATILDI ] BLE radar taraması" to Cd.Amber,
            "[ KAPATILDI ] WiFi tarayıcı / NFC okuyucu" to Cd.Amber,
            "[ KAPATILDI ] fener ve kızılötesi verici" to Cd.Amber,
            "[ TAMAM ] ayarlar belleğe yazıldı" to Cd.Green,
            "GÜÇ KESİLİYOR — hoşça kal, operatör" to Cd.Red,
        )
        for (l in script) {
            lines += l
            feedback.dial()
            delay(210)
        }
        // hologram sönümü
        val fade = launch { flagAlpha.animateTo(0f, tween(900, easing = LinearEasing)) }
        titleAlpha = 0.6f
        delay(950)
        fade.join()
        flicker.cancel()
        glitch = 0f
        onFinished()
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize().padding(8.dp)) {
            for ((t, c) in lines) Text(t, color = c, fontFamily = Mono, fontSize = 9.sp, lineHeight = 13.sp)
        }
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            CyberFlag(Modifier.fillMaxWidth().height(130.dp).padding(horizontal = 40.dp), 1f, 1f, glitch, flagAlpha.value, scan, seed)
            Text(
                "KOMUTA MERKEZİ",
                modifier = Modifier.padding(top = 14.dp).alpha(flagAlpha.value * titleAlpha),
                style = hudText(18, Cd.Cyan, FontWeight.Black, glow = 1f),
                letterSpacing = 3.sp,
            )
        }
    }
}
