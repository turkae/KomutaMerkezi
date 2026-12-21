package com.komuta.merkezi

import android.app.Application
import com.komuta.merkezi.di.AppContainer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class KomutaApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        installCrashRecorder()
        container = AppContainer(this)
        container.sound.prepare()
    }

    /** Beklenmeyen çökmeyi dosyaya yazar; sonraki açılışta ekranda gösterilir (tanı için). */
    private fun installCrashRecorder() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val stamp = SimpleDateFormat("dd.MM HH:mm:ss", Locale.US).format(Date())
                File(filesDir, CRASH_FILE).writeText("$stamp  [${t.name}]\n" + e.stackTraceToString().take(3500))
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(t, e)
        }
    }

    companion object {
        const val CRASH_FILE = "last_crash.txt"
    }
}
