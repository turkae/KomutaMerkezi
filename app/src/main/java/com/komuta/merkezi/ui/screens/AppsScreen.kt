package com.komuta.merkezi.ui.screens

import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.komuta.merkezi.data.apps.MirrorState
import com.komuta.merkezi.data.apps.PhoneApp
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText

private const val COLS = 5

/** Telefon uygulamaları: seç, bilgisayar ekranına (sanal ekran olarak) yansıt ya da telefonda aç. */
@Composable
fun AppsScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val apps by produceState(emptyList<PhoneApp>()) { value = c.apps.list() }
    val status by c.apps.status.collectAsState()
    var selected by remember { mutableIntStateOf(0) }
    var mirrorApp by remember { mutableStateOf<PhoneApp?>(null) }
    val gridState = rememberLazyGridState()

    DisposableEffect(Unit) { onDispose { c.apps.stopMirror() } }
    LaunchedEffect(selected) { if (apps.isNotEmpty()) gridState.animateScrollToItem((selected / COLS * COLS - COLS).coerceAtLeast(0)) }

    fun launch(app: PhoneApp) {
        feedback.confirm()
        mirrorApp = app
    }

    OnDeckKey { key ->
        val m = mirrorApp
        if (m != null) {
            when (key) {
                DeckKey.Esc, DeckKey.Left, DeckKey.Back -> { c.apps.stopMirror(); mirrorApp = null }
                DeckKey.Ok, DeckKey.Enter -> { c.apps.openOnPhone(m); feedback.button() }
                else -> {}
            }
        } else if (apps.isNotEmpty()) {
            when (key) {
                DeckKey.Right -> selected = (selected + 1).coerceAtMost(apps.lastIndex)
                DeckKey.Left -> selected = (selected - 1).coerceAtLeast(0)
                DeckKey.Down -> selected = (selected + COLS).coerceAtMost(apps.lastIndex)
                DeckKey.Up -> selected = (selected - COLS).coerceAtLeast(0)
                DeckKey.Ok, DeckKey.Enter -> launch(apps[selected])
                else -> {}
            }
        }
    }

    val m = mirrorApp
    if (m != null) {
        MirrorView(m, status.state, status.message, Modifier.fillMaxSize(),
            onClose = { c.apps.stopMirror(); mirrorApp = null },
            onPhone = { c.apps.openOnPhone(m); feedback.button() })
        return
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("UYGULAMALAR", "${apps.size} UYGULAMA")
        if (apps.isEmpty()) {
            Text("Uygulamalar okunuyor…", style = hudText(11, Cd.TextDim, mono = true))
        }
        LazyVerticalGrid(
            GridCells.Fixed(COLS), Modifier.weight(1f).fillMaxWidth(), state = gridState,
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(apps, key = { _, a -> a.packageName }) { i, app ->
                val sel = i == selected
                val icon by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, app) { value = c.apps.icon(app) }
                Column(
                    Modifier
                        .background(if (sel) Cd.Amber.copy(alpha = 0.16f) else Color(0xFF07131B), RoundedCornerShape(4.dp))
                        .border(if (sel) 1.4.dp else 0.8.dp, if (sel) Cd.Amber else Cd.Cyan.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                        .clickable(remember { MutableInteractionSource() }, null) { feedback.dial(); selected = i; launch(app) }
                        .padding(3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    icon?.let { Image(it, null, Modifier.size(30.dp)) } ?: Box(Modifier.size(30.dp))
                    Text(app.label, style = hudText(8, if (sel) Cd.Amber else Cd.Text), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            }
        }
        KeyHint("yön tuşları seç · OK yansıt · ESC geri")
    }
}

@Composable
private fun MirrorView(app: PhoneApp, state: MirrorState, message: String?, modifier: Modifier, onClose: () -> Unit, onPhone: () -> Unit) {
    val c = LocalContainer.current
    Column(modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "◉ ${app.label.uppercase()}", style = hudText(11, Cd.Amber, FontWeight.Bold, mono = true),
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                when (state) {
                    MirrorState.Live -> "YANSIYOR"
                    MirrorState.Starting -> "BAŞLIYOR…"
                    MirrorState.Failed -> "HATA"
                    MirrorState.Idle -> ""
                },
                style = hudText(9, if (state == MirrorState.Failed) Cd.Red else Cd.Green, mono = true),
            )
            Text(
                "TELEFONDA AÇ", style = hudText(9, Cd.Cyan, FontWeight.Bold, mono = true),
                modifier = Modifier.border(1.dp, Cd.Cyan.copy(alpha = 0.6f), RoundedCornerShape(3.dp))
                    .clickable(remember { MutableInteractionSource() }, null) { onPhone() }.padding(horizontal = 5.dp, vertical = 2.dp),
            )
            Text(
                "KAPAT", style = hudText(9, Cd.Red, FontWeight.Bold, mono = true),
                modifier = Modifier.border(1.dp, Cd.Red.copy(alpha = 0.6f), RoundedCornerShape(3.dp))
                    .clickable(remember { MutableInteractionSource() }, null) { onClose() }.padding(horizontal = 5.dp, vertical = 2.dp),
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black).border(1.dp, Cd.Amber.copy(alpha = 0.4f))) {
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).apply {
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                c.apps.startMirror(app, st, 800, 520, 200)
                            }
                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { c.apps.stopMirror(keepStatus = true); return true }
                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (state == MirrorState.Failed) {
                Column(Modifier.align(Alignment.Center).padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("YANSITMA BAŞLATILAMADI", style = hudText(11, Cd.Red, FontWeight.Bold, mono = true))
                    Text(message ?: "", style = hudText(9, Cd.TextDim, mono = true), textAlign = TextAlign.Center, maxLines = 3)
                    Text("OK ile uygulamayı telefonda açabilirsiniz", style = hudText(9, Cd.Amber, mono = true))
                }
            }
        }
        Text(
            "SANAL EKRAN · SALT GÖRÜNTÜ — Android başka uygulamaya dokunuş göndermeye izin vermez",
            style = hudText(8, Cd.TextDim, mono = true), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
