package com.komuta.merkezi.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.data.hardware.BleDevice
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.MonoLine
import com.komuta.merkezi.ui.components.cyberdeck.Notice
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.components.cyberdeck.moveSelection
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin

/** Gerçek BLE taraması + canlı dönen cyan radar (referans görsel 1000188216.jpg). */
@Composable
fun BluetoothScreen(startBonded: Boolean = false) {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val state by c.bleRadar.state.collectAsState()
    val granted = rememberPermission { c.permissions.bluetoothGranted }
    var selected by remember { mutableIntStateOf(0) }
    var showBonded by remember { mutableStateOf(startBonded) }
    val angle = remember { Animatable(0f) }
    val devicesNow by rememberUpdatedState(state.devices)
    val listState = rememberLazyListState()
    val bonded = remember(showBonded, granted) { if (granted) c.bleRadar.bondedDevices() else emptyList() }

    DisposableEffect(granted, showBonded) {
        if (granted && !showBonded) c.bleRadar.start() else c.bleRadar.stop()
        onDispose { c.bleRadar.stop() }
    }
    LaunchedEffect(Unit) {
        while (true) {
            angle.snapTo(0f)
            if (devicesNow.isNotEmpty()) feedback.radar()
            angle.animateTo(360f, tween(3000, easing = LinearEasing))
        }
    }
    LaunchedEffect(selected, state.devices.size) {
        if (state.devices.isNotEmpty()) listState.animateScrollToItem(selected.coerceIn(0, state.devices.size - 1))
    }

    OnDeckKey { key ->
        when (key) {
            DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, if (showBonded) bonded.size else state.devices.size)
            DeckKey.Right -> if (!startBonded) { showBonded = true; selected = 0 }
            DeckKey.Left -> if (showBonded && !startBonded) { showBonded = false; selected = 0 } else deck.back()
            DeckKey.Ok -> {
                if (showBonded) { /* bilgi amaçlı liste: bağlanma Flipper/Uygulama Yöneticisi üzerinden */ }
                else if (!granted) deck.permissionRequester?.invoke()
                else if (state.scanning) c.bleRadar.stop() else c.bleRadar.start()
            }
            else -> {}
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        ScreenHeader(if (showBonded) "BLUETOOTH · KAYITLI CİHAZLAR" else "BLUETOOTH", if (showBonded) "${bonded.size} CİHAZ" else if (state.scanning) "TARANIYOR" else "DURDU", Cd.Cyan)
        if (showBonded) {
            if (!granted) PermissionNotice("Bluetooth")
            else if (bonded.isEmpty()) Notice("Telefonda eşleşmiş Bluetooth cihazı yok", Cd.TextDim)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                itemsIndexed(bonded) { i, d ->
                    Column(
                        Modifier.fillMaxWidth().background(if (i == selected) Cd.Amber.copy(alpha = 0.14f) else Color(0xFF0B1A24), RoundedCornerShape(3.dp))
                            .clickable(remember { MutableInteractionSource() }, null) { selected = i }.padding(6.dp),
                    ) {
                        Text(d.name, style = hudText(11, Cd.Cyan, FontWeight.Bold, mono = true))
                        Text("${d.address}  ·  ${d.typeLabel}", style = hudText(9, Cd.TextDim, mono = true))
                    }
                }
            }
            KeyHint("↑↓ seç · ◀ taramaya dön")
            return@Column
        }
        if (!granted) PermissionNotice("Bluetooth taraması")
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(112.dp)) {
                        val r = size.minDimension / 2f
                        val ctr = center
                        // ızgara
                        for (i in 1..4) drawCircle(Cd.Cyan.copy(alpha = 0.45f), r * i / 4f, ctr, style = Stroke(if (i == 4) 2.2f else 1f))
                        drawLine(Cd.Cyan.copy(alpha = 0.35f), Offset(ctr.x - r, ctr.y), Offset(ctr.x + r, ctr.y), 1f)
                        drawLine(Cd.Cyan.copy(alpha = 0.35f), Offset(ctr.x, ctr.y - r), Offset(ctr.x, ctr.y + r), 1f)
                        // tarama kolu
                        if (state.scanning) {
                            rotate(angle.value, ctr) {
                                drawCircle(
                                    Brush.sweepGradient(
                                        0f to Color.Transparent, 0.80f to Color.Transparent, 1f to Cd.Cyan.copy(alpha = 0.55f), center = ctr,
                                    ),
                                    r, ctr,
                                )
                                drawLine(Cd.Cyan, ctr, Offset(ctr.x + r, ctr.y), 2f)
                            }
                        }
                        // cihaz noktaları: açı = MAC'ten türetilmiş sabit; yarıçap = tahmini mesafe (log ölçek)
                        state.devices.forEachIndexed { i, d ->
                            val a = Math.toRadians((d.address.hashCode().toLong() and 0x7FFFFFFF) % 360.0)
                            val rr = (ln(1.0 + d.distanceM) / ln(1.0 + 20.0)).coerceIn(0.06, 0.96).toFloat() * r
                            val p = ctr + Offset(cos(a).toFloat(), sin(a).toFloat()) * rr
                            val sel = i == selected
                            drawCircle((if (sel) Cd.Amber else Cd.Cyan).copy(alpha = 0.3f), if (sel) 8f else 6f, p)
                            drawCircle(if (sel) Cd.Amber else Cd.Cyan, if (sel) 3.5f else 2.6f, p)
                        }
                    }
                    Icon(Icons.Filled.Bluetooth, null, tint = Cd.Cyan, modifier = Modifier.size(22.dp))
                }
                Text(
                    when {
                        !granted -> "İzin gerekli"
                        state.message != null -> state.message!!
                        state.devices.isEmpty() -> if (state.scanning) "Cihaz bekleniyor" else "Tarama durdu — OK ile başlat"
                        else -> "${state.devices.size} cihaz bulundu"
                    },
                    style = hudText(10, Cd.Cyan), textAlign = TextAlign.Center, modifier = Modifier.width(112.dp),
                )
            }
            LazyColumn(Modifier.weight(1f).fillMaxHeight(), state = listState, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                itemsIndexed(state.devices) { i, d -> BleRow(d, i == selected) { selected = i } }
            }
        }
        KeyHint("↑↓ seç · OK tarama aç/kapa · SAĞ kayıtlı cihazlar")
    }
}

@Composable
private fun BleRow(d: BleDevice, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (selected) Cd.Amber.copy(alpha = 0.14f) else Color(0xFF0B1A24), RoundedCornerShape(3.dp))
            .border(if (selected) 1.dp else 0.5.dp, if (selected) Cd.Amber else Cd.Cyan.copy(alpha = 0.25f), RoundedCornerShape(3.dp))
            .clickable(remember { MutableInteractionSource() }, null) { onClick() }
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(d.name, style = hudText(11, Cd.Text, FontWeight.SemiBold), maxLines = 1, modifier = Modifier.weight(1f))
            Text("${d.rssi}dBm ~${"%.1f".format(d.distanceM)}m", style = hudText(9, Cd.Cyan, mono = true))
        }
        MonoLine("${d.address}${if (d.connectable) "  BAĞLANILABİLİR" else ""}${d.manufacturerId?.let { "  ÜRT:0x%04X".format(it) } ?: ""}", Cd.TextDim, 8)
    }
}

