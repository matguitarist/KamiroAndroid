package io.github.matguitarist.kamiro

import io.github.matguitarist.kamiro.data.FolderContents
import io.github.matguitarist.kamiro.data.FolderReader
import io.github.matguitarist.kamiro.data.Reloader
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FolderReaderTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun readsFilesFoldersAndHiddenItems() {
        temp.newFile("Été.txt").writeText("hello")
        temp.newFile(".hidden")
        temp.newFolder("Sub")
        val items = (FolderReader.read(temp.root.path) as FolderContents.Items).items.associateBy { it.name }
        assertEquals(setOf("Été.txt", ".hidden", "Sub"), items.keys)
        assertEquals(5L, items.getValue("Été.txt").size)
        assertEquals("${temp.root.path}/Été.txt", items.getValue("Été.txt").path)
        assertEquals(true, items.getValue("Sub").isFolder)
        assertEquals(2, FolderReader.count(temp.root.path, hidden = false))
        assertEquals(3, FolderReader.count(temp.root.path, hidden = true))
    }

    @Test fun saysWhyItCant() {
        assertEquals(FolderContents.Gone, FolderReader.read("${temp.root.path}/nowhere"))
        assertEquals(FolderContents.Gone, FolderReader.read(temp.newFile("file").path))
        val closed = temp.newFolder("closed")
        closed.setReadable(false)
        assertEquals(FolderContents.Closed, FolderReader.read(closed.path))
        closed.setReadable(true)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ReloaderTest {
    @Test fun aBurstReadsOnceThenOnceMore() = runTest {
        var started = 0
        var finished = 0
        val reloader = Reloader(now = { currentTime }) { started++; delay(1_000); finished++ }
        val job = launch { reloader.run() }
        reloader.changed()
        advanceTimeBy(500)
        repeat(50) { reloader.changed() }
        advanceTimeBy(600)
        assertEquals("the first reading goes to its end", 1, finished)
        advanceTimeBy(10_000)
        assertEquals("one more for everything that changed meanwhile", 2, started)
        assertEquals(2, finished)
        job.cancel()
    }

    @Test fun restsAsLongAsAReadingTook() = runTest {
        var started = 0
        val reloader = Reloader(now = { currentTime }) { started++; delay(1_000) }
        val job = launch { reloader.run() }
        val noise = launch { while (true) { reloader.changed(); delay(10) } }
        advanceTimeBy(10_001)
        assertEquals("half the time reading, half resting", 6, started)
        job.cancel()
        noise.cancel()
    }
}
