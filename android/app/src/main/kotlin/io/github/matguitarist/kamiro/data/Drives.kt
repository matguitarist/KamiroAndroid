package io.github.matguitarist.kamiro.data

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** An SD card or a USB drive that's plugged in. [isOpen]: Android lets Kamiro look in it. */
data class Drive(val path: String, val name: String, val isCard: Boolean, val isReadOnly: Boolean, val isOpen: Boolean, val room: Room)

/** The drives plugged in now. Android says when one comes or goes. */
class Drives(context: Context) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(StorageManager::class.java)
    private val plugged = MutableStateFlow(read())
    val all: StateFlow<List<Drive>> = plugged

    init {
        manager.registerStorageVolumeCallback(app.mainExecutor, object : StorageManager.StorageVolumeCallback() {
            override fun onStateChanged(volume: StorageVolume) = refresh()
        })
    }

    /** Their room changes without a word from Android. */
    fun refresh() = plugged.update { read() }

    private fun read(): List<Drive> = manager.storageVolumes.filter { !it.isPrimary && !it.isEmulated && it.state in USABLE }.mapNotNull { volume ->
        val folder = volume.directory ?: volume.uuid?.let { File("/storage/$it") } ?: return@mapNotNull null
        Drive(
            folder.path, volume.getDescription(app), isCard = "SD" in volume.getDescription(app),
            isReadOnly = volume.state == Environment.MEDIA_MOUNTED_READ_ONLY, isOpen = folder.canRead(), Room(folder.usableSpace, folder.totalSpace),
        )
    }

    private companion object {
        val USABLE = setOf(Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY)
    }
}
