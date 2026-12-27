package io.github.matguitarist.kamiro

import io.github.matguitarist.kamiro.data.PhoneFiles
import io.github.matguitarist.kamiro.model.FileItem
import io.github.matguitarist.kamiro.model.Kind
import io.github.matguitarist.kamiro.model.KindGroup
import io.github.matguitarist.kamiro.model.NameFilter
import io.github.matguitarist.kamiro.model.Over
import io.github.matguitarist.kamiro.model.Period
import io.github.matguitarist.kamiro.model.SearchQuery
import io.github.matguitarist.kamiro.model.Since
import io.github.matguitarist.kamiro.model.SortBy
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val HOME = "/phone"
private const val NOW = 1_000 * SearchQuery.DAY

private fun file(path: String, size: Long = 1, daysAgo: Int = 0, added: Long = 0) =
    FileItem("$HOME/$path", path.substringAfterLast('/'), false, size, NOW - daysAgo * SearchQuery.DAY, added)

private fun folder(path: String) = FileItem("$HOME/$path", path.substringAfterLast('/'), true, 0, NOW)

class SearchTest {
    private fun SearchQuery.finds(vararg items: FileItem, hidden: Boolean = false) = items.filter(test(HOME, NOW, hidden)).map { it.name }

    @Test fun caseAndAccentsDontMatter() {
        assertTrue(NameFilter("ete").matches("Été 2026.jpg"))
        assertTrue(NameFilter("ÉTÉ").matches("ete.txt"))
        assertTrue(NameFilter("oeuvre").matches("Chef-d’œuvre.pdf"))
    }

    @Test fun everyWordMustMatchInAnyOrder() {
        assertTrue(NameFilter("2026  tax ").matches("Tax report 2026.pdf"))
        assertFalse(NameFilter("tax 2025").matches("Tax report 2026.pdf"))
        assertTrue("the middle of a word counts", NameFilter("port .pdf").matches("Tax report 2026.pdf"))
    }

    @Test fun wordsFindFoldersAndHiddenItemsToo() =
        assertEquals(listOf("notes", ".notes.txt"), SearchQuery("notes").finds(folder("notes"), file(".old/.notes.txt"), file("a.txt")))

    @Test fun withoutWordsHiddenItemsCachesAndFoldersStayOut() {
        val items = arrayOf(file("a.png"), file(".thumbnails/b.png"), file("App/cache/c.png"), folder("Trip"))
        assertEquals(listOf("a.png"), SearchQuery(since = Since.Week).finds(*items))
        assertEquals(listOf("a.png", "b.png"), SearchQuery(groups = setOf(KindGroup.Images)).finds(*items, hidden = true))
        assertEquals(listOf("Trip"), SearchQuery(groups = setOf(KindGroup.Folders)).finds(*items))
    }

    @Test fun filtersAddUp() {
        val query = SearchQuery("trip", setOf(KindGroup.Videos, KindGroup.Images), Since.Month, Over.OneMega)
        assertEquals(
            listOf("trip.mp4", "trip.jpg"),
            query.finds(
                file("trip.mp4", 2_000_000), file("trip.jpg", 1_000_000), file("trip.png", 999_999), file("trip.zip", 2_000_000),
                file("trip old.mp4", 2_000_000, daysAgo = 31), file("other.mp4", 2_000_000), folder("trip"),
            ),
        )
    }

    @Test fun anOldFileThatJustArrivedIsRecent() =
        assertEquals(listOf("copied.txt"), SearchQuery(since = Since.Week).finds(file("copied.txt", daysAgo = 400, added = NOW), file("old.txt", daysAgo = 400)))

    @Test fun everyKindIsCovered() =
        assertEquals(Kind.entries.toSet() - Kind.Other, KindGroup.entries.flatMap { it.kinds.asList() }.toSet())

    @Test fun theLargestComeFirstOnlyWhenTheSizeMatters() {
        assertEquals(SortBy.Size, SearchQuery(over = Over.HundredMega).usualView.sortBy)
        assertEquals(SortBy.Date, SearchQuery("a").usualView.sortBy)
    }

    @Test fun aSearchIsKeptAndReadBack() {
        val query = SearchQuery("été & co", setOf(KindGroup.Audio, KindGroup.Apps), Since.Year, Over.OneGiga)
        assertEquals(query, SearchQuery.of(query.saved()::get))
        assertEquals(SearchQuery(), SearchQuery.of { null })
    }

    @Test fun aListIsCutIntoDaysThenMonths() {
        val today = LocalDate.of(2026, 12, 26)
        fun at(date: LocalDate) = date.atTime(LocalTime.NOON).toInstant(ZoneOffset.UTC).toEpochMilli()
        fun period(date: LocalDate) = Period.of(at(date), today, ZoneOffset.UTC)
        assertEquals(Period.Day(today.minusDays(6)), period(today.minusDays(6)))
        assertEquals(Period.Month(YearMonth.of(2026, 12)), period(today.minusDays(7)))
        assertEquals("a date to come is today", Period.Day(today), period(today.plusYears(1)))
        val items = listOf(today, today, today.minusDays(1), today.minusMonths(1), today.minusMonths(1)).map { FileItem("/a", "a", false, 1, at(it)) }
        assertEquals(setOf(0, 2, 3), Period.starts(items, today, ZoneOffset.UTC).keys)
    }
}

class PhoneFilesTest {
    @get:Rule val temp = TemporaryFolder()
    private val home by lazy { temp.root.canonicalPath }

    private fun put(path: String) = File(home, path).apply { parentFile!!.mkdirs(); writeText("x") }.path
    private fun known(path: String) = FileItem("$home/$path", path.substringAfterLast('/'), File(home, path).isDirectory, 1, 5)
    private fun files(vararg known: FileItem) = PhoneFiles(home, { each -> each(known.toList()) }, { it.startsWith("$home/.trash") })
    private fun PhoneFiles.paths() = found.value.items.map { it.path.removePrefix("$home/") }.sorted()

    @Test fun addsWhatTheIndexLeavesOutAndDropsWhatsGone() = runBlocking {
        put("Docs/a.txt"); put("Docs/.nomedia"); put(".hidden/b.txt"); put(".trash/c.txt"); put(".Kamiro-copy-1/d.txt"); put(".Kamiro-trash-test/e.txt")
        val files = files(known("Docs"), known("Docs/a.txt"), known("Docs/gone.txt"), known(".trash/c.txt"))
        files.read()
        assertEquals(listOf(".hidden", ".hidden/b.txt", "Docs", "Docs/.nomedia", "Docs/a.txt"), files.paths())
        assertTrue(files.found.value.complete)
        assertEquals("the index's own facts are kept", 5L, files.found.value.items.first { it.name == "a.txt" }.modified)
    }

    @Test fun followsWhatKamiroDoes() = runBlocking {
        put("Docs/In/a.txt"); put("Docs/b.txt")
        val files = files()
        files.read()
        assertTrue(File(home, "Docs/In").renameTo(File(home, "Out")))
        assertTrue(File(home, "Docs/b.txt").delete())
        files.changed(listOf("$home/Docs/In", "$home/Out", "$home/Out/a.txt", "$home/Docs/b.txt"))
        assertEquals(listOf("Docs", "Out", "Out/a.txt"), files.paths())
    }
}
