package com.komuta.merkezi.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.data.hardware.hex
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.domain.DeckScreen
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.MonoLine
import com.komuta.merkezi.ui.components.cyberdeck.Notice
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Gerçek NFC okuma: "Kartı Yaklaştır / Okunuyor..." (referans görsel 1000188217.jpg). */
@Composable
fun RfidScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val context = LocalContext.current
    val nfc by c.nfc.state.collectAsState()

    DisposableEffect(Unit) {
        val act = context.findActivity()
        if (act != null) c.nfc.enable(act)
        onDispose { act?.let { c.nfc.disable(it) } }
    }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Ok -> when {
                !nfc.available -> {}
                !nfc.enabled -> deck.settingsOpener?.invoke(Settings.ACTION_NFC_SETTINGS)
                else -> {
                    c.nfc.clear()
                    context.findActivity()?.let { c.nfc.enable(it) }
                }
            }
            DeckKey.Right -> deck.navigate(DeckScreen.FlipperNfcFiles)
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("RFID / NFC", if (nfc.reading) "OKUYUCU AÇIK" else "KAPALI", Cd.Cyan)
        val tag = nfc.tag
        when {
            !nfc.available -> Notice("Bu cihazda NFC donanımı yok. Flipper Zero RFID/NFC dosyaları için SAĞ ▶ tuşunu kullanın.", Cd.Red)
            !nfc.enabled -> Notice("NFC KAPALI — OK ile NFC ayarlarını aç", Cd.Amber)
            tag == null -> {
                NfcWaves(Modifier.fillMaxWidth().weight(1f))
                Text("Kartı Yaklaştır", style = hudText(20, Cd.Cyan, FontWeight.Bold, glow = 0.8f), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                BlinkingReading()
            }
            else -> {
                val fmt = SimpleDateFormat("HH:mm:ss", Locale("tr")).format(Date(tag.timeMs))
                Text("UID  ${tag.uid}", style = hudText(13, Cd.Amber, FontWeight.Bold, glow = 0.7f, mono = true))
                MonoLine("TİP   ${tag.type}", Cd.Text, 10)
                MonoLine("TEKNOLOJİ ${tag.technologies.joinToString(",")}", Cd.Cyan, 9)
                if (tag.atqa != null) MonoLine("ATQA ${tag.atqa}  SAK ${tag.sak}", Cd.Cyan, 10)
                tag.ndef?.let { MonoLine("NDEF $it", Cd.Green, 9) }
                MonoLine(tag.dumpNote, Cd.TextDim, 9)
                MonoLine("OKUMA ZAMANI $fmt · ${tag.dump.size} bayt", Cd.TextDim, 9)
                if (tag.dump.isNotEmpty()) {
                    MonoLine("İLK BAYTLAR: ${tag.dump.take(12).toByteArray().hex()}", Cd.Cyan, 9)
                    MonoLine("Tamamı sağ ekranda / HEX bölümünde", Cd.TextDim, 8)
                }
            }
        }
        KeyHint("OK yeniden oku · SAĞ ▶ Flipper NFC/RFID dosyaları")
    }
}

@Composable
private fun BlinkingReading() {
    val t = rememberInfiniteTransition(label = "reading")
    val a by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
    Text("Okunuyor...", style = hudText(13, Cd.Amber.copy(alpha = a)), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun NfcWaves(modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "waves")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "p")
    Canvas(modifier.height(80.dp)) {
        val c = center
        val h = size.height
        // kart çerçevesi
        drawRoundRect(Cd.Cyan, Offset(c.x - h * 0.3f, c.y - h * 0.42f), Size(h * 0.6f, h * 0.84f), CornerRadius(10f), style = Stroke(3f))
        rotate(-35f, c + Offset(8f, 12f)) {
            drawRoundRect(Cd.Amber, Offset(c.x - h * 0.28f, c.y - h * 0.14f + 10f), Size(h * 0.56f, h * 0.36f), CornerRadius(6f), style = Stroke(3f))
        }
        // iki yandan yayılan dalgalar
        for (side in listOf(-1f, 1f)) for (i in 0 until 3) {
            val ph = ((p + i / 3f) % 1f)
            val r = h * (0.55f + 0.5f * ph)
            val col = if (i % 2 == 0) Cd.Cyan else Cd.Amber
            val sx = c.x + side * (h * 0.55f + ph * h * 0.45f)
            val a0 = if (side < 0) 140f else -40f
            drawArc(
                col.copy(alpha = 1f - ph), a0, 80f, false,
                Offset(sx - r, c.y - r), Size(r * 2, r * 2), style = Stroke(4f, cap = StrokeCap.Round),
            )
        }
    }
}

@Suppress("unused")
private val keepTrig = cos(0.0) + sin(0.0)
@Suppress("unused")
private val keepSrc = MutableInteractionSource()
@Suppress("unused")
private val keepClick = Modifier.clickable { }
