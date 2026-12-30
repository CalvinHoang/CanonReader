package com.canonreader.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PickRotationTest {
    private fun next(slots: List<PickSlot>, cursor: Int, today: Long, read: Map<Int, Long> = emptyMap(), total: Int = 30) =
        PickRotation.next(slots, cursor, total, today) { read[it] }

    private val start = next(emptyList(), 0, today = 100)

    @Test
    fun startsWithTheFirstFourAndLeavesThemForThreeDays() {
        assertEquals(listOf(0, 1, 2, 3), start.first.map { it.index })
        assertEquals(start.first, next(start.first, start.second, 102).first)
    }

    @Test
    fun ignoredPassagesGiveWayOnTheThirdDay() {
        assertEquals(listOf(4, 5, 6, 7), next(start.first, start.second, 103).first.map { it.index })
        assertEquals(listOf(4, 5, 6, 7), next(start.first, start.second, 400).first.map { it.index })
    }

    @Test
    fun aFinishedPassageIsReplacedTheNextDay() {
        val read = mapOf(1 to 100L)
        assertEquals(start.first, next(start.first, start.second, 100, read).first)
        assertEquals(listOf(4, 0, 2, 3), next(start.first, start.second, 101, read).first.map { it.index })
    }

    @Test
    fun unreadPassagesComeBeforeReadOnes() {
        val read = (4..28).associateWith { 50L }
        assertEquals(listOf(29, 4, 5, 6), next(start.first, start.second, 103, read).first.map { it.index })
    }

    @Test
    fun aPassageReadInAnEarlierRoundStaysUntilItIsReadAgain() {
        val slots = listOf(PickSlot(5, since = 100))
        assertTrue(slots[0] in next(slots, 6, 101, mapOf(5 to 40L)).first)
    }

    @Test
    fun copesWithShortAndEmptyLists() {
        assertTrue(next(emptyList(), 0, 100, total = 0).first.isEmpty())
        assertEquals(listOf(0, 1), next(emptyList(), 0, 100, total = 2).first.map { it.index })
        assertTrue(next(listOf(PickSlot(9, 100)), 3, 101, total = 5).first.none { it.index == 9 })
    }
}
