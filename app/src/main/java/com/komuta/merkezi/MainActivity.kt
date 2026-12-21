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

        setContent {
            KomutaTheme { KomutaRoot(container, vm) }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshPermissions()
    }
}
