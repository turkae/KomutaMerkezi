package com.komuta.merkezi.ui.screens

import android.content.Context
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText
import kotlinx.coroutines.delay
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

// ---------------------------------------------------------------------------------------------
// NOT DEFTERİ: fiziksel klavyeyle yazılır, otomatik kaydedilir
// ---------------------------------------------------------------------------------------------

private const val NOTE_PREFS = "komuta_notes"
private const val NOTE_KEY = "note"

@Composable
fun NotepadScreen() {
    val context = LocalContext.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val prefs = remember { context.getSharedPreferences(NOTE_PREFS, Context.MODE_PRIVATE) }
    var text by remember { mutableStateOf(prefs.getString(NOTE_KEY, "") ?: "") }
    var cursor by remember { mutableIntStateOf(text.length) }
    var info by remember { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()
    var blink by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { while (true) { delay(480); blink = !blink } }
    LaunchedEffect(text) { prefs.edit().putString(NOTE_KEY, text).apply() }
    LaunchedEffect(text.length) { scroll.animateScrollTo(scroll.maxValue) }

    fun insert(s: String) {
        cursor = cursor.coerceIn(0, text.length)
        text = text.substring(0, cursor) + s + text.substring(cursor)
        cursor += s.length
    }
    OnDeckKey { key ->
        when (key) {
            is DeckKey.Text -> { deck.setKeyboardFocus(true); insert(key.value) }
            DeckKey.Enter -> { deck.setKeyboardFocus(true); insert("\n") }
            DeckKey.Backspace -> if (cursor > 0) {
                deck.setKeyboardFocus(true)
                text = text.removeRange(cursor - 1, cursor); cursor--
            }
            DeckKey.Left -> cursor = (cursor - 1).coerceAtLeast(0)
            DeckKey.Right -> cursor = (cursor + 1).coerceAtMost(text.length)
            DeckKey.Up -> {
                val ls = text.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0))
                cursor = if (ls < 0) 0 else {
                    val col = cursor - ls - 1
                    val ps = text.lastIndexOf('\n', (ls - 1).coerceAtLeast(0)).let { if (it == ls) -1 else it }
                    (ps + 1 + col).coerceAtMost(ls)
                }
            }
            DeckKey.Down -> {
                val ls = text.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0)).let { if (cursor == 0) -1 else it }
                val nl = text.indexOf('\n', cursor)
                if (nl >= 0) {
                    val col = cursor - ls - 1
                    val nn = text.indexOf('\n', nl + 1).let { if (it < 0) text.length else it }
                    cursor = (nl + 1 + col).coerceAtMost(nn)
                } else cursor = text.length
            }
            DeckKey.Esc -> deck.back()
            is DeckKey.Special -> when (key.name) {
                "DEL" -> if (cursor < text.length) { deck.setKeyboardFocus(true); text = text.removeRange(cursor, cursor + 1) }
                "TAB" -> { deck.setKeyboardFocus(true); insert("    ") }
                "HOME" -> cursor = text.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0)).let { if (cursor == 0 || it < 0) 0 else it + 1 }
                "END" -> cursor = text.indexOf('\n', cursor).let { if (it < 0) text.length else it }
                else -> {}
            }
            is DeckKey.Chord -> when (key.letter) {
                "c" -> { copyText(context, "Not", text); feedback.confirm(); info = "KOPYALANDI" }
                "x" -> { copyText(context, "Not", text); text = ""; cursor = 0; feedback.confirm(); info = "KESİLDİ" }
                "a" -> { cursor = text.length; info = "SON SATIRA GİDİLDİ" }
                "v" -> {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                    if (clip.isNotEmpty()) { deck.setKeyboardFocus(true); insert(clip); info = "YAPIŞTIRILDI" }
                }
                else -> {}
            }
            else -> {}
        }
    }
    val shown = text.substring(0, cursor.coerceIn(0, text.length)) + (if (blink) "▌" else " ") + text.substring(cursor.coerceIn(0, text.length))
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("NOT DEFTERİ", "${text.length} KARAKTER")
        Box(
            Modifier.weight(1f).fillMaxWidth().background(Color(0xFF030A10)).border(0.8.dp, Cd.Cyan.copy(alpha = 0.4f)).padding(6.dp)
                .verticalScroll(scroll),
        ) {
            Text(shown, style = hudText(12, Cd.Amber, mono = true))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            ToolChip("KOPYALA", Cd.Cyan) { copyText(context, "Not", text); feedback.confirm(); info = "KOPYALANDI" }
            ToolChip("PAYLAŞ", Cd.Amber) { shareText(context, text); feedback.button() }
            ToolChip("TEMİZLE", Cd.Red) { text = ""; cursor = 0; feedback.toggle(); info = "TEMİZLENDİ" }
            Text(info ?: "OTOMATİK KAYIT ✓", style = hudText(8, Cd.Green, mono = true), modifier = Modifier.weight(1f), maxLines = 1)
        }
        KeyHint("yaz · ←→↑↓ imleç · DEL/HOME/END · CTRL+C/V/X · ESC çık")
    }
}

@Composable
internal fun ToolChip(label: String, color: Color, onClick: () -> Unit) {
    Text(
        label, style = hudText(8, color, FontWeight.Bold, mono = true), maxLines = 1,
        modifier = Modifier
            .border(1.dp, color.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 3.dp),
    )
}

// ---------------------------------------------------------------------------------------------
// HESAP MAKİNESİ: rakamlar klavyeden yazılır, tuşlara da dokunulur
// ---------------------------------------------------------------------------------------------

/** + − × ÷ % ve unary eksili ifadeyi önceliklerle hesaplar. null = geçersiz / sıfıra bölme. */
internal fun evalExpression(src: String): Double? {
    val s = src.replace(" ", "")
    if (s.isEmpty()) return null
    var i = 0
    fun peek(): Char? = s.getOrNull(i)
    fun number(): Double? {
        val st = i
        while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
        if (st == i) return null
        return s.substring(st, i).toDoubleOrNull()
    }
    fun factor(): Double? {
        var sign = 1.0
        while (peek() == '-' || peek() == '+') { if (peek() == '-') sign = -sign; i++ }
        var v = number() ?: return null
        while (peek() == '%') { v /= 100.0; i++ }
        return sign * v
    }
    fun term(): Double? {
        var v = factor() ?: return null
        while (peek() == '×' || peek() == '÷') {
            val op = s[i++]
            val r = factor() ?: return null
            if (op == '÷') { if (r == 0.0) return null; v /= r } else v *= r
        }
        return v
    }
    fun expr(): Double? {
        var v = term() ?: return null
        while (peek() == '+' || peek() == '-') {
            val op = s[i++]
            val r = term() ?: return null
            v = if (op == '+') v + r else v - r
        }
        return v
    }
    val r = expr()
    return if (i == s.length && r != null && r.isFinite()) r else null
}

internal fun formatNumber(v: Double): String {
    val bd = BigDecimal(v).round(MathContext(12, RoundingMode.HALF_UP)).stripTrailingZeros()
    val plain = bd.toPlainString()
    return if (plain.length > 16) "%.6e".format(v) else plain
}

@Composable
fun CalculatorScreen() {
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    var expr by remember { mutableStateOf("") }
    var history by remember { mutableStateOf(listOf<String>()) }
    var error by remember { mutableStateOf(false) }
    val live = evalExpression(expr)

    fun append(ch: String) {
        error = false
        val last = expr.lastOrNull()
        val isOp = ch in listOf("+", "-", "×", "÷")
        expr = when {
            isOp && expr.isEmpty() && ch != "-" -> expr
            isOp && last != null && last in "+-×÷" && ch != "-" -> expr.dropLast(1) + ch
            ch == "." && expr.takeLastWhile { it.isDigit() || it == '.' }.contains('.') -> expr
            expr.length >= 40 -> expr
            else -> expr + ch
        }
    }
    fun equals() {
        val r = evalExpression(expr)
        if (r == null) {
            if (expr.isNotEmpty()) { error = true; feedback.reject() }
            return
        }
        val out = formatNumber(r)
        history = (history + "$expr = $out").takeLast(4)
        expr = out
        feedback.confirm()
    }
    fun backspace() { error = false; expr = expr.dropLast(1) }
    fun clear() { error = false; expr = "" }
    fun press(label: String) {
        feedback.keyTap()
        when (label) {
            "C" -> clear()
            "⌫" -> backspace()
            "=" -> equals()
            "±" -> expr = if (expr.startsWith("-")) expr.drop(1) else if (expr.isNotEmpty()) "-$expr" else expr
            "%" -> if (expr.isNotEmpty() && expr.last().isDigit()) expr += "%"
            else -> append(label)
        }
    }

    OnDeckKey { key ->
        when (key) {
            is DeckKey.Text -> {
                deck.setKeyboardFocus(true)
                when (val v = key.value.lowercase()) {
                    in "0123456789".map { it.toString() } -> append(v)
                    ".", "," -> append(".")
                    "-" -> append("-")
                    "+" -> append("+")
                    "*", "x" -> append("×")
                    "/" -> append("÷")
                    "%" -> press("%")
                    "c" -> clear()
                    else -> {}
                }
            }
            DeckKey.Enter -> equals()
            DeckKey.Backspace -> backspace()
            DeckKey.Esc -> deck.back()
            else -> {}
        }
    }

    Row(Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ScreenHeader("HESAP MAKİNESİ")
            Column(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF030A10)).border(0.8.dp, Cd.Cyan.copy(alpha = 0.4f)).padding(6.dp)) {
                for (h in history) Text(h, style = hudText(8, Cd.TextDim, mono = true), maxLines = 1)
                Box(Modifier.weight(1f))
                Text(expr.ifEmpty { "0" }, style = hudText(15, if (error) Cd.Red else Cd.Amber, FontWeight.Bold, mono = true), maxLines = 2, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
                Text(
                    if (error) "GEÇERSİZ İŞLEM" else if (live != null && expr.any { it in "+-×÷%" && expr.indexOf(it) > 0 }) "= ${formatNumber(live)}" else " ",
                    style = hudText(10, if (error) Cd.Red else Cd.Cyan, mono = true), maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth(),
                )
            }
            KeyHint("0-9 · - · Shift+4 + · * × · Shift+7 ÷ · Shift+5 % · C sil · ENTER =")
        }
        val rows = listOf(
            listOf("C", "⌫", "%", "÷"), listOf("7", "8", "9", "×"), listOf("4", "5", "6", "-"),
            listOf("1", "2", "3", "+"), listOf("±", "0", ".", "="),
        )
        Column(Modifier.weight(0.9f).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            for (r in rows) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (k in r) {
                        val col = when (k) { "=" -> Cd.Green; "C", "⌫" -> Cd.Red; "÷", "×", "-", "+", "%" -> Cd.Cyan; else -> Cd.Amber }
                        Box(
                            Modifier.weight(1f).fillMaxSize()
                                .background(col.copy(alpha = if (k == "=") 0.28f else 0.10f), RoundedCornerShape(3.dp))
                                .border(1.dp, col.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
                                .clickable(remember { MutableInteractionSource() }, null) { press(k) },
                            contentAlignment = Alignment.Center,
                        ) { Text(k, style = hudText(13, col, FontWeight.Bold, mono = true)) }
                    }
                }
            }
        }
    }
}
