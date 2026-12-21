package com.komuta.merkezi.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import java.util.Locale

private const val COLS = 5

/** Telefondaki uygulamalar: klavyeyle ara, yön tuşlarıyla seç, OK ile telefonda başlat. */
@Composable
fun AppsScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val all by produceState(emptyList<PhoneApp>()) { value = c.apps.list() }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableIntStateOf(0) }
    var info by remember { mutableStateOf<String?>(null) }
    val tr = Locale("tr", "TR")
    val apps = if (query.isEmpty()) all else all.filter { it.label.lowercase(tr).contains(query.lowercase(tr)) }
    val gridState = rememberLazyGridState()
    LaunchedEffect(selected) { if (apps.isNotEmpty()) gridState.animateScrollToItem((selected / COLS * COLS - COLS).coerceAtLeast(0)) }

    fun launch(app: PhoneApp) {
        if (c.apps.openOnPhone(app)) { feedback.confirm(); info = "${app.label} AÇILDI" }
        else { feedback.reject(); info = "${app.label} AÇILAMADI" }
    }

    OnDeckKey { key ->
        when (key) {
            is DeckKey.Text -> { deck.setKeyboardFocus(true); query += key.value; selected = 0 }
            DeckKey.Backspace -> { query = query.dropLast(1); selected = 0 }
            DeckKey.Esc -> if (query.isNotEmpty()) { query = ""; selected = 0 } else deck.back()
            DeckKey.Right -> if (apps.isNotEmpty()) selected = (selected + 1).coerceAtMost(apps.lastIndex)
            DeckKey.Left -> selected = (selected - 1).coerceAtLeast(0)
            DeckKey.Down -> if (apps.isNotEmpty()) selected = (selected + COLS).coerceAtMost(apps.lastIndex)
            DeckKey.Up -> selected = (selected - COLS).coerceAtLeast(0)
            DeckKey.Ok, DeckKey.Enter -> apps.getOrNull(selected)?.let { launch(it) }
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("UYGULAMALAR", "${apps.size}/${all.size}")
        Text(
            "ARA ▸ " + query + "▌", style = hudText(9, Cd.Cyan, mono = true), maxLines = 1,
            modifier = Modifier.fillMaxWidth().background(Color(0xFF030A10)).border(0.8.dp, Cd.Cyan.copy(alpha = 0.35f)).padding(horizontal = 5.dp, vertical = 2.dp),
        )
        if (all.isEmpty()) Text("Uygulamalar okunuyor…", style = hudText(10, Cd.TextDim, mono = true))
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
        KeyHint(info ?: "yaz: ara · yön tuşları seç · OK telefonda başlat")
    }
}
