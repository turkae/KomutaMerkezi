package com.komuta.merkezi.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.data.log.ErrorReport
import com.komuta.merkezi.data.log.ErrorReporter
import com.komuta.merkezi.data.log.LogLevel
import com.komuta.merkezi.data.log.ReportKind
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText

fun copyText(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}

fun shareText(context: Context, text: String) {
    val i = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
    try {
        context.startActivity(Intent.createChooser(i, "Hata raporunu paylaş").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
    }
}

private enum class Tab(val label: String) { ALL("HEPSİ"), CRASH("ÇÖKME"), ERROR("HATA"), DESIGN("TASARIM"), LOG("TÜM LOG") }

private fun ReportKind.color(): Color = when (this) { ReportKind.CRASH -> Cd.Red; ReportKind.ERROR -> Cd.Amber; ReportKind.DESIGN -> Cd.Cyan }

/** Gerçek hata merkezi: çökmeler, yakalanan hatalar, ölçülen tasarım sorunları ve tüm sistem günlüğü; hepsi tek tek kopyalanabilir. */
@Composable
fun ErrorsScreen() {
    val c = LocalContainer.current
    val feedback = LocalFeedback.current
    val context = LocalContext.current
    val reports by ErrorReporter.reports.collectAsState()
    val logs by c.log.lines.collectAsState()
    var tab by remember { mutableStateOf(Tab.ALL) }
    var selected by remember { mutableIntStateOf(0) }
    var info by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    // Sorun yoksa doğrudan gerçek sistem günlüğünü göster
    LaunchedEffect(Unit) { if (reports.isEmpty()) tab = Tab.LOG }
    LaunchedEffect(Unit) { ErrorReporter.markSeen() }

    val shown: List<ErrorReport> = when (tab) {
        Tab.ALL -> reports
        Tab.CRASH -> reports.filter { it.kind == ReportKind.CRASH }
        Tab.ERROR -> reports.filter { it.kind == ReportKind.ERROR }
        Tab.DESIGN -> reports.filter { it.kind == ReportKind.DESIGN }
        Tab.LOG -> emptyList()
    }.asReversed()
    val logLines = if (tab == Tab.LOG) logs.asReversed() else emptyList()
    val size = if (tab == Tab.LOG) logLines.size else shown.size
    if (selected >= size) selected = (size - 1).coerceAtLeast(0)
    LaunchedEffect(selected, tab) { if (size > 0) listState.animateScrollToItem((selected - 1).coerceAtLeast(0)) }

    fun entryText(i: Int): String? = if (tab == Tab.LOG) {
        logLines.getOrNull(i)?.let { "${it.time} [${it.level.tag}] ${it.source}: ${it.message}\n${ErrorReporter.deviceHeader}" }
    } else shown.getOrNull(i)?.let { ErrorReporter.format(it) }

    fun allText(): String = if (tab == Tab.LOG) {
        logs.joinToString("\n") { "${it.time} [${it.level.tag}] ${it.source}: ${it.message}" } + "\n" + ErrorReporter.deviceHeader
    } else ErrorReporter.formatAll(shown.asReversed())

    fun copyOne(i: Int) {
        val t = entryText(i) ?: return
        copyText(context, "Komuta hata raporu", t)
        feedback.confirm()
        info = "KOPYALANDI (${i + 1}/$size)"
    }
    fun copyAll() {
        copyText(context, "Komuta tüm rapor", allText())
        feedback.confirm()
        info = "HEPSİ KOPYALANDI"
    }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up -> selected = (selected - 1).coerceAtLeast(0)
            DeckKey.Down -> selected = (selected + 1).coerceAtMost((size - 1).coerceAtLeast(0))
            DeckKey.Left -> { tab = Tab.entries[(tab.ordinal + Tab.entries.size - 1) % Tab.entries.size]; selected = 0 }
            DeckKey.Right -> { tab = Tab.entries[(tab.ordinal + 1) % Tab.entries.size]; selected = 0 }
            DeckKey.Ok, DeckKey.Enter -> copyOne(selected)
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        ScreenHeader(
            "HATA RAPORU",
            if (reports.isEmpty()) "SORUN YOK ✓" else "${reports.size} KAYIT",
            accent = if (reports.isEmpty()) Cd.Green else Cd.Red,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (t in Tab.entries) {
                val on = t == tab
                Text(
                    t.label, style = hudText(8, if (on) Cd.Obsidian else Cd.Cyan, FontWeight.Bold, mono = true),
                    modifier = Modifier
                        .background(if (on) Cd.Amber else Color.Transparent, RoundedCornerShape(3.dp))
                        .border(1.dp, if (on) Cd.Amber else Cd.Cyan.copy(alpha = 0.4f), RoundedCornerShape(3.dp))
                        .clickable(remember { MutableInteractionSource() }, null) { feedback.dial(); tab = t; selected = 0 }
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
        }
        if (size == 0) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    if (reports.isEmpty()) "Kayıtlı çökme, hata veya tasarım sorunu yok." else "Bu sekmede kayıt yok.",
                    style = hudText(10, Cd.Green, mono = true),
                )
            }
        } else {
            LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (tab == Tab.LOG) {
                    itemsIndexed(logLines) { i, l ->
                        val col = when (l.level) { LogLevel.ERROR -> Cd.Red; LogLevel.WARN -> Cd.Amber; LogLevel.OK -> Cd.Green; LogLevel.INFO -> Cd.Cyan }
                        Row(
                            Modifier.fillMaxWidth().rowBg(i == selected).clickable(remember { MutableInteractionSource() }, null) { selected = i; copyOne(i) }.padding(2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${l.time} ${l.source}: ${l.message}", style = hudText(8, col, mono = true),
                                modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            CopyChip()
                        }
                    }
                } else {
                    itemsIndexed(shown) { i, r ->
                        val sel = i == selected
                        Column(
                            Modifier.fillMaxWidth().rowBg(sel).clickable(remember { MutableInteractionSource() }, null) { selected = i; copyOne(i) }.padding(3.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(r.kind.label, style = hudText(8, r.kind.color(), FontWeight.Bold, mono = true))
                                Text(
                                    "${r.time}${if (r.count > 1) "  x${r.count}" else ""}  ${r.source}", style = hudText(8, Cd.TextDim, mono = true),
                                    modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                CopyChip()
                            }
                            Text(r.title, style = hudText(9, Cd.Text, mono = true), maxLines = if (sel) 3 else 1, overflow = TextOverflow.Ellipsis)
                            if (sel && r.detail.isNotBlank()) {
                                Text(r.detail.lines().take(4).joinToString("\n"), style = hudText(7, Cd.TextDim, mono = true), maxLines = 4, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            ActionChip("HEPSİNİ KOPYALA", Cd.Amber) { copyAll() }
            ActionChip("PAYLAŞ", Cd.Cyan) { shareText(context, allText()); feedback.button() }
            ActionChip("TEMİZLE", Cd.Red) { ErrorReporter.clear(); feedback.toggle(); info = "RAPORLAR TEMİZLENDİ" }
            Text(info ?: "", style = hudText(8, Cd.Green, mono = true), maxLines = 1, modifier = Modifier.weight(1f))
        }
        KeyHint("↑↓ seç · OK / dokun: bu kaydı kopyala · ←→ sekme")
    }
}

private fun Modifier.rowBg(sel: Boolean): Modifier =
    this.background(if (sel) Cd.Amber.copy(alpha = 0.14f) else Color(0xFF0B1A24), RoundedCornerShape(3.dp))
        .border(if (sel) 1.dp else 0.5.dp, if (sel) Cd.Amber else Cd.Cyan.copy(alpha = 0.22f), RoundedCornerShape(3.dp))

@Composable
private fun CopyChip() {
    Text(
        "KOPYALA", style = hudText(7, Cd.Cyan, FontWeight.Bold, mono = true),
        modifier = Modifier.border(0.8.dp, Cd.Cyan.copy(alpha = 0.55f), RoundedCornerShape(2.dp)).padding(horizontal = 3.dp, vertical = 1.dp),
    )
}

@Composable
private fun ActionChip(label: String, color: Color, onClick: () -> Unit) {
    Text(
        label, style = hudText(8, color, FontWeight.Bold, mono = true), maxLines = 1,
        modifier = Modifier
            .border(1.dp, color.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 3.dp),
    )
}
