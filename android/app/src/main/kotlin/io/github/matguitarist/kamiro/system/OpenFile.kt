package io.github.matguitarist.kamiro.system

import java.nio.file.Files
import io.github.matguitarist.kamiro.server.pathOf
import io.github.matguitarist.kamiro.server.ServerPath
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
    const val UNKNOWN = "application/octet-stream"

    /** The MIME type, from the extension, or from the first bytes when there is none. Reads the file: not on the main thread. */
    fun typeOf(item: FileItem): String {
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(item.extension)?.let { return it }
        if (item.kind == Kind.Text) return TEXT
        if (item.extension.isNotEmpty()) return UNKNOWN
        return try {
            Files.newInputStream(pathOf(item.path)).use { FileSignature.typeOf(it.readNBytes(FileSignature.LENGTH)) } ?: UNKNOWN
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

    /** Hands an APK to Android's installer, which asks first. */
    fun install(context: Context, apk: File): Boolean = start(
        context,
        Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", apk), "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )

    /** Offers the files to other apps. False when Android can't take that many at once. */
    fun share(context: Context, items: List<FileItem>, type: String): Boolean {
        val addresses = items.mapTo(ArrayList()) { address(context, it) }
        val send = if (addresses.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, addresses.first())
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, addresses)
        send.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(items.first().name, addresses.first()).apply { addresses.drop(1).forEach { addItem(ClipData.Item(it)) } }
        return try {
            start(context, Intent.createChooser(send, null))
        } catch (error: RuntimeException) {
            // Android limits what one app hands to another: thousands of addresses don't fit.
            AppLog.w("Open", "Can't share ${items.size} files at once", error)
            false
        }
    }

    /** The files, lent to the app that asked for them. */
    fun lending(context: Context, items: List<FileItem>): Intent {
        val addresses = items.map { address(context, it) }
        val answer = Intent().addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        answer.clipData = ClipData.newRawUri(null, addresses.first()).apply { addresses.drop(1).forEach { addItem(ClipData.Item(it)) } }
        return if (addresses.size == 1) answer.setData(addresses.first()) else answer
    }

    /** Only Android may eject a drive: this is its page for it. */
    fun eject(context: Context) {
        if (!start(context, Intent(Settings.ACTION_MEMORY_CARD_SETTINGS))) start(context, Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
    }

    fun copyText(context: Context, text: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, text))
    }

    private fun address(context: Context, item: FileItem): Uri =
        if (ServerPath.isOne(item.path)) ServerProvider.address(item.path)
        else FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", File(item.path))

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (error: ActivityNotFoundException) {
        AppLog.i("Open", "No app for ${intent.type}: ${error.message}")
        false
    }
}
