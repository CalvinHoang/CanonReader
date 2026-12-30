package com.canonreader.app.feed

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.UriMatcher
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import com.canonreader.app.MainActivity
import com.canonreader.app.data.CanonRepository
import com.canonreader.app.data.DripSchedule
import com.canonreader.app.data.SavedStore
import com.canonreader.app.domain.toArrivalString
import com.canonreader.app.domain.toShortDisplayString
import com.canonreader.app.domain.toTimeString
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.runBlocking
import java.time.LocalDate

@EntryPoint
@InstallIn(SingletonComponent::class)
interface FeedProviderEntryPoint {
    fun canonRepository(): CanonRepository
    fun dripSchedule(): DripSchedule
    fun savedStore(): SavedStore
}

/**
 * Read-only ContentProvider implementing the Lunar Home native reader feed contract.
 * Exposes the publishing status (/meta) and published posts (/posts) without changing
 * any in-app UI or behavior.
 */
class CanonFeedProvider : ContentProvider() {

    private val matcher = UriMatcher(UriMatcher.NO_MATCH).apply {
        addURI(AUTHORITY, PATH_META, CODE_META)
        addURI(AUTHORITY, PATH_POSTS, CODE_POSTS)
    }

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val ctx = context?.applicationContext ?: return null
        val ep = EntryPointAccessors.fromApplication(ctx, FeedProviderEntryPoint::class.java)
        return when (matcher.match(uri)) {
            CODE_META -> queryMeta(ep)
            CODE_POSTS -> {
                val limit = uri.getQueryParameter("limit")?.toIntOrNull()?.coerceIn(1, 100) ?: DEFAULT_LIMIT
                val offset = uri.getQueryParameter("offset")?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                queryPosts(ep, offset, limit)
            }
            else -> null
        }
    }

    private fun queryMeta(ep: FeedProviderEntryPoint): Cursor {
        val cursor = MatrixCursor(arrayOf("title", "subtitle", "accent_color", "accent_on_color"))
        val subtitle = runCatching {
            runBlocking { buildMetaSubtitle(ep.canonRepository().total(), ep.dripSchedule()) }
        }.getOrDefault("")
        cursor.addRow(arrayOf<Any?>("Canon", subtitle, ACCENT_COLOR, ACCENT_ON_COLOR))
        return cursor
    }

    private fun queryPosts(ep: FeedProviderEntryPoint, offset: Int, limit: Int): Cursor {
        val cursor = MatrixCursor(
            arrayOf(
                "id",
                "title",
                "excerpt",
                "author",
                "source",
                "published_label",
                "is_saved",
                "open_extra_key",
            ),
        )
        val savedIds = ep.savedStore().entries.value.map { it.postId }.toHashSet()
        val posts = runCatching {
            runBlocking { ep.canonRepository().feedPage(offset = offset, limit = limit) }
        }.getOrDefault(emptyList())
        for (post in posts) {
            cursor.addRow(
                arrayOf<Any?>(
                    post.id,
                    post.title,
                    post.excerpt,
                    post.authorName,
                    post.workTitle,
                    post.publishedAt?.toShortDisplayString().orEmpty(),
                    if (post.id in savedIds) 1 else 0,
                    MainActivity.EXTRA_OPEN_POST_ID,
                ),
            )
        }
        return cursor
    }

    private fun buildMetaSubtitle(total: Int, drip: DripSchedule): String {
        if (drip.unlockAll.value) return "Archive open · $total posts"
        val today = drip.publishedToday(total)
        val next = drip.nextArrival(total)
        return when {
            next == null -> "All $total posts published"
            next.toLocalDate() == LocalDate.now(next.zone) ->
                "$today new today · next at ${next.toTimeString()}"
            else -> "$today new today · next ${next.toArrivalString()}"
        }
    }

    override fun getType(uri: Uri): String? = when (matcher.match(uri)) {
        CODE_META -> "vnd.android.cursor.item/vnd.$AUTHORITY.meta"
        CODE_POSTS -> "vnd.android.cursor.dir/vnd.$AUTHORITY.posts"
        else -> null
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("CanonFeedProvider is read-only")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("CanonFeedProvider is read-only")

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = throw UnsupportedOperationException("CanonFeedProvider is read-only")

    companion object {
        const val AUTHORITY = "com.canonreader.app.lunarfeed"
        const val PATH_META = "meta"
        const val PATH_POSTS = "posts"
        val POSTS_URI: Uri = Uri.parse("content://$AUTHORITY/$PATH_POSTS")

        private const val CODE_META = 1
        private const val CODE_POSTS = 2
        private const val DEFAULT_LIMIT = 30
        private const val ACCENT_COLOR = 0xFFE3B23C.toInt()
        private const val ACCENT_ON_COLOR = 0xFF111111.toInt()

        fun notifyChanged(context: Context) {
            runCatching { context.contentResolver.notifyChange(POSTS_URI, null) }
        }
    }
}
