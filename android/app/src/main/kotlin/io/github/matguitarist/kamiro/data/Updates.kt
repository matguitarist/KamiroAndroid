package io.github.matguitarist.kamiro.data

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import io.github.matguitarist.androidlib.download.Download
import io.github.matguitarist.androidlib.download.DownloadException
import io.github.matguitarist.androidlib.download.DownloadOptions
import io.github.matguitarist.androidlib.download.GitHubRelease
import io.github.matguitarist.androidlib.download.ReleaseVersion
import io.github.matguitarist.androidlib.download.RetryPolicy
import io.github.matguitarist.androidlib.log.AppLog
import io.github.matguitarist.kamiro.BuildConfig
import io.github.matguitarist.kamiro.model.UpdateRule
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** A newer Kamiro, on its GitHub page. */
data class Update(val version: String, val notes: String, val url: String, val size: Long, val sha256: String) {
    fun saved(): String =
        JSONObject().put("version", version).put("notes", notes).put("url", url).put("size", size).put("sha256", sha256).toString()

    companion object {
        fun of(saved: String): Update? = try {
            JSONObject(saved).run { Update(getString("version"), getString("notes"), getString("url"), getLong("size"), getString("sha256")) }
        } catch (_: JSONException) {
            null
        }
    }
}

enum class UpdateProblem { CantAsk, CantDownload, NoRoom, NotOurs }

data class UpdateState(
    val found: Update? = null,
    val isAsking: Boolean = false,
    /** The last answer had nothing newer. */
    val isLatest: Boolean = false,
    /** From 0 to 1, while it downloads. */
    val progress: Float? = null,
    /** Downloaded and checked, for Android to install. */
    val ready: File? = null,
    val problem: UpdateProblem? = null,
)

/**
 * Looks for a newer Kamiro on GitHub, once a day at most by itself, and downloads it when the person says so. Only the
 * request goes out: nothing about the person, the phone or its files. Android asks before it installs anything.
 */
class Updates(context: Context, private val settings: Settings) {
    private val app = context.applicationContext
    private val folder = File(app.cacheDir, "updates")
    private val scope = MainScope()
    private var download: Job? = null

    /** Where a test copy looks instead (tools/test-android.py): the release's package can't replace it. */
    private var feed: String? = null

    private val state = MutableStateFlow(
        UpdateState(settings.updateFound?.let(Update::of)?.takeIf { ReleaseVersion.isNewer(it.version, BuildConfig.VERSION_NAME) }),
    )
    val now: StateFlow<UpdateState> = state

    init {
        // What the last update left. The one still waiting is kept, so it isn't downloaded twice.
        scope.launch(Dispatchers.IO) {
            val waiting = state.value.found?.let(::fileOf)
            folder.listFiles()?.forEach { if (it != waiting) it.delete() }
        }
    }

    /** Home is on screen: asks if a day has passed, and says nothing if that fails. */
    fun look() {
        if (feed == null && BuildConfig.APPLICATION_ID != RELEASE) return
        if (settings.autoUpdates.value && UpdateRule.isDue(settings.updateNext, System.currentTimeMillis())) ask(byHand = false)
    }

    fun ask(byHand: Boolean = true) {
        if (state.value.isAsking) return
        state.update { it.copy(isAsking = true, problem = null) }
        scope.launch {
            val time = System.currentTimeMillis()
            try {
                val release = feed?.let { GitHubRelease.latestAt(it, options = ASKING) } ?: GitHubRelease.latest("matguitarist", "KamiroAndroid", options = ASKING)
                val found = if (release.isNewerThan(BuildConfig.VERSION_NAME)) updateOf(release) else null
                settings.updateFound = found?.saved()
                settings.updateNext = time + UpdateRule.DAY
                state.update { it.copy(found = found, isAsking = false, isLatest = found == null) }
                AppLog.i("Updates", "The latest is ${release.version}")
            } catch (error: IOException) {
                settings.updateNext = time + UpdateRule.HOUR
                state.update { it.copy(isAsking = false, problem = UpdateProblem.CantAsk.takeIf { byHand }) }
                AppLog.i("Updates", "Can't ask for the latest: ${error.message}")
            }
        }
    }

    /** Without a SHA-256 to check it against, it isn't offered. */
    private suspend fun updateOf(release: GitHubRelease): Update {
        val apk = release.asset("Kamiro.apk") ?: throw IOException("${release.tag} has no Kamiro.apk")
        val sha256 = release.checksum(apk, ASKING) ?: throw IOException("${release.tag} has no SHA-256")
        return Update(release.version, release.notes, apk.url, apk.size, sha256)
    }

    fun download() {
        val update = state.value.found ?: return
        if (download?.isActive == true) return
        state.update { it.copy(progress = 0f, ready = null, problem = null) }
        download = scope.launch {
            val problem = try {
                val file = Download.file(update.url, fileOf(update), update.sha256, DownloadOptions(AGENT)) { got ->
                    state.update { if (it.progress == null) it else it.copy(progress = got.fraction ?: it.progress) }
                }
                if (withContext(Dispatchers.IO) { isOurs(file) }) {
                    state.update { it.copy(progress = null, ready = file) }
                    return@launch
                }
                file.delete()
                UpdateProblem.NotOurs
            } catch (error: IOException) {
                AppLog.w("Updates", "Can't download ${update.version}", error)
                when (error) {
                    is DownloadException.Storage -> UpdateProblem.NoRoom
                    is DownloadException.ChecksumMismatch -> UpdateProblem.NotOurs
                    else -> UpdateProblem.CantDownload
                }
            }
            state.update { it.copy(progress = null, problem = problem) }
        }
    }

    fun stop() {
        download?.cancel()
        state.update { it.copy(progress = null, ready = null, problem = null) }
    }

    /** Android has the file now. */
    fun handedOver() = state.update { it.copy(ready = null) }

    /** For test copies: asks [url], at once. */
    fun useFeed(url: String) {
        feed = url
        settings.updateNext = 0
        settings.setLaterUpdate(null)
    }

    private fun fileOf(update: Update) = File(folder, "Kamiro-${update.version}.apk")

    /** A newer Kamiro, signed with the same key. Android checks it too, but only says "App not installed". */
    private fun isOurs(file: File): Boolean {
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
        val new = app.packageManager.getPackageArchiveInfo(file.path, flags)
        val mine = app.packageManager.getPackageInfo(app.packageName, flags)
        val isOurs = new != null && new.packageName == mine.packageName && new.longVersionCode > mine.longVersionCode && new.signers() == mine.signers()
        if (!isOurs) AppLog.w("Updates", "Not an update of this app: ${new?.packageName} ${new?.longVersionCode}")
        return isOurs
    }

    private fun PackageInfo.signers() = signingInfo?.apkContentsSigners?.toSet()

    private companion object {
        const val RELEASE = "io.github.matguitarist.kamiro"
        const val AGENT = "Kamiro/${BuildConfig.VERSION_NAME} (Android)"
        val ASKING = DownloadOptions(AGENT, retry = RetryPolicy.None)
    }
}
