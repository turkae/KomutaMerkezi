package com.komuta.merkezi.ui.screens

import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.komuta.merkezi.domain.DeckKey
import com.komuta.merkezi.security.LockManager
import com.komuta.merkezi.ui.components.cyberdeck.KeyHint
import com.komuta.merkezi.ui.components.cyberdeck.LocalContainer
import com.komuta.merkezi.ui.components.cyberdeck.LocalDeck
import com.komuta.merkezi.ui.components.cyberdeck.LocalFeedback
import com.komuta.merkezi.ui.components.cyberdeck.Notice
import com.komuta.merkezi.ui.components.cyberdeck.OnDeckKey
import com.komuta.merkezi.ui.components.cyberdeck.ScreenHeader
import com.komuta.merkezi.ui.components.cyberdeck.moveSelection
import com.komuta.merkezi.ui.theme.Cd
import com.komuta.merkezi.ui.theme.hudText

private enum class PinStage { Menu, Old, New, Confirm }

/** Parmak izi (BiometricPrompt) ve PIN (Keystore AES-256-GCM) yönetimi. */
@Composable
fun SecurityScreen() {
    val c = LocalContainer.current
    val deck = LocalDeck.current
    val feedback = LocalFeedback.current
    val bioOn by c.lock.biometricEnabled.collectAsState()
    val hasPin by c.lock.hasPin.collectAsState()
    val kbFocus by deck.keyboardFocus.collectAsState()
    val tick by deck.permissionTick.collectAsState()

    var selected by remember { mutableIntStateOf(0) }
    var stage by remember { mutableStateOf(PinStage.Menu) }
    var entry by remember { mutableStateOf("") }
    var firstPin by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var statusOk by remember { mutableStateOf(true) }
    val count = 3

    fun say(msg: String, ok: Boolean) { status = msg; statusOk = ok }

    fun cancel() {
        stage = PinStage.Menu; entry = ""; firstPin = ""
        deck.setKeyboardFocus(false)
    }

    // ESC / klavye yakınlaşması kapanınca PIN akışı iptal edilir.
    LaunchedEffect(kbFocus) { if (!kbFocus && stage != PinStage.Menu) { cancel(); say("PIN DEĞİŞTİRME İPTAL", false) } }

    fun startPinFlow() {
        entry = ""; firstPin = ""
        stage = if (hasPin) PinStage.Old else PinStage.New
        deck.setKeyboardFocus(true)
    }

    fun submit() {
        when (stage) {
            PinStage.Old -> if (c.lock.verifyPin(entry)) { entry = ""; stage = PinStage.New; feedback.confirm() }
                else { entry = ""; feedback.lockError(); say("ESKİ ŞİFRE HATALI", false) }
            PinStage.New -> if (entry.length < 4) { feedback.reject(); say("EN AZ 4 HANE", false) }
                else { firstPin = entry; entry = ""; stage = PinStage.Confirm; feedback.confirm() }
            PinStage.Confirm -> if (entry != firstPin) { entry = ""; firstPin = ""; stage = PinStage.New; feedback.lockError(); say("ŞİFRELER UYUŞMUYOR", false) }
                else if (c.lock.setPin(entry)) {
                    cancel(); feedback.confirm(); say("YENİ ŞİFRE AES-256-GCM İLE KAYDEDİLDİ", true)
                    c.log.ok("KİLİT", "Şifre değiştirildi")
                } else { feedback.reject(); say("KEYSTORE HATASI", false) }
            PinStage.Menu -> {}
        }
    }

    fun toggleBio() {
        if (bioOn) {
            c.lock.setBiometricEnabled(false); feedback.toggle(); say("PARMAK İZİ GİRİŞİ KAPALI", true)
        } else if (c.lock.biometricAvailable) {
            c.lock.setBiometricEnabled(true); feedback.toggle(); say("PARMAK İZİ GİRİŞİ AÇIK", true)
        } else {
            feedback.reject()
            say(c.lock.biometricStatusText() + " — ayarlara yönlendiriliyor", false)
            deck.settingsOpener?.invoke(if (Build.VERSION.SDK_INT >= 30) Settings.ACTION_BIOMETRIC_ENROLL else Settings.ACTION_SECURITY_SETTINGS)
        }
    }

    fun testBio() {
        if (!c.lock.biometricAvailable) { feedback.reject(); say(c.lock.biometricStatusText(), false); return }
        deck.biometricLauncher?.invoke { r ->
            when (r) {
                LockManager.BioResult.Success -> { feedback.bioOk(); say("PARMAK İZİ DOĞRULANDI", true) }
                LockManager.BioResult.Mismatch -> { feedback.lockError(true); say("PARMAK İZİ EŞLEŞMEDİ", false) }
                LockManager.BioResult.Cancelled -> say("TEST İPTAL", false)
                is LockManager.BioResult.Error -> { feedback.reject(); say(r.message.uppercase(), false) }
            }
        }
    }

    OnDeckKey { key ->
        if (stage == PinStage.Menu) {
            when (key) {
                DeckKey.Up, DeckKey.Down -> selected = moveSelection(key, selected, count)
                DeckKey.Ok, DeckKey.Enter, DeckKey.Right, DeckKey.Left -> when (selected) {
                    0 -> toggleBio()
                    1 -> testBio()
                    2 -> startPinFlow()
                }
                else -> {}
            }
        } else {
            when (key) {
                is DeckKey.Text -> if (key.value.length == 1 && key.value[0].isDigit() && entry.length < 8) entry += key.value
                DeckKey.Backspace -> entry = entry.dropLast(1)
                DeckKey.Enter, DeckKey.Ok -> submit()
                else -> {}
            }
        }
    }

    @Composable
    fun Row3(i: Int, label: String, value: String) {
        val sel = i == selected && stage == PinStage.Menu
        Row(
            Modifier.fillMaxWidth()
                .border(if (sel) 1.2.dp else 0.6.dp, if (sel) Cd.Amber else Cd.Cyan.copy(alpha = 0.3f))
                .padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = hudText(11, if (sel) Cd.Amber else Cd.Text, FontWeight.SemiBold))
            Text(value, style = hudText(11, Cd.Cyan, mono = true))
        }
    }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ScreenHeader("GÜVENLİK", null)
        // tick okunuyor: izin/ayar ekranından dönüşte sensör durumu yenilenir
        val sensor = remember(tick, bioOn) { c.lock.biometricStatusText() }
        Row3(0, "PARMAK İZİ GİRİŞİ", if (bioOn) "AÇIK" else "KAPALI")
        Row3(1, "PARMAK İZİNİ TEST ET", "SENSÖR: $sensor")
        Row3(2, if (hasPin) "ŞİFREYİ DEĞİŞTİR" else "ŞİFRE BELİRLE", "AES-256-GCM")
        when (stage) {
            PinStage.Menu -> {}
            else -> {
                val prompt = when (stage) {
                    PinStage.Old -> "ESKİ ŞİFREYİ GİRİN"
                    PinStage.New -> "YENİ ŞİFRE (4-8 HANE)"
                    else -> "YENİ ŞİFREYİ TEKRARLAYIN"
                }
                Notice(prompt, Cd.Amber)
                Text(
                    (0 until 8).joinToString(" ") { if (it < entry.length) "●" else "·" },
                    style = hudText(18, Cd.Cyan, mono = true, glow = 0.6f),
                )
            }
        }
        if (status.isNotEmpty()) Notice(status, if (statusOk) Cd.Green else Cd.Red)
        KeyHint(if (stage == PinStage.Menu) "↑↓ seç · OK uygula" else "rakam gir · ⏎ onayla · ESC iptal")
    }
}
