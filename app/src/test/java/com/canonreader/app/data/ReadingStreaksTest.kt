package com.canonreader.app.data

import com.canonreader.app.ui.calendar.buildMonthGrid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class ReadingStreaksTest {
    private val zone: ZoneId = ZoneId.of("UTC")
    private val today: LocalDate = LocalDate.of(2027, 1, 10)

    private fun entry(id: Long, date: LocalDate, hour: Int = 12): ReadStore.Entry {
        val ms = date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
        return ReadStore.Entry(postId = id, readAtEpochMs = ms)
    }

    @Test
    fun emptyHistoryHasZeroStreaks() {
        val result = ReadingStreaks.compute(emptyList(), today = today, zone = zone)
        assertEquals(0, result.currentStreak)
        assertEquals(0, result.longestStreak)
        assertFalse(result.activeToday)
        assertEquals(0, result.totalDays)
        assertEquals(0, result.totalPassages)
    }

    @Test
    fun consecutiveDaysEndingTodayCountAsActiveStreak() {
        val entries = listOf(
            entry(1, today),
            entry(2, today, hour = 15),
            entry(3, today.minusDays(1)),
            entry(4, today.minusDays(2)),
        )
        val result = ReadingStreaks.compute(entries, today = today, zone = zone)
        assertEquals(3, result.currentStreak)
        assertEquals(3, result.longestStreak)
        assertTrue(result.activeToday)
        assertEquals(3, result.totalDays)
        assertEquals(4, result.totalPassages)
        // Newest passage first within a day.
        assertEquals(listOf(2L, 1L), result.entriesOn(today).map { it.postId })
    }

    @Test
    fun streakEndingYesterdayStaysAliveUntilTodayPasses() {
        val entries = listOf(
            entry(1, today.minusDays(1)),
            entry(2, today.minusDays(2)),
        )
        val result = ReadingStreaks.compute(entries, today = today, zone = zone)
        assertEquals(2, result.currentStreak)
        assertEquals(2, result.longestStreak)
        assertFalse(result.activeToday)
    }

    @Test
    fun gapBeforeYesterdayResetsCurrentStreakWhilePreservingLongest() {
        val entries = listOf(
            entry(1, today.minusDays(10)),
            entry(2, today.minusDays(9)),
            entry(3, today.minusDays(8)),
            entry(4, today.minusDays(7)),
            entry(5, today.minusDays(3)),
        )
        val result = ReadingStreaks.compute(entries, today = today, zone = zone)
        assertEquals(0, result.currentStreak)
        assertEquals(4, result.longestStreak)
        assertFalse(result.activeToday)
        assertEquals(5, result.totalDays)
    }

    @Test
    fun ignoresUndatedLegacyEntriesInCalendarAndStreaks() {
        val entries = listOf(
            ReadStore.Entry(postId = 99, readAtEpochMs = 0L),
            entry(1, today),
        )
        val result = ReadingStreaks.compute(entries, today = today, zone = zone)
        assertEquals(1, result.currentStreak)
        assertEquals(1, result.longestStreak)
        assertEquals(1, result.totalDays)
        assertEquals(2, result.totalPassages)
        assertTrue(result.byDate.keys.all { it == today })
    }

    @Test
    fun monthGridAlignsToFirstDayOfWeek() {
        // January 2027 starts on Friday (1st) and has 31 days.
        val mondayFirst = buildMonthGrid(YearMonth.of(2027, 1), DayOfWeek.MONDAY)
        assertEquals(5, mondayFirst.size)
        assertEquals(listOf(null, null, null, null, LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 2), LocalDate.of(2027, 1, 3)), mondayFirst.first())
        assertEquals(LocalDate.of(2027, 1, 31), mondayFirst.last().last())

        val sundayFirst = buildMonthGrid(YearMonth.of(2027, 1), DayOfWeek.SUNDAY)
        assertEquals(6, sundayFirst.size)
        assertNull(sundayFirst.first()[4])
        assertEquals(LocalDate.of(2027, 1, 1), sundayFirst.first()[5])
        assertEquals(LocalDate.of(2027, 1, 31), sundayFirst.last()[0])
    }
}
