package com.komuta.merkezi

import android.app.Application
import com.komuta.merkezi.di.AppContainer

class KomutaApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.sound.prepare()
    }
}
