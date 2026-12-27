package io.github.matguitarist.kamiro

import android.app.Application
import io.github.matguitarist.androidlib.log.AppLog
import io.github.matguitarist.kamiro.data.FolderSizes
import io.github.matguitarist.kamiro.data.Settings
import io.github.matguitarist.kamiro.data.Thumbnails
import io.github.matguitarist.kamiro.work.FileWork

class KamiroApp : Application() {
    lateinit var settings: Settings
        private set
    lateinit var work: FileWork
        private set
    lateinit var thumbnails: Thumbnails
        private set
    val sizes = FolderSizes()

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this, logcatTag = if (BuildConfig.DEBUG) "Kamiro" else null)
        settings = Settings(this)
        thumbnails = Thumbnails(this)
        // A folder that Kamiro moves or renames keeps its view.
        work = FileWork(this) { from, to -> settings.changeViews { it.moved(from, to) } }
    }
}
