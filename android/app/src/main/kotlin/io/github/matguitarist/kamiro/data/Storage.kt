package io.github.matguitarist.kamiro.data

import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.FileObserver
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.annotation.StringRes
import io.github.matguitarist.kamiro.R
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import java.io.File
import java.io.IOException

/** Room on a storage, in bytes, as Android's own Storage page counts it. */
data class Room(val free: Long, val total: Long)

/** A folder Home offers. The person picks their own from S-034. */
enum class DefaultPin(@param:StringRes val label: Int, private val folder: String) {
    Downloads(R.string.pin_downloads, Environment.DIRECTORY_DOWNLOADS),
    Pictures(R.string.pin_pictures, Environment.DIRECTORY_PICTURES),
    Documents(R.string.pin_documents, Environment.DIRECTORY_DOCUMENTS),
    Music(R.string.pin_music, Environment.DIRECTORY_MUSIC);

    val path: String get() = "${Storage.home}/$folder"
}

object Storage {
    /** The phone's shared storage: /storage/emulated/0. */
    val home: String get() = Environment.getExternalStorageDirectory().path

    /** Whether "All files access" is on. */
    fun isOpen(): Boolean = Environment.isExternalStorageManager()

    /** Kamiro's own page of "All files access" in Android's settings. */
    fun accessSettings(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", context.packageName, null))

    fun room(context: Context): Room? = try {
        val stats = context.getSystemService(StorageStatsManager::class.java)
        Room(stats.getFreeBytes(StorageManager.UUID_DEFAULT), stats.getTotalBytes(StorageManager.UUID_DEFAULT))
    } catch (_: IOException) {
        null
    }

    fun pins(): List<DefaultPin> = DefaultPin.entries.filter { File(it.path).isDirectory }

    /** Something was added, removed, renamed or written in the folder at [path] itself. */
    fun changes(path: String): Flow<Unit> = callbackFlow {
        val observer = object : FileObserver(File(path), CREATE or DELETE or MOVED_FROM or MOVED_TO or CLOSE_WRITE or ATTRIB) {
            override fun onEvent(event: Int, name: String?) {
                trySend(Unit)
            }
        }
        observer.startWatching()
        awaitClose { observer.stopWatching() }
    }.conflate()
}
