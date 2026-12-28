package io.github.matguitarist.kamiro.data

import io.github.matguitarist.kamiro.server.Trouble
import io.github.matguitarist.kamiro.server.ServerTrouble
import io.github.matguitarist.kamiro.server.ServerPath
import io.github.matguitarist.kamiro.server.pathOf
import android.content.ContentResolver
import android.database.ContentObserver
import android.database.Cursor
import android.database.SQLException
import android.net.Uri
import android.provider.MediaStore
import io.github.matguitarist.androidlib.log.AppLog
import io.github.matguitarist.kamiro.model.FileItem
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.DirectoryIteratorException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.NotDirectoryException
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

sealed interface FolderContents {
    data class Items(val items: List<FileItem>) : FolderContents
    data object Closed : FolderContents
    data object Gone : FolderContents
    /** On a server Kamiro can't get into. */
    data class Out(val why: Trouble) : FolderContents
}

object FolderReader {
    /** What's in the folder at [path], hidden items too, straight from the storage. */
    fun read(path: String): FolderContents = try {
        Files.newDirectoryStream(pathOf(path)).use { children ->
            FolderContents.Items(children.mapNotNull(::item))
        }
    } catch (_: NoSuchFileException) {
        FolderContents.Gone
    } catch (_: NotDirectoryException) {
        FolderContents.Gone
    } catch (_: AccessDeniedException) {
        FolderContents.Closed
    } catch (error: ServerTrouble) {
        AppLog.w("Folder", "The server: ${error.why}", error)
        FolderContents.Out(error.why)
    } catch (error: IOException) {
        AppLog.w("Folder", "Can't read $path", error)
        FolderContents.Closed
    } catch (error: DirectoryIteratorException) {
        AppLog.w("Folder", "Stopped reading $path", error)
        FolderContents.Closed
    }

    /** One item, or null when it went away since the folder was listed. */
    fun item(child: Path): FileItem? {
        val facts = try {
            Files.readAttributes(child, BasicFileAttributes::class.java)
        } catch (_: IOException) {
            // A link to nowhere still shows, as itself.
            try {
                Files.readAttributes(child, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            } catch (_: IOException) {
                return null
            }
        }
        return FileItem(
            path = child.toString(),
            name = child.fileName.toString(),
            isFolder = facts.isDirectory,
            size = if (facts.isDirectory) 0 else facts.size(),
            modified = facts.lastModifiedTime().toMillis(),
        )
    }

    /** How many items the folder holds, or null when it can't be read. */
    fun count(path: String, hidden: Boolean): Int? = if (ServerPath.isOne(path)) null else java.io.File(path).list()?.count { hidden || !it.startsWith(".") }
}

/**
 * Android's own index of files. It lists 10,000 files in about 0.1 s where the storage takes a second (measured on the
 * Pixel 7 Pro, docs/research), but it can lag behind and leaves folders out. So it only fills the wait: what's shown in
 * the end always comes from the storage.
 */
class FileIndex(private val resolver: ContentResolver, private val home: String) {
    /** The folder as the index knows it; empty when it doesn't know it. */
    fun list(path: String): List<FileItem> {
        if (path != home && !path.startsWith("$home/")) return emptyList()
        val relative = path.removePrefix(home).trim('/') + "/"
        val columns = arrayOf(
            MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED, FORMAT,
        )
        return try {
            resolver.query(
                uri, columns,
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ?", arrayOf(relative), null,
            )?.use { row ->
                buildList {
                    while (row.moveToNext()) {
                        val name = row.getString(0) ?: continue
                        val isFolder = row.getInt(3) == FOLDER
                        add(FileItem("$path/$name", name, isFolder, if (isFolder) 0 else row.getLong(1), row.getLong(2) * 1000))
                    }
                }
            }.orEmpty()
        } catch (error: RuntimeException) {
            AppLog.w("Index", "The file index didn't answer", error)
            emptyList()
        }
    }

    /** Everything it knows, in pages, the last changed first. The first page is short, to show something at once. */
    suspend fun all(each: suspend (List<FileItem>) -> Unit) {
        try {
            query(null, null)?.use { row ->
                var page = ArrayList<FileItem>()
                var size = FIRST
                while (row.moveToNext()) {
                    page += item(row) ?: continue
                    if (page.size < size) continue
                    each(page)
                    page = ArrayList()
                    size = PAGE
                }
                each(page)
            }
        } catch (error: SQLException) {
            AppLog.w("Index", "The file index didn't answer", error)
        }
    }

    /** What arrived or changed after [millis]. */
    fun since(millis: Long): List<FileItem> = try {
        val from = (millis / 1000).toString()
        query("${MediaStore.MediaColumns.DATE_ADDED} >= ? OR ${MediaStore.MediaColumns.DATE_MODIFIED} >= ?", arrayOf(from, from))
            ?.use { row -> buildList { while (row.moveToNext()) item(row)?.let(::add) } }.orEmpty()
    } catch (error: RuntimeException) {
        AppLog.w("Index", "The file index didn't answer", error)
        emptyList()
    }

    /** Something changed somewhere on the phone. */
    fun changes(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        resolver.registerContentObserver(uri, true, observer)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }.conflate()

    private fun query(where: String?, values: Array<String>?): Cursor? = resolver.query(
        uri,
        arrayOf(
            MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED, FORMAT,
            MediaStore.MediaColumns.DATE_ADDED,
        ),
        where, values, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC",
    )

    private fun item(row: Cursor): FileItem? {
        val path = row.getString(0)?.takeIf { it.startsWith("$home/") } ?: return null
        val isFolder = row.getInt(3) == FOLDER
        return FileItem(
            path, path.substringAfterLast('/'), isFolder, if (isFolder) 0 else row.getLong(1), row.getLong(2) * 1000, row.getLong(4) * 1000,
        )
    }

    private companion object {
        val uri: Uri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        const val FIRST = 1_000
        const val PAGE = 4_000

        // The index's own column for what an item is; MTP's code for a folder.
        const val FORMAT = "format"
        const val FOLDER = 0x3001
    }
}
