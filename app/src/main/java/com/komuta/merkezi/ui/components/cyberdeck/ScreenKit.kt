package com.komuta.merkezi.ui.components.cyberdeck

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.Mono
import com.komuta.merkezi.ui.theme.hudText

/** Aktif ekranın DeckKey akışına abone olmasını sağlar (yön tuşları, klavye, dokunma dışı girişler). */
@Composable
fun OnDeckKey(handler: (DeckKey) -> Unit) {
    val deck = LocalDeck.current
    val current by rememberUpdatedState(handler)
    LaunchedEffect(deck) { deck.keys.collect { current(it) } }
}

/** "‹ BAŞLIK" üst çubuğu; geri okuna dokunmak geri döner. */
@Composable
fun ScreenHeader(title: String, trailing: String? = null, accent: Color = Cd.Amber, onBack: (() -> Unit)? = null) {
    val deck = LocalDeck.current
    Row(
        Modifier.fillMaxWidth().padding(bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "‹",
            style = hudText(18, Cd.Cyan, FontWeight.Bold),
            modifier = Modifier
                .padding(end = 6.dp)
                .clickable(remember0, null) { (onBack ?: { deck.back() })() },
        )
        Text(title, style = hudText(14, accent, FontWeight.Bold, glow = 0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, style = hudText(10, Cd.TextDim, mono = true))
    }
}

private val remember0 = MutableInteractionSource()

/** Alt ipucu satırı. */
@Composable
fun KeyHint(text: String, modifier: Modifier = Modifier) {
    Text(text, style = hudText(9, Cd.TextDim, mono = true), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

/** [accent] varsa madde işareti ve metin bu renkte gösterilir (ör. önem derecesi); yoksa varsayılan renk kullanılır. */
data class MenuEntry(val label: String, val detail: String? = null, val enabled: Boolean = true, val accent: Color? = null)

/** Referans görsellerdeki gibi kehribar seçim çerçeveli, madde işaretli liste. Dokunma ve tuş ile çalışır. */
@Composable
fun MenuList(
    items: List<MenuEntry>,
    selected: Int,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
    onActivate: (Int) -> Unit,
) {
    val state = rememberLazyListState()
    LaunchedEffect(selected) { if (items.isNotEmpty()) state.animateScrollToItem((selected - 2).coerceAtLeast(0)) }
    LazyColumn(modifier, state = state, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        itemsIndexed(items) { i, item ->
            val sel = i == selected
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(if (sel) Cd.Amber.copy(alpha = 0.16f) else Color(0xFF0B1A24), RoundedCornerShape(4.dp))
                    .border(BorderStroke(if (sel) 1.2.dp else 0.8.dp, if (sel) Cd.Amber else Cd.Cyan.copy(alpha = 0.28f)), RoundedCornerShape(4.dp))
                    .clickable(remember0, null) { onSelect(i); onActivate(i) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(9.dp).background(item.accent ?: if (item.enabled) Cd.Amber else Cd.TextDim, CircleShape))
                Text(
                    item.label,
                    style = hudText(13, item.accent ?: if (item.enabled) Cd.Text else Cd.TextDim, if (sel) FontWeight.SemiBold else FontWeight.Normal),
                    modifier = Modifier.padding(start = 8.dp).weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = {
                        if (it.hasVisualOverflow) com.komuta.merkezi.data.log.ErrorReporter.design(
                            "menu:${item.label}", "MENÜ", "Menü yazısı kısaltılıyor (…)", "Öğe: \"${item.label}\" — satıra sığmıyor.",
                        )
                    },
                )
                if (item.detail != null) Text(item.detail, style = hudText(10, Cd.Cyan, mono = true), maxLines = 1)
            }
        }
    }
}

/** Seçili indeks için yukarı/aşağı tuş mantığı. */
fun moveSelection(key: DeckKey, current: Int, size: Int): Int {
    if (size <= 0) return 0
    return when (key) {
        DeckKey.Up, DeckKey.Left -> (current - 1 + size) % size
        DeckKey.Down, DeckKey.Right -> (current + 1) % size
        else -> current
    }
}

/** Basit çizgi grafik (sparkline) + dolgu. */
@Composable
fun Sparkline(values: List<Float>, min: Float, max: Float, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val grid = color.copy(alpha = 0.12f)
        for (i in 1..3) drawLine(grid, Offset(0f, size.height * i / 4f), Offset(size.width, size.height * i / 4f), 1f)
        if (values.size < 2) return@Canvas
        val span = (max - min).coerceAtLeast(0.001f)
        val step = size.width / (values.size - 1)
        val line = Path()
        values.forEachIndexed { i, v ->
            val y = size.height - ((v - min) / span).coerceIn(0f, 1f) * size.height
            if (i == 0) line.moveTo(0f, y) else line.lineTo(i * step, y)
        }
        val fillPath = Path().apply {
            addPath(line)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(fillPath, Brush.verticalGradient(listOf(color.copy(alpha = 0.30f), Color.Transparent)))
        drawPath(line, color, style = Stroke(1.6f, join = StrokeJoin.Round))
    }
}

/** Yatay doluluk çubuğu. */
@Composable
fun BarMeter(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.height(5.dp).background(Color(0xFF0F1A22), RoundedCornerShape(2.dp))) {
        Box(Modifier.fillMaxSize().padding(0.dp)) {
            Box(
                Modifier
                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .fillMaxSize()
                    .background(Brush.horizontalGradient(listOf(color.copy(alpha = 0.5f), color)), RoundedCornerShape(2.dp)),
            )
        }
    }
}

@Composable
fun Dot(on: Boolean, color: Color) {
    Box(Modifier.size(6.dp).background(if (on) color else Color(0xFF2A3038), CircleShape))
}

@Composable
fun MonoLine(text: String, color: Color = Cd.Text, size: Int = 10) {
    Text(text, style = hudText(size, color, mono = true), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun Notice(text: String, color: Color = Cd.Amber, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .background(color.copy(alpha = 0.10f), RoundedCornerShape(4.dp))
            .border(0.8.dp, color.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
            .padding(8.dp),
    ) {
        Text(text, style = hudText(11, color))
    }
}

@Suppress("unused")
private val fontKeep = Mono
