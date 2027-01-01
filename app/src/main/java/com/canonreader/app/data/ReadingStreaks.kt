package com.canonreader.app.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Daily reading streaks and per-day history derived from [ReadStore.Entry] timestamps.
 *
 * A streak counts consecutive calendar days with at least one finished passage.
 * If nothing has been finished yet today, a streak running through yesterday stays alive.
 */
data class ReadingStreaks(
    val currentStreak: Int = 0,
    val longestStreak: Int = 0,
    val activeToday: Boolean = false,
    val totalDays: Int = 0,
    val totalPassages: Int = 0,
    /** Finished entries grouped by local date, most recently finished first within each day. */
    val byDate: Map<LocalDate, List<ReadStore.Entry>> = emptyMap(),
) {
    fun countOn(date: LocalDate): Int = byDate[date]?.size ?: 0

    fun entriesOn(date: LocalDate): List<ReadStore.Entry> = byDate[date].orEmpty()

    companion object {
        fun compute(
            entries: List<ReadStore.Entry>,
            today: LocalDate = LocalDate.now(),
            zone: ZoneId = ZoneId.systemDefault(),
        ): ReadingStreaks {
            if (entries.isEmpty()) return ReadingStreaks()

            val byDate = entries
                .asSequence()
                .filter { it.readAtEpochMs > 0L }
                .sortedByDescending { it.readAtEpochMs }
                .groupBy { Instant.ofEpochMilli(it.readAtEpochMs).atZone(zone).toLocalDate() }

            val dates = byDate.keys
            if (dates.isEmpty()) {
                return ReadingStreaks(totalPassages = entries.size)
            }

            val activeToday = today in dates
            val currentStart = when {
                activeToday -> today
                today.minusDays(1) in dates -> today.minusDays(1)
                else -> null
            }
            var currentStreak = 0
            if (currentStart != null) {
                var cursor: LocalDate = currentStart
                while (cursor in dates) {
                    currentStreak++
                    cursor = cursor.minusDays(1)
                }
            }

            val sortedDates = dates.sorted()
            var longestStreak = 0
            var run = 0
            var previous: LocalDate? = null
            for (date in sortedDates) {
                run = if (date == previous?.plusDays(1)) run + 1 else 1
                if (run > longestStreak) longestStreak = run
                previous = date
            }

            return ReadingStreaks(
                currentStreak = currentStreak,
                longestStreak = longestStreak,
                activeToday = activeToday,
                totalDays = dates.size,
                totalPassages = entries.size,
                byDate = byDate,
            )
        }
    }
}
