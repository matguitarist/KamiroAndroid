package io.github.matguitarist.kamiro.system

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import io.github.matguitarist.androidlib.log.AppLog
import io.github.matguitarist.kamiro.BuildConfig
import io.github.matguitarist.kamiro.data.OpenedFile
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.server.ServerPath
import io.github.matguitarist.kamiro.server.pathOf
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.Files

/** Lends a file of a server to the app that opens it, read as it goes. Only the files Kamiro hands over, and only to read. */
class ServerProvider : ContentProvider() {
    override fun onCreate() = true

    private fun path(uri: Uri) = ServerPath.SCHEME + uri.path.orEmpty().trimStart('/')

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Only to read")
        return try {
            OpenedFile.read(path(uri))
        } catch (error: IOException) {
            AppLog.w("Server", "A file couldn't be lent", error)
            throw FileNotFoundException(error.message)
        }
    }

    override fun getType(uri: Uri): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(FileItem.extensionOf(uri.lastPathSegment.orEmpty())) ?: OpenFile.UNKNOWN

    override fun query(uri: Uri, columns: Array<String>?, where: String?, values: Array<String>?, order: String?): Cursor {
        val wanted = (columns ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).filter { it == OpenableColumns.DISPLAY_NAME || it == OpenableColumns.SIZE }
        val answer = MatrixCursor(wanted.toTypedArray(), 1)
        answer.addRow(wanted.map { if (it == OpenableColumns.DISPLAY_NAME) uri.lastPathSegment else try { Files.size(pathOf(path(uri))) } catch (_: IOException) { null } })
        return answer
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, where: String?, which: Array<String>?): Int = throw UnsupportedOperationException()
    override fun delete(uri: Uri, where: String?, which: Array<String>?): Int = throw UnsupportedOperationException()

    companion object {
        fun address(path: String): Uri =
            Uri.Builder().scheme("content").authority("${BuildConfig.APPLICATION_ID}.server").path("/" + path.removePrefix(ServerPath.SCHEME)).build()
    }
}
