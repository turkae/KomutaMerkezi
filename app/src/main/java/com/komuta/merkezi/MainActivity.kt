package com.komuta.merkezi

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.komuta.merkezi.ui.screens.DeckViewModel
import com.komuta.merkezi.ui.screens.KomutaRoot
import com.komuta.merkezi.ui.theme.KomutaTheme

class MainActivity : FragmentActivity() {

    private val container by lazy { (application as KomutaApp).container }

    private val vm: DeckViewModel by viewModels {
        viewModelFactory { initializer { DeckViewModel(container) } }
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.refreshPermissions() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        vm.permissionRequester = {
            val missing = container.permissions.missingPermissions()
            if (missing.isEmpty()) vm.refreshPermissions() else permissionLauncher.launch(missing.toTypedArray())
        }
        vm.biometricLauncher = { callback ->
            container.lock.authenticate(this, "KOMUTA MERKEZİ", "Parmak izinizi okutun", callback)
        }
        vm.settingsOpener = { action ->
            val intent = Intent(action).apply {
                if (action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS) data = Uri.parse("package:$packageName")
            }
            try {
                startActivity(intent)
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        }

        hideSystemBars()
        val crashFile = java.io.File(filesDir, KomutaApp.CRASH_FILE)
        val lastCrash = if (crashFile.exists()) runCatching { crashFile.readText() }.getOrNull() else null
        if (lastCrash != null) crashFile.delete()

        setContent {
            KomutaTheme {
                var report by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(lastCrash) }
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                    KomutaRoot(container, vm)
                    report?.let { CrashReport(it) { report = null } }
                }
            }
        }
    }

    /** Tam ekran: durum çubuğu ve gezinme çubuğu gizli (kenardan kaydırınca geçici görünür). */
    private fun hideSystemBars() {
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        val ctl = androidx.core.view.WindowInsetsControllerCompat(window, window.decorView)
        ctl.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ctl.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onResume() {
        super.onResume()
        vm.refreshPermissions()
    }
}

@androidx.compose.runtime.Composable
private fun CrashReport(text: String, onClose: () -> Unit) {
    androidx.compose.foundation.layout.Column(
        androidx.compose.ui.Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Color(0xF206090E))
            .padding(20.dp)
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        androidx.compose.material3.Text(
            "SON ÇÖKME RAPORU", color = androidx.compose.ui.graphics.Color(0xFFFF2A4B),
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
        )
        androidx.compose.material3.Text(
            "Uygulama beklenmedik şekilde kapanmıştı. Bu metni geliştiriciye iletin.",
            color = androidx.compose.ui.graphics.Color(0xFFFFB000), fontSize = 12.sp, modifier = androidx.compose.ui.Modifier.padding(vertical = 8.dp),
        )
        androidx.compose.material3.Text(
            text, color = androidx.compose.ui.graphics.Color(0xFFE6EDF3), fontSize = 9.sp,
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            modifier = androidx.compose.ui.Modifier.weight(1f).verticalScroll(androidx.compose.foundation.rememberScrollState()),
        )
        androidx.compose.material3.Button(onClick = onClose) { androidx.compose.material3.Text("KAPAT") }
    }
}
