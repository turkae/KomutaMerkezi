package com.komuta.merkezi

import android.app.Application
import com.komuta.merkezi.di.AppContainer
import com.komuta.merkezi.data.log.ErrorReporter

class KomutaApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        ErrorReporter.init(this)
        installCrashRecorder()
        container = AppContainer(this)
        container.sound.prepare()
    }

    /** Beklenmeyen çökmeyi kalıcı hata kaydına yazar; sonraki açılışta ekranda gösterilir. */
    private fun installCrashRecorder() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { ErrorReporter.recordCrash(t.name, e) } catch (_: Throwable) {}
            previous?.uncaughtException(t, e)
        }
    }

}
