package io.github.matguitarist.kamiro

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.SystemClock
import io.github.matguitarist.androidlib.log.AppLog
import io.github.matguitarist.androidlib.shell.AppLock
import io.github.matguitarist.kamiro.data.Drives
import io.github.matguitarist.kamiro.data.FolderSizes
import io.github.matguitarist.kamiro.data.OpenedFile
import io.github.matguitarist.kamiro.data.Servers
import io.github.matguitarist.kamiro.data.Settings
import io.github.matguitarist.kamiro.data.Thumbnails
import io.github.matguitarist.kamiro.data.Updates
import io.github.matguitarist.kamiro.model.LockRule
import io.github.matguitarist.kamiro.work.FileWork
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class KamiroApp : Application() {
    lateinit var settings: Settings
        private set
    lateinit var work: FileWork
        private set
    lateinit var thumbnails: Thumbnails
        private set
    lateinit var drives: Drives
        private set
    lateinit var servers: Servers
        private set
    lateinit var updates: Updates
        private set
    val sizes = FolderSizes()

    private lateinit var lock: LockRule
    private val closed = MutableStateFlow(false)
    /** Nothing shows before the person says who they are. */
    val isLocked: StateFlow<Boolean> = closed

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this, logcatTag = if (BuildConfig.DEBUG) "Kamiro" else null)
        settings = Settings(this)
        updates = Updates(this, settings)
        drives = Drives(this)
        OpenedFile.init(this)
        servers = Servers(this)
        thumbnails = Thumbnails(this) { servers.isNear }
        work = FileWork(this, onMoved = settings::moved, onSent = settings::sentTo, drives, servers) { settings.trashDays.value }
        MainScope().launch { work.changed.collect(sizes::changed) }
        lock = LockRule(settings.appLock.value, SystemClock::elapsedRealtime)
        closed.value = lock.isLocked
        registerActivityLifecycleCallbacks(Coming())
    }

    fun unlock() {
        lock.unlock()
        closed.value = false
    }

    /** Kamiro is out of sight when none of its pages is started. */
    private inner class Coming : ActivityLifecycleCallbacks {
        private var started = 0

        override fun onActivityStarted(activity: Activity) {
            if (started++ > 0) return
            lock.comeBack(settings.appLock.value)
            closed.value = lock.isLocked
        }

        override fun onActivityStopped(activity: Activity) {
            // Typing a PIN on Kamiro's own question isn't leaving, nor is turning the phone.
            if (--started == 0 && !AppLock.isOwnPrompt() && !activity.isChangingConfigurations) lock.leave()
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }
}
