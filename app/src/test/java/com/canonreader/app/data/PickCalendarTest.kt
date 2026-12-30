package com.canonreader.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PickCalendarTest {

    @Test
    fun todaysPicksComeFirstThenEarlierDays() {
        assertEquals(listOf(0, 1), PickCalendar.out(0, 30))
        assertEquals(listOf(4, 5, 2, 3, 0, 1), PickCalendar.out(2, 30))
    }

    @Test
    fun startsAgainAfterTheLastPairWithoutRepeatingAnyPick() {
        val lastDay = PickCalendar.out(14, 30)
        assertEquals(listOf(28, 29), lastDay.take(2))
        assertEquals((0 until 30).toSet(), lastDay.toSet())

        val secondRound = PickCalendar.out(15, 30)
        assertEquals(listOf(0, 1), secondRound.take(2))
        assertEquals(30, secondRound.size)
        assertEquals(30, secondRound.distinct().size)
    }

    @Test
    fun copesWithOddAndEmptyLists() {
        assertTrue(PickCalendar.out(3, 0).isEmpty())
        assertEquals(listOf(2, 0, 1), PickCalendar.out(1, 3))
        assertEquals(listOf(0, 1, 2), PickCalendar.out(2, 3))
    }
}
