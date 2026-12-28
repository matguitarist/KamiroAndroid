package io.github.matguitarist.kamiro

import io.github.matguitarist.kamiro.data.FolderSizes
import io.github.matguitarist.kamiro.model.Facts
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.FolderView
import io.github.matguitarist.kamiro.model.FolderViews
import io.github.matguitarist.kamiro.model.IconSize
import io.github.matguitarist.kamiro.model.Preview
import io.github.matguitarist.kamiro.model.ShownAs
import io.github.matguitarist.kamiro.model.SortBy
import io.github.matguitarist.kamiro.model.TextFile
import io.github.matguitarist.kamiro.model.Upright
import java.nio.file.Files
import java.time.LocalDateTime
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val HOME = "/phone"

class FolderViewsTest {
    private val views = FolderViews(HOME)
    private val bySize = FolderView(SortBy.Size, reversed = true, foldersOnTop = false, shownAs = ShownAs.Icons, iconSize = IconSize.Huge)

    @Test fun picturesStartAsIconsOthersAsAList() {
        assertEquals(ShownAs.Icons, views.of("$HOME/Pictures").shownAs)
        assertEquals(ShownAs.Icons, views.of("$HOME/DCIM/Camera").shownAs)
        assertEquals(ShownAs.List, views.of("$HOME/Download").shownAs)
        assertEquals("only the phone's own", ShownAs.List, views.of("$HOME/Download/Pictures").shownAs)
        assertEquals(ShownAs.List, views.of(HOME).shownAs)
    }

    @Test fun eachFolderKeepsItsOwn() {
        val changed = views.with("$HOME/A", bySize)
        assertEquals(bySize, changed.of("$HOME/A"))
        assertEquals(FolderView(), changed.of("$HOME/A/Sub"))
        assertEquals(FolderView(), changed.without("$HOME/A").of("$HOME/A"))
    }

    @Test fun hiddenFilesShowEverywhereOrNowhere() {
        val changed = views.with("$HOME/A", FolderView(showHidden = true))
        assertTrue(changed.of("$HOME/B").showHidden)
        assertTrue(changed.of("$HOME/Pictures").showHidden)
    }

    @Test fun oneFoldersViewBecomesTheDefault() {
        val changed = views.with("$HOME/A", bySize).withDefault("$HOME/A")
        assertEquals(bySize, changed.of("$HOME/B"))
        assertEquals(bySize, changed.of("$HOME/A"))
        assertEquals("pictures keep what suits them", FolderViews.PICTURES, changed.of("$HOME/Pictures"))
        val fromPictures = views.with("$HOME/Pictures", bySize).withDefault("$HOME/Pictures")
        assertEquals(bySize, fromPictures.of("$HOME/Pictures"))
        assertEquals(bySize, fromPictures.of("$HOME/B"))
    }

    @Test fun aMovedFolderKeepsItsViewAndThoseInside() {
        val moved = views.with("$HOME/A", bySize).with("$HOME/A/Sub", bySize).with("$HOME/AB", bySize).moved("$HOME/A", "$HOME/Z/New")
        assertEquals(setOf("$HOME/Z/New", "$HOME/Z/New/Sub", "$HOME/AB"), moved.own.keys)
    }

    @Test fun isReadBackAsItWasSaved() {
        assertEquals(bySize, FolderView.of(bySize.saved()))
        assertNull(FolderView.of("nonsense"))
        assertNull(FolderView.of("Name,false,true,Carousel,Medium"))
    }

    @Test fun foldersSortByTheirMeasuredSize() {
        fun folder(name: String) = FileItem("$HOME/$name", name, true, 0, 0)
        val weights = mapOf("$HOME/a" to 5L, "$HOME/b" to 50L)
        val items = listOf(folder("a"), folder("b"), FileItem("$HOME/c", "c", false, 20, 0))
        val order = FolderView(SortBy.Size, foldersOnTop = false).arrange(items, size = { weights[it.path] ?: it.size })
        assertEquals(listOf("b", "c", "a"), order.map { it.name })
    }
}

class FolderSizesTest {
    @get:Rule val temp = TemporaryFolder()

    private fun fill(name: String, bytes: Int) = temp.root.resolve(name).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(bytes)) }

    @Test fun addsUpWhatsInsideWithoutFollowingLinks() = runBlocking {
        fill("A/one", 10); fill("A/Sub/two", 20); fill("Else/big", 1_000)
        Files.createSymbolicLink(temp.root.toPath().resolve("A/link"), temp.root.toPath().resolve("Else"))
        Files.createSymbolicLink(temp.root.toPath().resolve("A/loop"), temp.root.toPath().resolve("A"))
        val size = FolderSizes().measure("${temp.root}/A")!!
        assertEquals(30L, size.bytes)
        assertEquals(1, size.folders)
        assertEquals(false, size.partial)
    }

    @Test(timeout = 5_000) fun aChangeOnAServerIsNothingToMeasure() {
        FolderSizes().changed(listOf("smb://tower/Media/one.txt", "/storage/emulated/0/one.txt", ""))
    }

    @Test fun saysWhenPartOfItIsClosed() = runBlocking {
        fill("A/one", 10); fill("A/Closed/two", 20)
        val closed = temp.root.resolve("A/Closed")
        closed.setReadable(false)
        try {
            assertTrue(FolderSizes().measure("${temp.root}/A")!!.partial)
            assertNull(FolderSizes().measure(closed.path))
        } finally {
            closed.setReadable(true)
        }
    }

    @Test fun restsTenTimesWhatTheLastMeasureTook() = runBlocking {
        fill("A/one", 10)
        var clock = 0L
        // The clock moves by 100 each time it's read: a measure takes 200, between its start and its end.
        val sizes = FolderSizes { clock.also { clock += 100 } }
        assertEquals(10L, sizes.measure("${temp.root}/A")!!.bytes)
        fill("A/two", 5)
        clock = 1_000
        assertEquals("too soon", 10L, sizes.measure("${temp.root}/A")!!.bytes)
        clock = 5_000
        assertEquals(15L, sizes.measure("${temp.root}/A")!!.bytes)
    }
}

class PreviewTest {
    private fun file(name: String) = FileItem("$HOME/$name", name, false, 1, 0)

    @Test fun knowsWhatItCanShow() {
        assertEquals(Preview.Picture, Preview.of(file("a.HEIC")))
        assertEquals(Preview.Video, Preview.of(file("a.mkv")))
        assertEquals(Preview.Pdf, Preview.of(file("a.pdf")))
        assertEquals(Preview.Text, Preview.of(file("a.md")))
        for (other in listOf("a.svg", "a.docx", "a.zip", "a.mp3", "a.apk", "a")) assertNull(other, Preview.of(file(other)))
        assertEquals(Preview.Text, Preview.ofType("text/plain"))
        assertNull(Preview.ofType("image/png"))
    }

    @Test fun readsTextWhateverWroteIt() {
        val text = "Été à Québec, œuvre"
        assertEquals(text, TextFile.decode(text.toByteArray()))
        assertEquals(text, TextFile.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray()))
        assertEquals(text, TextFile.decode(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)))
        assertEquals(text, TextFile.decode(byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + text.toByteArray(Charsets.UTF_16BE)))
        assertEquals("without its mark", text, TextFile.decode(text.toByteArray(Charsets.UTF_16LE)))
        assertEquals("without its mark", text, TextFile.decode(text.toByteArray(Charsets.UTF_16BE)))
        assertEquals("Été à Québec", TextFile.decode("Été à Québec".toByteArray(Charsets.ISO_8859_1)))
        assertEquals("", TextFile.decode(ByteArray(0)))
    }

    @Test fun aLetterCutInTwoAtTheEndDoesntSpoilTheRest() {
        val bytes = "aé".toByteArray()
        assertEquals("a", TextFile.decode(bytes.copyOf(2), cut = true))
        assertEquals("a whole file that ends so isn't UTF-8", "aÃ", TextFile.decode(bytes.copyOf(2)))
    }

    @Test fun aVeryLongLineIsSharedOut() {
        val lines = TextFile.lines("short\n" + "x".repeat(4_500))
        assertEquals(listOf(5, 2_000, 2_000, 500), lines.map { it.length })
        val faces = TextFile.lines("x" + String(Character.toChars(0x1F600)).repeat(1_500))
        assertTrue("no letter is cut in two", faces.none { it.last().isHighSurrogate() })
    }

    @Test fun findsThePartOfATurnedPicture() {
        val area = Upright.Area(10, 20, 110, 70)
        // Stored 400 wide and 300 high; turned right to be seen, so 300 wide and 400 high.
        val right = Upright(6, 400, 300)
        assertEquals(300 to 400, right.shownWidth to right.shownHeight)
        assertEquals(Upright.Area(20, 190, 70, 290), right.stored(area))
        assertEquals(Upright.Area(330, 10, 380, 110), Upright(8, 400, 300).stored(area))
        assertEquals(Upright.Area(290, 230, 390, 280), Upright(3, 400, 300).stored(area))
        assertEquals(area, Upright(1, 400, 300).stored(area))
    }

    @Test fun saysWhatTheCameraWrote() {
        assertEquals("Google Pixel 7 Pro", Facts.camera("Google", "Pixel 7 Pro"))
        assertEquals("the maker once", "Canon EOS R5", Facts.camera("Canon", "Canon EOS R5"))
        assertNull(Facts.camera(null, " "))
        assertEquals("1/120 s", Facts.exposure(1.0 / 120, Locale.US))
        assertEquals("2.5 s", Facts.exposure(2.5, Locale.US))
        assertEquals("2,5 s", Facts.exposure(2.5, Locale.FRANCE))
        assertEquals("1.9", Facts.plain(1.85, Locale.US))
        assertEquals("50", Facts.plain(50.0, Locale.US))
        assertEquals(LocalDateTime.of(2026, 7, 14, 21, 5, 33), Facts.date("2026:07:14 21:05:33"))
        assertNull(Facts.date("0000:00:00 00:00:00"))
        assertEquals("0:07", Facts.duration(7_900))
        assertEquals("1:02:03", Facts.duration(3_723_000))
    }
}
