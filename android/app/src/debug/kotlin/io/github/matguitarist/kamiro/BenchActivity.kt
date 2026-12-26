package io.github.matguitarist.kamiro

import android.app.Activity
import android.os.Bundle
import android.system.Os
import android.system.OsConstants
import android.provider.MediaStore
import android.util.Log
import android.view.WindowManager
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.system.measureNanoTime

/** Times the ways to read a folder on a real phone, through Android's storage layer. Results go to logcat, KamiroBench. */
class BenchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val folder = File(intent.getStringExtra("path") ?: return finish())
        val ways = mapOf<String, (File) -> Long>(
            "names only" to { f -> f.list()!!.size.toLong() },
            "listFiles, 3 questions each" to { f -> f.listFiles()!!.sumOf { (if (it.isDirectory) 1 else 0) + it.length() + it.lastModified() } },
            "list, Os.stat" to { f ->
                f.list()!!.sumOf { val s = Os.stat("${f.path}/$it"); (if (OsConstants.S_ISDIR(s.st_mode)) 1 else 0) + s.st_size + s.st_mtime }
            },
            "directory stream, readAttributes" to { f ->
                Files.newDirectoryStream(f.toPath()).use { all ->
                    all.sumOf { p: Path ->
                        val a = Files.readAttributes(p, BasicFileAttributes::class.java)
                        (if (a.isDirectory) 1 else 0) + a.size() + a.lastModifiedTime().toMillis()
                    }
                }
            },
            "list, Os.stat on 8 threads" to { f ->
                val names = f.list()!!
                val pool = Executors.newFixedThreadPool(8)
                names.toList().chunked(names.size / 32 + 1).map { part ->
                    pool.submit(Callable { part.sumOf { Os.stat("${f.path}/$it").st_size } })
                }.sumOf { it.get() }.also { pool.shutdown() }
            },
            "Android's index" to { f ->
                val relative = f.path.removePrefix("/storage/emulated/0/").removePrefix("/sdcard/") + "/"
                contentResolver.query(
                    MediaStore.Files.getContentUri("external"),
                    arrayOf("_display_name", "_size", "date_modified", "format"),
                    "relative_path = ?", arrayOf(relative), null,
                )!!.use { c -> var n = 0L; while (c.moveToNext()) { c.getString(0); c.getLong(1); c.getLong(2); c.getInt(3); n++ }; Log.i("KamiroBench", "index has $n"); n }
            },
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        thread {
            repeat(4) { round ->
                ways.forEach { (name, read) ->
                    val took = runCatching { measureNanoTime { read(folder) } / 1_000_000 }
                    Log.i("KamiroBench", "round $round | $name | ${took.getOrNull() ?: took.exceptionOrNull()} ms")
                }
            }
            Log.i("KamiroBench", "done")
            finish()
        }
    }
}
