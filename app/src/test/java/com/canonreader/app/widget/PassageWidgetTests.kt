package com.canonreader.app.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PassageExcerptFormatterTest {

    @Test
    fun cutsAtSentenceBoundaryAndCompactIsPrefixOfExpanded() {
        val html = """
            <p>The subject of this Essay is not the so-called Liberty of the Will, so unfortunately opposed to the misnamed doctrine of Philosophical Necessity; but Civil, or Social Liberty. The struggle between Liberty and Authority is the most conspicuous feature in the portions of history with which we are earliest familiar.</p>
            <p>In old times this contest was between subjects, or some classes of subjects, and the Government. By liberty, was meant protection against the tyranny of the political rulers.</p>
        """.trimIndent()

        val result = PassageExcerptFormatter.format(html, fallbackExcerpt = "fallback")

        assertTrue("Compact should end cleanly at a sentence", result.compact.endsWith("."))
        assertTrue("Expanded should start with compact text", result.expanded.startsWith(result.compact))
        assertTrue("Expanded should include more text than compact", result.expanded.length > result.compact.length)
    }

    @Test
    fun stripsFootnoteReferencesFromOpening() {
        val html = "<p>We hold these truths to be evident<sup>1</sup> and clear to every reader.</p>"
        val result = PassageExcerptFormatter.format(html, fallbackExcerpt = "")

        assertFalse(result.compact.contains("1"))
        assertEquals("We hold these truths to be evident and clear to every reader.", result.compact)
    }

    @Test
    fun fallsBackToWordBoundaryEllipsisWhenFirstSentenceExceedsBudget() {
        val longClause = (1..60).joinToString(" ") { "word$it" } + "."
        val result = PassageExcerptFormatter.format("<p>$longClause</p>", fallbackExcerpt = "")

        assertTrue("Expected ellipsis fallback: ${result.compact}", result.compact.endsWith("…"))
        assertTrue(result.compact.split(" ").size <= PassageExcerptFormatter.COMPACT_MAX_WORDS)
    }

    @Test
    fun usesFallbackExcerptWhenHtmlIsBlank() {
        val result = PassageExcerptFormatter.format("", fallbackExcerpt = "First sentence here. Second sentence follows.")
        assertEquals("First sentence here. Second sentence follows.", result.compact)
    }
}

class PassageSelectorTest {

    @Test
    fun handlesEmptyAndSingleCandidatePoolsIncludingIdZero() {
        assertNull(PassageSelector.selectNext(emptyList(), null, emptyList(), null))

        val single = listOf(0L to "plato")
        val picked = PassageSelector.selectNext(single, currentId = 0L, recentIds = listOf(0L), lastAuthorId = "plato")
        assertEquals(0L to "plato", picked)
    }

    @Test
    fun excludesCurrentAndRecentAndDropsOldestExclusionsWhenPoolIsSmall() {
        val candidates = listOf(0L to "plato", 1L to "hume", 2L to "mill")
        val picked = PassageSelector.selectNext(
            candidates = candidates,
            currentId = 2L,
            recentIds = listOf(0L, 1L, 2L),
            lastAuthorId = "mill",
            random = Random(42),
        )
        assertNotNull(picked)
        assertEquals(0L, picked!!.first)
    }

    @Test
    fun prefersDifferentAuthorWhenAvailable() {
        val candidates = listOf(
            0L to "shakespeare",
            1L to "shakespeare",
            2L to "shakespeare",
            3L to "nietzsche",
        )
        repeat(20) { seed ->
            val picked = PassageSelector.selectNext(
                candidates = candidates,
                currentId = 0L,
                recentIds = listOf(0L),
                lastAuthorId = "shakespeare",
                random = Random(seed),
            )
            assertNotNull(picked)
            assertNotEquals("shakespeare", picked!!.second)
        }
    }

    @Test
    fun balancesSelectionAcrossAuthorsRatherThanPostCount() {
        val candidates = (0L until 100L).map { it to "shakespeare" } + listOf(100L to "mill")
        var millCount = 0
        val trials = 200
        val rng = Random(7)
        repeat(trials) {
            val picked = PassageSelector.selectNext(
                candidates = candidates,
                currentId = null,
                recentIds = emptyList(),
                lastAuthorId = null,
                random = rng,
            )
            if (picked?.second == "mill") millCount++
        }
        // Uniform over 2 authors should put Mill near ~100/200, far above ~2/200.
        assertTrue("Expected Mill to be chosen roughly half the time, got $millCount/$trials", millCount in 60..140)
    }
}
