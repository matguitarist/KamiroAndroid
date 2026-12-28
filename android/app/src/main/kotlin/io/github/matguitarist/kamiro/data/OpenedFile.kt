package io.github.matguitarist.kamiro.data

import android.graphics.pdf.PdfRenderer
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.system.ErrnoException
import android.system.OsConstants
import io.github.matguitarist.kamiro.server.ServerFile
import io.github.matguitarist.kamiro.server.ServerFiles
import io.github.matguitarist.kamiro.server.ServerPath
import java.io.File
import java.io.IOException

/** Opens a file for the parts of Android that read pictures, videos and PDFs, wherever it is. Not for the main thread. */
object OpenedFile {
    private lateinit var storage: StorageManager

    fun init(context: Context) {
        storage = context.getSystemService(StorageManager::class.java)
    }

    fun read(path: String): ParcelFileDescriptor {
        if (!ServerPath.isOne(path)) return ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
        val file = ServerFiles.reading(ServerPath.of(path))
        // One thread for each file: a slow one doesn't hold up the others.
        val thread = HandlerThread("server-file").apply { start() }
        return try {
            storage.openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, Far(file, thread), Handler(thread.looper))
        } catch (error: IOException) {
            file.close()
            thread.quitSafely()
            throw error
        }
    }

    fun pdf(path: String): PdfRenderer {
        val file = read(path)
        return try {
            PdfRenderer(file)
        } catch (error: Exception) {
            runCatching { file.close() }
            throw error
        }
    }

    /** Android asks for small parts, one after the other: they come from bigger ones, the last two kept. */
    private class Far(private val file: ServerFile, private val thread: HandlerThread) : ProxyFileDescriptorCallback() {
        private class Part(val number: Long, val bytes: ByteArray, val count: Int)

        private val parts = ArrayDeque<Part>()

        override fun onGetSize(): Long = file.size

        override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
            var done = 0
            while (done < size && offset + done < file.size) {
                val at = offset + done
                val part = part(at / PART)
                val inside = (at % PART).toInt()
                val count = minOf(size - done, part.count - inside)
                if (count <= 0) break
                part.bytes.copyInto(data, done, inside, inside + count)
                done += count
            }
            return done
        }

        private fun part(number: Long): Part {
            parts.firstOrNull { it.number == number }?.let { return it }
            val bytes = ByteArray(PART)
            var have = 0
            try {
                while (have < PART) {
                    val count = file.read(bytes, number * PART + have, have, PART - have)
                    if (count <= 0) break
                    have += count
                }
            } catch (error: IOException) {
                throw ErrnoException("read", OsConstants.EIO, error)
            }
            if (parts.size == KEPT) parts.removeFirst()
            return Part(number, bytes, have).also(parts::addLast)
        }

        override fun onRelease() {
            file.close()
            thread.quitSafely()
        }
    }

    private const val PART = 1 shl 19
    private const val KEPT = 2
}
