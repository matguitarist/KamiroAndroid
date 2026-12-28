package io.github.matguitarist.kamiro

import io.github.matguitarist.kamiro.model.Crumb
import io.github.matguitarist.kamiro.model.Crumbs
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.FileSignature
import io.github.matguitarist.kamiro.model.FolderView
import io.github.matguitarist.kamiro.model.Kind
import io.github.matguitarist.kamiro.model.NameOrder
import io.github.matguitarist.kamiro.model.PathInput
import io.github.matguitarist.kamiro.model.SortBy
import io.github.matguitarist.kamiro.model.StorageRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun file(name: String, size: Long = 1, modified: Long = 0) = FileItem("/f/$name", name, false, size, modified)
private fun folder(name: String, modified: Long = 0) = FileItem("/f/$name", name, true, 0, modified)
private fun List<FileItem>.names() = map { it.name }

class NameOrderTest {
    private fun sorted(vararg names: String) = names.sortedWith { a, b -> NameOrder.compare(NameOrder.key(a), NameOrder.key(b)) }

    @Test fun numbersReadInOrder() =
        assertEquals(listOf("File 1", "File 2", "File 10", "File 100"), sorted("File 100", "File 10", "File 2", "File 1"))

    @Test fun caseAndAccentsDontCount() =
        assertEquals(listOf("eau", "Élan", "Épée", "etage", "Œuvre", "zoo"), sorted("zoo", "etage", "Épée", "Œuvre", "Élan", "eau"))

    @Test fun leadingZerosAndVeryLongNumbers() {
        assertEquals(0, NameOrder.compare("a007", "a7"))
        assertTrue(NameOrder.compare("99999999999999999999998", "99999999999999999999999") < 0)
        assertTrue(NameOrder.compare("1", "1a") < 0)
    }
}

class FolderViewTest {
    private val items = listOf(
        file("b.txt", size = 5, modified = 30), folder("Zoo", modified = 10), file("a 10.png", size = 50, modified = 20),
        file("a 2.png", size = 50, modified = 20), folder("apps", modified = 40), file(".secret"),
    )

    @Test fun nameWithFoldersOnTopAndNothingHidden() =
        assertEquals(listOf("apps", "Zoo", "a 2.png", "a 10.png", "b.txt"), FolderView().arrange(items).names())

    @Test fun hiddenItemsShowWhenAsked() =
        assertTrue(".secret" in FolderView(showHidden = true).arrange(items).names())

    @Test fun reversedKeepsFoldersOnTop() =
        assertEquals(listOf("Zoo", "apps", "b.txt", "a 10.png", "a 2.png"), FolderView(reversed = true).arrange(items).names())

    @Test fun mixedFolders() =
        assertEquals(listOf("a 2.png", "a 10.png", "apps", "b.txt", "Zoo"), FolderView(foldersOnTop = false).arrange(items).names())

    @Test fun newestFirstThenByName() =
        assertEquals(listOf("apps", "Zoo", "b.txt", "a 2.png", "a 10.png"), FolderView(SortBy.Date).arrange(items).names())

    @Test fun equalItemsReadAToZBothWays() {
        assertEquals(listOf("apps", "Zoo", "a 2.png", "a 10.png", "b.txt"), FolderView(SortBy.Size).arrange(items).names())
        assertEquals(listOf("apps", "Zoo", "b.txt", "a 2.png", "a 10.png"), FolderView(SortBy.Size, reversed = true).arrange(items).names())
    }

    @Test fun kindGroupsAlike() =
        assertEquals(listOf("apps", "Zoo", "a 2.png", "a 10.png", "b.txt"), FolderView(SortBy.Kind).arrange(items).names())

    @Test fun aRefreshGivesTheSameOrder() {
        val view = FolderView(SortBy.Size)
        assertEquals(view.arrange(items).names(), view.arrange(items.shuffled()).names())
    }

    @Test fun choosingTheSameOrderTurnsItAround() {
        val size = FolderView().choosing(SortBy.Size)
        assertEquals(FolderView(SortBy.Size), size)
        assertEquals(FolderView(SortBy.Size, reversed = true), size.choosing(SortBy.Size))
        assertEquals(FolderView(SortBy.Name), size.choosing(SortBy.Size).choosing(SortBy.Name))
    }
}

class KindTest {
    @Test fun extensions() {
        assertEquals("pdf", FileItem.extensionOf("Report.PDF"))
        assertEquals("", FileItem.extensionOf(".hidden"))
        assertEquals("", FileItem.extensionOf("name."))
        assertEquals("gz", FileItem.extensionOf("a.tar.gz"))
        assertEquals(Kind.Video, Kind.of("ts"))
        assertEquals(Kind.Other, Kind.of("xyzzy"))
        assertEquals(Kind.Folder, folder("Photos.zip").kind)
    }

    @Test fun signatures() {
        assertEquals("application/pdf", FileSignature.typeOf("%PDF-1.7".toByteArray()))
        assertEquals("image/png", FileSignature.typeOf(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D)))
        assertEquals("video/mp4", FileSignature.typeOf(byteArrayOf(0, 0, 0, 0x20) + "ftypisom".toByteArray()))
        assertEquals("image/heic", FileSignature.typeOf(byteArrayOf(0, 0, 0, 0x20) + "ftypheic".toByteArray()))
        assertEquals("text/plain", FileSignature.typeOf("Été à la plage\n".toByteArray()))
        assertNull(FileSignature.typeOf(byteArrayOf(0, 1, 2, 3)))
        assertNull(FileSignature.typeOf(ByteArray(0)))
    }
}

class PathTest {
    private val home = "/storage/emulated/0"
    private fun resolve(text: String) = PathInput.resolve(text, "$home/Download", home)

    @Test fun asPeopleTypeThem() {
        assertEquals("$home/Music", resolve("  $home/Music/ "))
        assertEquals("$home/My Music", resolve("\"$home/My Music\""))
        assertEquals("$home/Music", resolve("'~/Music'"))
        assertEquals("$home/Music", resolve("/sdcard/Music"))
        assertEquals("$home/Download/sub/a.txt", resolve("sub/a.txt"))
        assertEquals("$home/Music", resolve("../Music"))
        assertEquals("$home/Été + 1", resolve("file://$home/%C3%89t%C3%A9%20+%201"))
        assertEquals("/sdcardfoo", resolve("/sdcardfoo"))
        assertEquals("/", resolve("/../.."))
        assertNull(resolve("  "))
    }

    @Test fun crumbsStartAtTheStorage() {
        val roots = listOf(StorageRoot(home, "Internal storage"))
        assertEquals(
            listOf(Crumb("Internal storage", home), Crumb("Projects", "$home/Projects"), Crumb("Été", "$home/Projects/Été")),
            Crumbs.of("$home/Projects/Été", roots),
        )
        assertEquals(listOf(Crumb("Internal storage", home)), Crumbs.of(home, roots))
        assertEquals(listOf(Crumb("/", "/"), Crumb("storage", "/storage")), Crumbs.of("/storage", roots))
        assertEquals(listOf(Crumb("tower", "smb://tower"), Crumb("Media", "smb://tower/Media")), Crumbs.of("smb://tower/Media", roots))
        assertEquals(listOf(Crumb("My server", "smb://tower")), Crumbs.of("smb://tower", roots + StorageRoot("smb://tower", "My server")))
    }
}
