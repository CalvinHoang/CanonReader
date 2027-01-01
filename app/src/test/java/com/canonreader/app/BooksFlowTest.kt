package com.canonreader.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.canonreader.app.data.BooksRepository
import com.canonreader.app.data.CanonDatabase
import com.canonreader.app.data.CanonRepository
import com.canonreader.app.data.PicksRepository
import com.canonreader.app.data.SearchIndex
import com.canonreader.app.domain.Post
import com.canonreader.app.ui.post.lastLines
import com.canonreader.app.widget.widgetEntryPoint
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** Runs the real app over the bundled texts. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // Real text heights, or a long part would fit on one screen.
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class BooksFlowTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val books = (context as CanonApplication).bookStore.get()
    private val reads = (context as CanonApplication).readStore.get()
    private val frontPage = widgetEntryPoint(context).frontPage()

    private fun intent(id: Long? = null) = Intent(context, MainActivity::class.java)
        .apply { if (id != null) putExtra(MainActivity.EXTRA_OPEN_POST_ID, id) }

    /** Puts the Apology on the shelf and returns the id of its first part. */
    private fun startApology(): Long = runBlocking {
        books.start("apology")
        frontPage.rows().first().id
    }

    private fun shows(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun frontPageIsThere() = compose.onAllNodesWithContentDescription("Explore").fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(30_000, condition)

    @Test
    fun openedFromTheHomeScreenAPassageStandsAloneAndBackLeaves() {
        ActivityScenario.launch<MainActivity>(intent(PicksRepository.ID_BASE + 2)).use { scenario ->
            waitFor {
                assertFalse("front page flashed", frontPageIsThere())
                shows("Plato · Apology")
            }
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed(); assertTrue(it.isFinishing) }
        }
    }

    @Test
    fun readingOnStillLeavesInOneBack() {
        ActivityScenario.launch<MainActivity>(intent(startApology())).use { scenario ->
            waitFor { shows("Part 1 of 8") }
            compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasScrollToIndexAction()))
                .performScrollToIndex(5)
            compose.onNodeWithText("I dare say, Athenians", substring = true).performClick()
            waitFor { shows("Part 2 of 8") }
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Back").performClick()
            compose.waitForIdle()
            scenario.onActivity { assertTrue(it.isFinishing) }
        }
    }

    @Test
    fun aBookWaitsAndThenMovesOn(): Unit = runBlocking {
        books.start("crito")
        books.start("apology")
        val before = frontPage.rows()
        assertEquals(listOf("Apology, part 1 of 8", "Crito, part 1 of 4"), before.take(2).map { it.source })
        assertEquals("Your books", before[0].section)
        assertEquals(6, before.size)
        assertEquals(List(4) { "Today" }, before.subList(2, 6).map { it.section })

        ActivityScenario.launch<MainActivity>(intent(before[0].id)).use {
            waitFor { shows("Part 1 of 8") }
            compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasScrollToIndexAction()))
                .performScrollToIndex(3)
            compose.onNodeWithText("Mark as read").performClick()
            waitFor { books.shelf.value.book("apology")?.nextPart == 1 }
        }
        val after = frontPage.rows()
        assertEquals(listOf("Crito, part 1 of 4", "Apology, part 2 of 8"), after.take(2).map { it.source })
    }

    @Test
    fun todaysBooksOpenAtTheFirstUnreadPart(): Unit = runBlocking {
        val today = frontPage.rows().filter { it.section == "Today" }
        assertEquals(4, today.map { it.author }.distinct().size)
        assertTrue(today.all { it.source.substringAfterLast(", ", "").let { s -> s.isEmpty() || s.startsWith("part 1 of ") } })
        assertEquals("changed within the day", today, frontPage.rows().filter { it.section == "Today" })

        ActivityScenario.launch<MainActivity>(intent()).use { waitFor { shows(today[0].source) } }
        reads.markRead(today[0].id)
        assertEquals("the rest wait, and the finished one is ticked", today.drop(1) + today[0].copy(isRead = true), frontPage.rows())
        today.drop(1).forEach { reads.markRead(it.id) }
        val finished = frontPage.rows()
        assertEquals(today.map { it.id }, finished.take(4).map { it.id })
        assertTrue(finished.take(4).all { it.isRead && it.section == "4 of 4 completed" })
        assertEquals("Read another four", finished.last().title)
        assertTrue(finished.last().continuation)
        assertEquals(finished, frontPage.rows())
        ActivityScenario.launch<MainActivity>(intent()).use {
            waitFor { shows("4 of 4 completed") && shows("Read another four") }
            compose.onNodeWithText("Read another four").performClick()
            waitFor { !shows("4 of 4 completed") }
        }
        val more = frontPage.rows()
        assertEquals(4, more.size)
        assertTrue("four new passages", more.none { it.isRead || it.id in today.map { old -> old.id } })

        ActivityScenario.launch<MainActivity>(intent()).use {
            waitFor { shows(more[0].source) }
            compose.onNodeWithContentDescription("Shuffle").performClick()
            waitFor { !shows(more[0].source) }
        }
        assertTrue("shuffled", frontPage.rows().none { it.source in more.map { old -> old.source } })
    }

    @Test
    fun launcherCanContinueOnlyTheCompletedSet(): Unit = runBlocking {
        val first = frontPage.rows()
        first.forEach { reads.markRead(it.id) }
        val action = frontPage.rows().single { it.continuation }
        ActivityScenario.launch<MainActivity>(intent().putExtra(MainActivity.EXTRA_NEXT_SET, action.id)).use {
            waitFor { compose.onAllNodesWithContentDescription("Shuffle").fetchSemanticsNodes().isNotEmpty() }
        }
        val second = frontPage.rows()
        assertEquals(4, second.size)
        assertTrue(second.none { it.isRead || it.continuation })
    }

    @Test
    fun aNewDayBringsANewSetWhateverWasRead(): Unit = runBlocking {
        val prefs = context.getSharedPreferences("mix", Context.MODE_PRIVATE)
        val today = LocalDate.now().toEpochDay()
        /** Makes the stored set yesterday's. */
        fun overnight() = prefs.edit().putString("slots", prefs.getString("slots", "")!!.replace(":$today", ":${today - 1}")).commit()

        // Thirty days of reading all four, then of reading some and leaving the rest.
        val seen = mutableSetOf<Long>()
        for (day in 1..30) {
            val set = frontPage.rows()
            assertEquals("day $day", 4, set.count { !it.isRead })
            assertTrue("day $day repeats something read", set.none { it.id in seen })
            set.take(if (day <= 15) 4 else day % 4).forEach { reads.markRead(it.id); seen += it.id }
            overnight()
        }

        // Left open on the front page as the day changes.
        val before = frontPage.rows()
        ActivityScenario.launch<MainActivity>(intent()).use {
            waitFor { shows(before[0].source) }
            overnight()
            context.sendBroadcast(Intent(Intent.ACTION_DATE_CHANGED))
            waitFor { !shows(before[0].source) }
        }
    }

    @Test
    fun searchBuildsItsIndexOnce(): Unit = runBlocking {
        fun index() = context.filesDir.listFiles { it.name.startsWith("canon-search-") }!!.single()
        context.filesDir.resolve("canon-search-old.db").writeText("an earlier library's")
        val canon = CanonDatabase(context).let { CanonRepository(it, SearchIndex(context, it)) }
        val counts = mapOf("virtue" to 1233, "cannibals" to 12, "deja" to 2, "Achilles wrath" to 49, "\"To be or not to be\"" to 4, "xyzzy" to 0)
        assertEquals(counts, counts.mapValues { (query, _) -> canon.searchPage(query, 0, 10_000).size })
        assertEquals("the next page carries on", canon.searchPage("virtue", 0, 60).drop(30), canon.searchPage("virtue", 30, 30))

        val built = index().lastModified()
        val again = CanonDatabase(context).let { CanonRepository(it, SearchIndex(context, it)) }
        assertTrue(again.searchPage("cannibals", 0, 10).isNotEmpty())
        assertEquals(built, index().lastModified())
    }

    @Test
    fun theLotteryCanBeLimitedToAFewBooks(): Unit = runBlocking {
        val mix = (context as CanonApplication).mix.get()
        mix.setSize(8)
        val pool = mix.pool()
        assertEquals(8, pool.map { it.workId }.distinct().size)
        repeat(5) {
            assertTrue(mix.out().all { out -> out.book.book.workId in pool.map { it.workId } })
            mix.shuffle()
        }
        mix.swap(pool[0].workId)
        assertEquals(pool.drop(1), mix.pool().drop(1))
        assertTrue(mix.out().none { it.book.book.workId == pool[0].workId })

        mix.setSize(4)
        val four = mix.pool().map { it.workId }.toSet()
        assertEquals(four, mix.out().map { it.book.book.workId }.toSet())
        mix.out().forEach { reads.markRead(it.book.part.id) }
        val completed = mix.today()
        assertTrue(completed.complete)
        val token = requireNotNull(completed.nextToken)
        mix.advance(token)
        assertTrue("each moves on a part", mix.out().filter { it.book.parts > 1 }.count { it.book.part.workSeq == 1 } >= 3)
        mix.out().forEach { reads.markRead(it.book.part.id) }
        val next = mix.today()
        assertEquals("4 of 4 completed · 8 passages read today", next.heading)
        mix.advance(token)
        assertEquals(next, mix.today())
    }

    @Test
    fun aBookCarriesOnFromPartsReadElsewhere(): Unit = runBlocking {
        val canon = CanonDatabase(context).let { CanonRepository(it, SearchIndex(context, it)) }
        canon.partIds().getValue("essays-montaigne").take(50).forEach(reads::markRead)
        assertEquals(50, BooksRepository(books, canon, reads).offer("essays-montaigne")?.nextPart)
    }

    @Test
    fun opensAPartWhereTheReaderStopped() {
        val id = startApology()
        val part = Post(id, "", "", "", "apology", "", workSeq = 0, "", "", "", 0, null)
        ActivityScenario.launch<MainActivity>(intent(id)).use {
            waitFor { shows("Part 1 of 8") }
            compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasScrollToIndexAction()))
                .performTouchInput { swipeUp() }
            waitFor { books.place(part) > 0f }
        }
        val place = books.place(part)
        ActivityScenario.launch<MainActivity>(intent(id)).use {
            waitFor { shows("How you, O Athenians") }
            compose.waitForIdle()
            assertFalse("opened at the top", shows("min read"))
            compose.waitForIdle()
        }
        assertEquals(place, books.place(part), 0.001f)
    }

    @Test
    fun recapEndsWithTheLastWordsOfThePart() {
        assertEquals("One went out. “Two came in.” Three stayed.", lastLines("<p>One went out. “Two came in.”</p><p>Three stayed.</p><hr/><h4>Notes</h4><p>[1] A note.</p>"))
        val long = (1..60).joinToString(" ") { "Sentence number $it is here." }
        val lines = lastLines("<p>$long</p>")
        assertTrue(lines.length <= 330 && lines.startsWith("Sentence") && lines.endsWith("number 60 is here."))
    }
}
