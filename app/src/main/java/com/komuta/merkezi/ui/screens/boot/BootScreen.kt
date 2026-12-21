package com.komuta.merkezi.ui.screens.boot

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.komuta.merkezi.ui.components.cyberdeck.CyberFlag
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.Mono
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.security.MessageDigest
import kotlin.random.Random

private fun signatureFingerprint(context: Context): String = try {
    val pm = context.packageManager
    val bytes = if (Build.VERSION.SDK_INT >= 28) {
        val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
    } else {
        @Suppress("DEPRECATION")
        pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()?.toByteArray()
    }
    if (bytes == null) "DOĞRULANAMADI" else MessageDigest.getInstance("SHA-256").digest(bytes).take(8).joinToString("") { "%02X".format(it) }
} catch (_: Exception) {
    "DOĞRULANAMADI"
}

/** Gerçek cihaz verilerinden üretilen kernel / donanım başlatma satırları. */
private fun bootLines(context: Context, caps: com.komuta.merkezi.data.hardware.Capabilities): List<Pair<String, Color>> {
    val ok = Cd.Green
    val warn = Cd.Amber
    fun yn(b: Boolean) = if (b) "[ TAMAM ]" else "[ YOK   ]"
    return listOf(
        "KOMUTA ÇEKİRDEĞİ v1.0 — önyükleme başlıyor" to Cd.Cyan,
        "[ TAMAM ] kernel: Android ${caps.androidVersion} (API ${caps.sdk}) / ${caps.model}" to ok,
        "[ TAMAM ] işlemci çekirdekleri: ${Runtime.getRuntime().availableProcessors()}  bellek: ${Runtime.getRuntime().maxMemory() / 1_048_576} MB yığın" to ok,
        "[ TAMAM ] güç rayları dengeli, termal sensörler okundu" to ok,
        "${yn(caps.hasBle)} BLE modülü ${if (caps.hasBle) (if (caps.bluetoothOn) "başlatıldı" else "mevcut, radyo kapalı") else "bulunamadı"}" to (if (caps.hasBle) ok else warn),
        "${yn(caps.hasNfc)} NFC modülü ${if (caps.hasNfc) (if (caps.nfcOn) "başlatıldı" else "mevcut, radyo kapalı") else "bulunamadı"}" to (if (caps.hasNfc) ok else warn),
        "${yn(caps.hasWifi)} WiFi arayüzü ${if (caps.wifiOn) "aktif" else "kapalı"}" to (if (caps.hasWifi) ok else warn),
        "${yn(caps.hasIr)} kızılötesi verici ${if (caps.hasIr) "hazır" else "bulunamadı"}" to (if (caps.hasIr) ok else warn),
        "${yn(caps.hasFlash)} flaş / fener donanımı" to (if (caps.hasFlash) ok else warn),
        "[ TAMAM ] Flipper Zero BLE köprüsü yüklendi" to ok,
        "[ TAMAM ] şifreleme: uygulama imzası SHA-256 ${signatureFingerprint(context)}" to ok,
        "[ TAMAM ] ses motoru: mekanik klavye / röle bankası belleğe alındı" to ok,
        "SİSTEM HAZIR — arayüz yükleniyor" to Cd.Cyan,
    )
}

/** Orta ekranda çalışan açılış: terminal akışı → glitch'li Cyber Türk Bayrağı → "KOMUTA MERKEZİ". */
@Composable
fun BootContent(onFinished: () -> Unit) {
    val context = LocalContext.current
    val container = LocalContainer.current
    val feedback = LocalFeedback.current

    val lines = remember { mutableStateListOf<Pair<String, Color>>() }
    val draw = remember { Animatable(0f) }
    val fill = remember { Animatable(0f) }
    val termAlpha = remember { Animatable(1f) }
    var glitch by remember { mutableStateOf(0f) }
    var seed by remember { mutableIntStateOf(0) }
    var scan by remember { mutableStateOf(-1f) }
    var titleChars by remember { mutableIntStateOf(0) }
    var skip by remember { mutableStateOf(false) }
    val title = "KOMUTA MERKEZİ"

    LaunchedEffect(Unit) {
        val script = bootLines(context, container.capabilities.snapshot())
        feedback.powerUp()
        val rnd = Random(System.nanoTime())
        for (line in script) {
            lines += line
            if (!skip) delay(rnd.nextLong(45, 120))
            if (rnd.nextInt(6) == 0) feedback.glitch()
        }
        if (!skip) delay(200)
        termAlpha.animateTo(0.18f, tween(300))
        feedback.relay()
        val glitchJob = launch {
            while (true) {
                if (rnd.nextInt(3) == 0) {
                    glitch = rnd.nextFloat() * 0.9f
                    seed = rnd.nextInt()
                    delay(rnd.nextLong(40, 110))
                }
                glitch = 0f
                delay(rnd.nextLong(60, 220))
            }
        }
        val scanJob = launch {
            while (true) {
                val a = Animatable(0f)
                a.animateTo(1f, tween(1100, easing = LinearEasing)) { scan = value }
                scan = -1f
                delay(300)
            }
        }
        draw.animateTo(1f, tween(if (skip) 200 else 1500, easing = LinearEasing))
        fill.animateTo(1f, tween(if (skip) 100 else 700))
        for (i in 1..title.length) {
            titleChars = i
            if (title[i - 1] != ' ') feedback.keyTap()
            if (!skip) delay(70)
        }
        glitch = 0.8f
        feedback.glitch()
        delay(if (skip) 100 else 220)
        glitch = 0f
        delay(if (skip) 100 else 900)
        glitchJob.cancel()
        scanJob.cancel()
        scan = -1f
        onFinished()
    }

    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { skip = true } }) {
        Column(Modifier.fillMaxSize().padding(8.dp).alpha(termAlpha.value)) {
            for ((text, color) in lines.takeLast(21)) {
                Text(text, color = color, fontFamily = Mono, fontSize = 8.sp, lineHeight = 11.sp, maxLines = 2)
            }
        }
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            CyberFlag(Modifier.fillMaxWidth().height(150.dp).padding(horizontal = 16.dp), draw.value, fill.value, glitch, 1f, scan, seed)
            Text(
                title.take(titleChars),
                style = com.komuta.merkezi.ui.theme.hudText(22, Cd.Cyan, FontWeight.Black, glow = 1f),
                letterSpacing = 3.sp,
                modifier = Modifier.padding(top = 10.dp),
            )
            Text(
                if (titleChars >= title.length) "SİSTEM AKTİF" else "",
                color = Cd.Amber.copy(alpha = 0.9f), fontFamily = Mono, fontSize = 9.sp, letterSpacing = 3.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
