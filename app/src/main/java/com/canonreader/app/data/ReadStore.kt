package com.canonreader.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tracks finished posts as "id:readAtMillis" entries so the reader gets a clear
 * sense of daily closure both inside Canon and on Lunar Home's native -1 feed.
 */
@Singleton
class ReadStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    data class Entry(val postId: Long, val readAtEpochMs: Long)

    private val prefs: SharedPreferences =
        context.getSharedPreferences("read_posts", Context.MODE_PRIVATE)

    private val _entries = MutableStateFlow(read())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()

    fun isRead(postId: Long): Boolean = _entries.value.any { it.postId == postId }

    fun readIds(): Set<Long> = _entries.value.map { it.postId }.toHashSet()

    fun readTodayCount(zone: ZoneId = ZoneId.systemDefault()): Int {
        val today = LocalDate.now(zone)
        return _entries.value.count { entry ->
            entry.readAtEpochMs > 0L &&
                Instant.ofEpochMilli(entry.readAtEpochMs).atZone(zone).toLocalDate() == today
        }
    }

    /** How many passages were finished in the last [days] days, and on how many of those days. */
    fun recent(days: Int, zone: ZoneId = ZoneId.systemDefault()): Pair<Int, Int> {
        val since = LocalDate.now(zone).minusDays(days - 1L)
        val dates = _entries.value
            .map { Instant.ofEpochMilli(it.readAtEpochMs).atZone(zone).toLocalDate() }
            .filter { !it.isBefore(since) }
        return dates.size to dates.distinct().size
    }

    fun markRead(postId: Long) {
        if (isRead(postId)) return
        val next = listOf(Entry(postId, System.currentTimeMillis())) + _entries.value
        write(next)
    }

    fun toggle(postId: Long) {
        val current = _entries.value
        val next = if (current.any { it.postId == postId }) {
            current.filterNot { it.postId == postId }
        } else {
            listOf(Entry(postId, System.currentTimeMillis())) + current
        }
        write(next)
    }

    private fun write(entries: List<Entry>) {
        prefs.edit {
            putString(KEY, entries.joinToString(",") { "${it.postId}:${it.readAtEpochMs}" })
        }
        _entries.value = entries
    }

    private fun read(): List<Entry> =
        prefs.getString(KEY, "").orEmpty()
            .split(',')
            .mapNotNull { token ->
                val parts = token.split(':')
                val id = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
                Entry(id, parts.getOrNull(1)?.toLongOrNull() ?: 0L)
            }

    private companion object {
        const val KEY = "read_post_entries"
    }
}
