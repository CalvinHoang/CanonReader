package com.canonreader.app.widget

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.canonreader.app.data.CanonRepository
import com.canonreader.app.data.SavedStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** Resolved content rendered by [CanonPassageWidget]. */
data class WidgetPassage(
    val postId: Long,
    val authorName: String,
    val workTitle: String,
    val section: String,
    val compactBody: String,
    val expandedBody: String,
    val isSaved: Boolean,
    val canAdvance: Boolean,
)

/**
 * Manages per-widget selection state in SharedPreferences and resolves the current
 * passage against [CanonRepository]'s live publishing eligibility.
 */
@Singleton
class PassageWidgetRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val repository: CanonRepository,
    private val savedStore: SavedStore,
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mutex = Mutex()

    suspend fun resolvePassage(
        widgetId: Int,
        forceRotate: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): WidgetPassage? = mutex.withLock {
        val visible = repository.visiblePostAuthors()
        if (visible.isEmpty()) {
            clearCurrentSelection(widgetId)
            return@withLock null
        }

        val visibleIds = visible.map { it.first }.toHashSet()
        val currentId = readCurrentId(widgetId)
        val lastRotatedAt = prefs.getLong(keyLastRotated(widgetId), 0L)
        val currentStillValid = currentId != null && currentId in visibleIds
        val intervalElapsed = nowMs - lastRotatedAt >= ROTATION_INTERVAL_MS

        val chosenId = if (currentStillValid && !forceRotate && !intervalElapsed) {
            currentId
        } else {
            val recent = readRecentIds(widgetId)
            val lastAuthor = prefs.getString(keyLastAuthor(widgetId), null)
            val next = PassageSelector.selectNext(
                candidates = visible,
                currentId = currentId,
                recentIds = recent,
                lastAuthorId = lastAuthor,
            ) ?: return@withLock null
            saveSelection(
                widgetId = widgetId,
                postId = next.first,
                authorId = next.second,
                recent = (recent + next.first).takeLast(PassageSelector.MAX_RECENT),
                nowMs = nowMs,
            )
            next.first
        }

        val post = repository.post(chosenId) ?: return@withLock null
        val excerpts = PassageExcerptFormatter.format(post.html, post.excerpt)
        WidgetPassage(
            postId = post.id,
            authorName = post.authorName,
            workTitle = post.workTitle,
            section = post.section,
            compactBody = excerpts.compact,
            expandedBody = excerpts.expanded,
            isSaved = savedStore.isSaved(post.id),
            canAdvance = visible.size > 1,
        )
    }

    fun clearWidget(widgetId: Int) {
        prefs.edit {
            remove(keyCurrentId(widgetId))
            remove(keyLastAuthor(widgetId))
            remove(keyLastRotated(widgetId))
            remove(keyRecentIds(widgetId))
        }
    }

    private fun clearCurrentSelection(widgetId: Int) {
        prefs.edit { remove(keyCurrentId(widgetId)) }
    }

    private fun readCurrentId(widgetId: Int): Long? {
        val key = keyCurrentId(widgetId)
        if (!prefs.contains(key)) return null
        val id = prefs.getLong(key, NO_POST_ID)
        return id.takeIf { it >= 0L }
    }

    private fun readRecentIds(widgetId: Int): List<Long> =
        prefs.getString(keyRecentIds(widgetId), "").orEmpty()
            .split(',')
            .mapNotNull { it.toLongOrNull() }

    private fun saveSelection(
        widgetId: Int,
        postId: Long,
        authorId: String,
        recent: List<Long>,
        nowMs: Long,
    ) {
        prefs.edit {
            putLong(keyCurrentId(widgetId), postId)
            putString(keyLastAuthor(widgetId), authorId)
            putLong(keyLastRotated(widgetId), nowMs)
            putString(keyRecentIds(widgetId), recent.joinToString(","))
        }
    }

    private fun keyCurrentId(id: Int) = "w_${id}_current_id"
    private fun keyLastAuthor(id: Int) = "w_${id}_last_author"
    private fun keyLastRotated(id: Int) = "w_${id}_last_rotated"
    private fun keyRecentIds(id: Int) = "w_${id}_recent_ids"

    companion object {
        const val ROTATION_INTERVAL_MS = 60L * 60L * 1000L // 1 hour
        private const val PREFS_NAME = "canon_widget_state"
        private const val NO_POST_ID = -1L
    }
}
