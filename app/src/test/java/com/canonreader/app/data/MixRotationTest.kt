package com.canonreader.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MixRotationTest {
    private val books = (1..6).flatMap { author -> (1..author).map { MixBook("w$author-$it", "a$author", 0, begun = false) } }

    private fun next(
        slots: List<MixSlot>,
        today: Long,
        books: List<MixBook> = this.books,
        seed: Int = 1,
        read: Set<String> = emptySet(),
        started: Set<String> = emptySet(),
        shuffle: Boolean = false,
    ) = MixRotation.next(slots, books, today, Random(seed), shuffle, { it.workId in read }, started)

    private fun MixSlot.author() = workId.substringBefore('-')

    @Test
    fun fourAuthorsStayForTheDayAndChangeTheNext() {
        for (seed in 1..50) {
            val first = next(emptyList(), 100, seed = seed)
            assertEquals(4, first.map { it.author() }.distinct().size)
            assertEquals(first, next(first, 100, seed = seed + 1))
            assertTrue(next(first, 101, seed = seed).none { new -> first.any { it.workId == new.workId } })
        }
    }

    @Test
    fun anAuthorWithManyBooksComesUpNoMoreOften() {
        val seen = (1..3000).flatMap { next(emptyList(), 100, seed = it) }.groupingBy { it.author() }.eachCount()
        assertEquals(6, seen.size)
        assertTrue("$seen", seen.values.all { it in 1800..2200 })
    }

    @Test
    fun aBookComesUpAtItsNextPart() {
        val begun = books.map { if (it.workId == "w1-1") it.copy(nextPart = 49, begun = true) else it }
        val hits = (1..200).mapNotNull { seed -> next(emptyList(), 100, begun, seed).firstOrNull { it.workId == "w1-1" } }
        assertTrue(hits.isNotEmpty() && hits.all { it.part == 49 })
    }

    @Test
    fun aFinishedSetBringsAnotherAtOnceAndSoDoesANewDay() {
        val first = next(emptyList(), 100)
        val ids = first.map { it.workId }.toSet()
        assertEquals(first, next(first, 100, read = ids.take(3).toSet()))
        val moved = books.map { if (it.workId in ids) it.copy(nextPart = 1, begun = true) else it }
        for (second in listOf(next(first, 100, moved, read = ids), next(first, 101, moved, read = ids.take(2).toSet()))) {
            assertEquals(4, second.size)
            assertTrue(second.none { it in first })
        }
    }

    @Test
    fun shufflingPassesOverTheBooksJustShown() {
        val first = next(emptyList(), 100)
        assertTrue(next(first, 100, shuffle = true).none { new -> first.any { it.workId == new.workId } })
        val four = books.filter { book -> first.any { it.workId == book.workId } }
        assertEquals("unless there are no others", 4, next(first, 100, four, shuffle = true).size)
    }

    @Test
    fun aHalfReadBookIsNotDrawnButStaysInTheSetItIsIn() {
        val half = setOf("w1-1")
        assertTrue((1..100).none { seed -> next(emptyList(), 100, seed = seed, started = half).any { it.workId == "w1-1" } })
        val set = listOf(MixSlot("w1-1", 0, 100)) + next(emptyList(), 100, books.filter { it.authorId != "a1" }).take(3)
        assertEquals(set, next(set, 100, started = half))
        assertEquals("unless there are no others", 3, next(emptyList(), 100, books.filter { it.authorId == "a3" }, started = setOf("w3-1", "w3-2", "w3-3")).size)
    }

    @Test
    fun aPoolKeepsItsBooksAndReplacesFinishedOnes() {
        val pool = MixPool.fill(emptyList(), books, 8, Random(1))
        assertEquals(8, pool.distinct().size)
        assertEquals(pool, MixPool.fill(pool, books, 8, Random(2)))
        val refilled = MixPool.fill(pool, books.filterNot { it.workId == pool[0] }, 8, Random(3))
        assertEquals(pool.drop(1), refilled.take(7))
        assertFalse(pool[0] in refilled)
        assertEquals(pool, MixPool.fill(pool, books, 12, Random(4)).take(8))
    }

    @Test
    fun aPoolTakesBegunBooksFirstAndKeepsThemWhenItShrinks() {
        val begun = books.map { if (it.workId in setOf("w3-2", "w6-5")) it.copy(begun = true) else it }
        val pool = MixPool.fill(emptyList(), begun, 8, Random(1))
        assertTrue(pool.containsAll(listOf("w3-2", "w6-5")))
        assertTrue(MixPool.fill(pool.reversed(), begun, 4, Random(1)).containsAll(listOf("w3-2", "w6-5")))
    }

    @Test
    fun aBookTakenUpAsOneOfTheReadersOwnLeaves() {
        val slot = MixSlot("w5-1", 0, 100)
        val left = next(listOf(slot, MixSlot("w4-1", 0, 100)), 100, books.filterNot { it.workId == "w5-1" })
        assertFalse(slot in left)
        assertTrue(MixSlot("w4-1", 0, 100) in left)
        assertEquals(4, left.size)
    }

    @Test
    fun copesWhenLittleIsLeft() {
        assertEquals(3, next(emptyList(), 100, books.filter { it.authorId == "a3" }).size)
        assertTrue(next(emptyList(), 100, emptyList()).isEmpty())
    }
}
