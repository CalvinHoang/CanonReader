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
import com.canonreader.app.data.PicksRepository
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

/** Runs the real app over the bundled texts. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // Real text heights, or a long part would fit on one screen.
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class BooksFlowTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val books = (context as CanonApplication).bookStore.get()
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
