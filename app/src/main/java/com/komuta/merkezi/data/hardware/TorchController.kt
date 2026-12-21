package com.komuta.merkezi.data.hardware

import android.content.Context
import android.hardware.camera2.CameraManager
import com.komuta.merkezi.data.log.LogBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class TorchMode(val label: String) { OFF("KAPALI"), ON("AÇIK"), STROBE("STROBE"), SOS("SOS") }

data class TorchState(val available: Boolean, val mode: TorchMode = TorchMode.OFF, val lit: Boolean = false, val message: String? = null)

/** Gerçek kamera flaşı: CameraManager.setTorchMode, strobe ve SOS (mors) modları. */
class TorchController(
    context: Context,
    private val scope: CoroutineScope,
    private val log: LogBus,
    private val caps: HardwareCapabilities,
) {
    private val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val cameraId: String? = caps.flashCameraId()
    private val _state = MutableStateFlow(TorchState(cameraId != null, message = if (cameraId == null) "Bu cihazda flaş yok" else null))
    val state: StateFlow<TorchState> = _state.asStateFlow()
    private var job: Job? = null

    private fun set(on: Boolean): Boolean {
        val id = cameraId ?: return false
        return try {
            cm.setTorchMode(id, on)
            _state.value = _state.value.copy(lit = on, message = null)
            true
        } catch (e: Exception) {
            com.komuta.merkezi.data.log.ErrorReporter.error("FENER", "Flaş açılamadı: ${e.message}", e)
            _state.value = _state.value.copy(mode = TorchMode.OFF, lit = false, message = "Flaş kullanılamıyor: ${e.message ?: "kamera meşgul"}")
            false
        }
    }

    fun apply(mode: TorchMode) {
        job?.cancel()
        if (cameraId == null) return
        _state.value = _state.value.copy(mode = mode)
        log.info("FENER", "Mod: ${mode.label}")
        when (mode) {
            TorchMode.OFF -> set(false)
            TorchMode.ON -> set(true)
            TorchMode.STROBE -> job = scope.launch {
                while (isActive) {
                    if (!set(true)) break
                    delay(70)
                    set(false)
                    delay(70)
                }
            }
            TorchMode.SOS -> job = scope.launch {
                val unit = 180L
                while (isActive) {
                    for (symbol in "...---...") {
                        if (!set(true)) return@launch
                        delay(if (symbol == '.') unit else unit * 3)
                        set(false)
                        delay(unit)
                    }
                    delay(unit * 6)
                }
            }
        }
    }

    fun off() = apply(TorchMode.OFF)
}
