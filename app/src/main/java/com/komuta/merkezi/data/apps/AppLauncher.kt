package com.komuta.merkezi.data.apps

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.view.Surface
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.komuta.merkezi.data.log.LogBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class PhoneApp(val label: String, val packageName: String)

enum class MirrorState { Idle, Starting, Live, Failed }

data class MirrorStatus(val state: MirrorState = MirrorState.Idle, val app: PhoneApp? = null, val message: String? = null)

/**
 * Telefondaki uygulamaları listeler, başlatır ve gerçek bir Android sanal ekranına (VirtualDisplay) çıkarıp
 * Cyberdeck ekranına yansıtır. Yansıtma salt görüntüdür: sistem, başka uygulamaya dokunuş enjekte etmeye izin vermez.
 */
class AppLauncher(private val context: Context, private val log: LogBus) {
    private val pm = context.packageManager

    private val _status = MutableStateFlow(MirrorStatus())
    val status: StateFlow<MirrorStatus> = _status.asStateFlow()

    private var display: VirtualDisplay? = null
    private var surface: Surface? = null

    suspend fun list(): List<PhoneApp> = withContext(Dispatchers.IO) {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(intent, 0)
            .map { PhoneApp(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    suspend fun icon(app: PhoneApp, px: Int = 96): ImageBitmap? = withContext(Dispatchers.IO) {
        try {
            val d = pm.getApplicationIcon(app.packageName)
            val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            d.setBounds(0, 0, px, px)
            d.draw(c)
            bmp.asImageBitmap()
        } catch (_: Exception) {
            null
        }
    }

    /** Uygulamayı telefonda normal olarak açar. */
    fun openOnPhone(app: PhoneApp): Boolean {
        val i = pm.getLaunchIntentForPackage(app.packageName) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(i)
            log.ok("UYGULAMA", "${app.label} telefonda açıldı")
            true
        } catch (e: Exception) {
            log.error("UYGULAMA", "Açılamadı: ${e.message}")
            false
        }
    }

    /** Uygulamayı sanal ekranda başlatır; görüntü [texture]'a akar. */
    fun startMirror(app: PhoneApp, texture: SurfaceTexture, width: Int, height: Int, dpi: Int) {
        stopMirror(keepStatus = true)
        _status.value = MirrorStatus(MirrorState.Starting, app)
        try {
            texture.setDefaultBufferSize(width, height)
            val s = Surface(texture)
            surface = s
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
            val vd = dm.createVirtualDisplay("komuta-${app.packageName}", width, height, dpi, s, flags)
                ?: throw IllegalStateException("sanal ekran oluşturulamadı")
            display = vd
            val intent = pm.getLaunchIntentForPackage(app.packageName) ?: throw IllegalStateException("uygulama başlatılamıyor")
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            val opts = ActivityOptions.makeBasic().setLaunchDisplayId(vd.display.displayId)
            context.startActivity(intent, opts.toBundle())
            _status.value = MirrorStatus(MirrorState.Live, app)
            log.ok("YANSITMA", "${app.label} sanal ekranda başlatıldı (${width}x$height)")
        } catch (e: Exception) {
            stopMirror(keepStatus = true)
            _status.value = MirrorStatus(MirrorState.Failed, app, e.message ?: e.javaClass.simpleName)
            log.error("YANSITMA", "Başarısız: ${e.message}")
        }
    }

    fun stopMirror(keepStatus: Boolean = false) {
        try { display?.release() } catch (_: Exception) {}
        try { surface?.release() } catch (_: Exception) {}
        display = null
        surface = null
        if (!keepStatus) _status.value = MirrorStatus()
    }
}
