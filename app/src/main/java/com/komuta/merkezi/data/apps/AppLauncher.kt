package com.komuta.merkezi.data.apps

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.komuta.merkezi.data.log.LogBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PhoneApp(val label: String, val packageName: String)

/**
 * Telefondaki uygulamaları listeler ve başlatır. (Android, başka bir uygulamayı kendi ekranına gömmeye üçüncü taraf
 * uygulamalara izin vermez: sanal ekrana başlatma "Permission Denial" ile reddedilir.)
 */
class AppLauncher(private val context: Context, private val log: LogBus) {
    private val pm = context.packageManager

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
}
