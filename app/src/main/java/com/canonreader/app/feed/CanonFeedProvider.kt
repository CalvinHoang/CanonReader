package com.canonreader.app.feed

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.UriMatcher
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import com.canonreader.app.MainActivity
import com.canonreader.app.data.PicksRepository
import com.canonreader.app.data.ReadStore
import com.canonreader.app.domain.readingMinutes
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.runBlocking
import java.io.FileNotFoundException
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@EntryPoint
@InstallIn(SingletonComponent::class)
interface FeedProviderEntryPoint {
    fun picksRepository(): PicksRepository
    fun readStore(): ReadStore
}

/**
 * Read-only ContentProvider implementing the Lunar Home native reader feed contract.
 * Exposes the masthead (/meta), the picks that are out, today's first (/posts), and
 * their paintings (/image/<file>), which /posts points to in image_uri.
 */
class CanonFeedProvider : ContentProvider() {

    private val matcher = UriMatcher(UriMatcher.NO_MATCH).apply {
        addURI(AUTHORITY, PATH_META, CODE_META)
        addURI(AUTHORITY, PATH_POSTS, CODE_POSTS)
        addURI(AUTHORITY, "$PATH_IMAGE/*", CODE_IMAGE)
    }

    override fun onCreate(): Boolean = true

    private fun entryPoint(): FeedProviderEntryPoint? =
        context?.applicationContext?.let {
            EntryPointAccessors.fromApplication(it, FeedProviderEntryPoint::class.java)
        }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val ep = entryPoint() ?: return null
        return when (matcher.match(uri)) {
            CODE_META -> queryMeta()
            CODE_POSTS -> {
                val limit = uri.getQueryParameter("limit")?.toIntOrNull()?.coerceIn(1, 100) ?: DEFAULT_LIMIT
                val offset = uri.getQueryParameter("offset")?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                queryPosts(ep, offset, limit)
            }
            else -> null
        }
    }

    private fun queryMeta(): Cursor {
        val cursor = MatrixCursor(
            arrayOf("title", "subtitle", "accent_color", "accent_on_color", "gilt_color", "read_today", "daily_goal"),
        )
        // No daily goal: the page offers passages, it doesn't keep score.
        val today = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM"))
        cursor.addRow(arrayOf<Any?>("The Canon", today, ACCENT_COLOR, ACCENT_ON_COLOR, GILT_COLOR, 0, 0))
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
                "is_read",
                "reading_minutes",
                "open_extra_key",
                "image_uri",
            ),
        )
        val readIds = ep.readStore().readIds()
        val picks = runCatching { runBlocking { ep.picksRepository().out() } }.getOrDefault(emptyList())
        for (pick in picks.drop(offset).take(limit)) {
            cursor.addRow(
                arrayOf<Any?>(
                    pick.id,
                    pick.hook,
                    "",
                    pick.authorName,
                    pick.workTitle,
                    "",
                    0,
                    if (pick.id in readIds) 1 else 0,
                    readingMinutes(pick.words),
                    MainActivity.EXTRA_OPEN_POST_ID,
                    "content://$AUTHORITY/$PATH_IMAGE/${pick.image}",
                ),
            )
        }
        return cursor
    }

    /** Serves a painting straight from the APK. Only files named by a pick can be opened. */
    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
        val file = uri.lastPathSegment
        val known = matcher.match(uri) == CODE_IMAGE && mode == "r" &&
            runBlocking { entryPoint()?.picksRepository()?.all() }.orEmpty().any { it.image == file }
        if (!known) throw FileNotFoundException(uri.toString())
        return context!!.assets.openFd("${PicksRepository.ASSET_DIR}/$file")
    }

    override fun getType(uri: Uri): String? = when (matcher.match(uri)) {
        CODE_META -> "vnd.android.cursor.item/vnd.$AUTHORITY.meta"
        CODE_POSTS -> "vnd.android.cursor.dir/vnd.$AUTHORITY.posts"
        CODE_IMAGE -> "image/jpeg"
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
        const val PATH_IMAGE = "image"
        val POSTS_URI: Uri = Uri.parse("content://$AUTHORITY/$PATH_POSTS")

        private const val CODE_META = 1
        private const val CODE_POSTS = 2
        private const val CODE_IMAGE = 3
        private const val DEFAULT_LIMIT = 30
        private const val ACCENT_COLOR = 0xFF7A2418.toInt()     // CanonOxblood
        private const val ACCENT_ON_COLOR = 0xFFF5EDDC.toInt()  // CanonOnRibbon
        private const val GILT_COLOR = 0xFFB8913F.toInt()       // CanonGilt

        fun notifyChanged(context: Context) {
            runCatching { context.contentResolver.notifyChange(POSTS_URI, null) }
        }
    }
}
