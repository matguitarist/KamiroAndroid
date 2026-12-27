package io.github.matguitarist.kamiro.work

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import io.github.matguitarist.androidlib.log.AppLog
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.MainActivity
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.ui.runningTitle
import io.github.matguitarist.kamiro.ui.runningDetail
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps a long transfer going when Kamiro isn't on screen, with its progress in a notification. */
class TransferService : Service() {
    private val scope = MainScope()
    private var following: Job? = null
    private var awake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val work = (application as KamiroApp).work
        if (intent?.action == STOP) {
            work.stop()
            if (following != null) return START_NOT_STICKY
        }
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.transfers), NotificationManager.IMPORTANCE_LOW))
        startForeground(ID, notification(work.running.value, false), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (following == null) following = scope.launch { follow(work) }
        return START_NOT_STICKY
    }

    private suspend fun follow(work: FileWork) {
        awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Kamiro:transfer").apply { acquire(LONGEST) }
        while (true) {
            val running = work.running.value ?: break
            getSystemService(NotificationManager::class.java).notify(ID, notification(running, work.question.value != null))
            delay(1_000)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(running: Running?, asking: Boolean): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(this, 0, Intent(this, TransferService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val part = running?.progress?.part
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_transfer)
            .setContentTitle(running?.let { runningTitle(resources, it) } ?: getString(R.string.app_name))
            .setContentText(
                if (asking) getString(R.string.needs_answer)
                else running?.let { runningDetail(this, it, SystemClock.elapsedRealtime() - it.since) },
            )
            .setProgress(100, ((part ?: 0f) * 100).toInt(), part == null)
            .setContentIntent(open)
            .addAction(0, getString(R.string.stop), stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
    }

    /** Android gives this kind of service six hours a day; the transfer goes on for as long as Kamiro does. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        AppLog.w("Work", "Android's time for transfers is used up")
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        awake?.let { if (it.isHeld) it.release() }
    }

    companion object {
        private const val CHANNEL = "transfers"
        private const val ID = 1
        private const val STOP = "stop"
        private const val LONGEST = 6 * 60 * 60 * 1000L

        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, TransferService::class.java))
            } catch (error: ForegroundServiceStartNotAllowedException) {
                // Kamiro left the screen within half a second: the transfer runs without a notification.
                AppLog.w("Work", "No notification for this transfer", error)
            }
        }
    }
}
