package io.github.matguitarist.kamiro

import android.app.Application
import io.github.matguitarist.androidlib.log.AppLog
import io.github.matguitarist.kamiro.data.Settings

class KamiroApp : Application() {
    lateinit var settings: Settings
        private set

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this, logcatTag = if (BuildConfig.DEBUG) "Kamiro" else null)
        settings = Settings(this)
    }
}
