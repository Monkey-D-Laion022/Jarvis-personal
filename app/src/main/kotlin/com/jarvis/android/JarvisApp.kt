package com.jarvis.android

import android.app.Application
import com.jarvis.android.core.AppContainer
import com.jarvis.android.core.CrashReporter

class JarvisApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
        container = AppContainer(this)
    }
}
