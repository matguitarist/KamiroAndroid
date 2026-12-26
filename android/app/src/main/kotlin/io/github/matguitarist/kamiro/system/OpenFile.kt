package io.github.matguitarist.kamiro.system

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import io.github.matguitarist.androidlib.log.AppLog
import io.github.matguitarist.kamiro.BuildConfig
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.FileSignature
import io.github.matguitarist.kamiro.model.Kind
import java.io.File
import java.io.IOException

/** Hands files to other apps. */
object OpenFile {
    const val TEXT = "text/plain"
    private const val UNKNOWN = "application/octet-stream"

    /** The MIME type, from the extension, or from the first bytes when there is none. Reads the file: not on the main thread. */
    fun typeOf(item: FileItem): String {
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(item.extension)?.let { return it }
        if (item.kind == Kind.Text) return TEXT
        if (item.extension.isNotEmpty()) return UNKNOWN
        return try {
            File(item.path).inputStream().use { FileSignature.typeOf(it.readNBytes(FileSignature.LENGTH)) } ?: UNKNOWN
        } catch (_: IOException) {
            UNKNOWN
        }
    }

    /** Opens it in the usual app for [type], or lets the person pick one. False when no app takes it. */
    fun open(context: Context, item: FileItem, type: String, choose: Boolean = false): Boolean {
        // Nothing opens "unknown": without this, Android offers apps that then fail.
        if (type == UNKNOWN) return false
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(address(context, item), type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return start(context, if (choose) Intent.createChooser(view, null) else view)
    }

    fun share(context: Context, item: FileItem, type: String): Boolean {
        val address = address(context, item)
        val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, address)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(item.name, address)
        return start(context, Intent.createChooser(send, null))
    }

    fun copyText(context: Context, text: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, text))
    }

    private fun address(context: Context, item: FileItem): Uri =
        FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", File(item.path))

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (error: ActivityNotFoundException) {
        AppLog.i("Open", "No app for ${intent.type}: ${error.message}")
        false
    }
}
