package com.komuta.merkezi.ui.screens.permissions

import android.provider.Settings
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.komuta.merkezi.data.hardware.PermissionGroup
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.screens.DeckViewModel
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText

/** Cyberdeck temalı Türkçe izin yöneticisi (Android 12–16+ akışları için). */
@Composable
fun PermissionScreen(vm: DeckViewModel) {
    val c = LocalContainer.current
    val feedback = LocalFeedback.current
    val tick by vm.permissionTick.collectAsState()
    val caps = remember(tick) { c.capabilities.snapshot() }
    val allGranted = remember(tick) { c.permissions.allGranted }

    Box(Modifier.fillMaxSize().background(Cd.Obsidian.copy(alpha = 0.97f))) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().padding(18.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("İZİN YÖNETİCİSİ", style = hudText(24, Cd.Amber, FontWeight.Black, glow = 1f), letterSpacing = 3.sp)
            Text(
                "Komuta Merkezi gerçek donanımla çalışır. Aşağıdaki izinler yalnızca ilgili modüller için kullanılır; veri cihazdan çıkmaz.",
                style = hudText(13, Cd.TextDim),
            )
            for (group in PermissionGroup.entries) {
                val ok = c.permissions.isGranted(group) && tick >= 0
                Column(
                    Modifier.fillMaxWidth()
                        .background(Cd.Panel2, RoundedCornerShape(8.dp))
                        .border(1.2.dp, if (ok) Cd.Green.copy(alpha = 0.8f) else Cd.Amber, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(group.title, style = hudText(15, Cd.Cyan, FontWeight.Bold))
                        Text(if (ok) "● VERİLDİ" else "○ EKSİK", style = hudText(12, if (ok) Cd.Green else Cd.Amber, mono = true))
                    }
                    Text(group.reason, style = hudText(12, Cd.Text))
                }
            }
            Column(
                Modifier.fillMaxWidth().background(Cd.Panel2, RoundedCornerShape(8.dp)).border(1.dp, Cd.Cyan.copy(alpha = 0.4f), RoundedCornerShape(8.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("SİSTEM RADYOLARI", style = hudText(14, Cd.Cyan, FontWeight.Bold))
                RadioRow("Bluetooth", caps.hasBle, caps.bluetoothOn, Settings.ACTION_BLUETOOTH_SETTINGS)
                RadioRow("NFC", caps.hasNfc, caps.nfcOn, Settings.ACTION_NFC_SETTINGS)
                RadioRow("WiFi", caps.hasWifi, caps.wifiOn, Settings.ACTION_WIFI_SETTINGS)
                RadioRow("Konum servisi (WiFi/BLE için)", true, caps.locationOn, Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            }
            MetalAction("İZİNLERİ VER", Cd.Amber, filled = true) {
                feedback.button()
                vm.permissionRequester?.invoke()
            }
            MetalAction("UYGULAMA AYARLARINI AÇ", Cd.Cyan, filled = false) {
                feedback.button()
                vm.settingsOpener?.invoke(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            }
            if (allGranted) {
                MetalAction("DEVAM ET ▶", Cd.Green, filled = true) { feedback.confirm(); vm.permissionsDone(false) }
            } else {
                MetalAction("ATLA — sınırlı modda devam et", Cd.TextDim, filled = false) { feedback.button(); vm.permissionsDone(true) }
                Text(
                    "Atlanırsa WiFi/Bluetooth/Flipper modülleri izin isteyecektir. İzinleri Sistem > İzin Yöneticisi'nden sonra verebilirsiniz.",
                    style = hudText(11, Cd.TextDim), textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun RadioRow(name: String, present: Boolean, on: Boolean, action: String) {
    val deck = LocalDeck.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(name, style = hudText(12, Cd.Text))
        when {
            !present -> Text("YOK", style = hudText(12, Cd.TextDim, mono = true))
            on -> Text("● AÇIK", style = hudText(12, Cd.Green, mono = true))
            else -> Text(
                "○ KAPALI — AÇ",
                style = hudText(12, Cd.Amber, mono = true),
                modifier = Modifier.clickable(remember { MutableInteractionSource() }, null) { deck.settingsOpener?.invoke(action) },
            )
        }
    }
}

@Composable
private fun MetalAction(text: String, color: Color, filled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth()
            .background(if (filled) color.copy(alpha = 0.18f) else Color.Transparent, RoundedCornerShape(8.dp))
            .border(1.6.dp, color, RoundedCornerShape(8.dp))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick)
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = hudText(15, color, FontWeight.Bold))
    }
}
