package io.github.nexaris.sonae

import android.app.Application

class SonaeApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

val android.content.Context.appContainer: AppContainer
    get() = (applicationContext as SonaeApplication).container
