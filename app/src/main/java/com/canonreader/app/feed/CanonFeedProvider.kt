package com.canonreader.app.feed

import android.content.ContentProvider
import com.canonreader.app.data.artFile
import com.canonreader.app.data.localName
import android.content.ContentValues
import android.content.Context
import android.content.UriMatcher
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.canonreader.app.MainActivity
import com.canonreader.app.R
import com.canonreader.app.data.FrontPage
import com.canonreader.app.data.PicksRepository
import com.canonreader.app.data.preferences.ThemeMode
import com.canonreader.app.data.preferences.ThemePreferences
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
    fun frontPage(): FrontPage
    fun picksRepository(): PicksRepository
    fun themePreferences(): ThemePreferences
}

/**
 * Read-only ContentProvider implementing the Lunar Home native reader feed contract.
 * Exposes the masthead and the page's look (/meta), the front page's books and passages
 * (/posts), their paintings (/image/<file>), which /posts points to in image_uri, and the
 * look's fonts (/font/<file>). The contract is in lunar-home's docs/reader-feeds.md.
 */
class CanonFeedProvider : ContentProvider() {

    private val matcher = UriMatcher(UriMatcher.NO_MATCH).apply {
        addURI(AUTHORITY, PATH_META, CODE_META)
        addURI(AUTHORITY, PATH_POSTS, CODE_POSTS)
        addURI(AUTHORITY, "$PATH_IMAGE/*", CODE_IMAGE)
        addURI(AUTHORITY, "$PATH_FONT/*", CODE_FONT)
    }

    override fun onCreate(): Boolean = true

    private fun entryPoint(): FeedProviderEntryPoint? =
        context?.applicationContext?.let {
            EntryPointAccessors.fromApplication(it, FeedProviderEntryPoint::class.java)
        }

    @Volatile
    private var cachedImageNames: Set<String>? = null

    private fun allowedImages(): Set<String> {
        cachedImageNames?.let { return it }
        val loaded = runCatching {
            runBlocking { entryPoint()?.picksRepository()?.all() }.orEmpty().mapTo(mutableSetOf()) { it.image }
        }.getOrDefault(emptySet())
        if (loaded.isNotEmpty()) cachedImageNames = loaded
        return loaded
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val ctx = context?.applicationContext ?: return null
        FeedCallerAuth.requireAuthorizedCaller(ctx)
        val ep = entryPoint() ?: return null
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
        val cursor = MatrixCursor(
            arrayOf("title", "subtitle", "accent_color", "accent_on_color", "gilt_color", "read_today", "daily_goal", "style"),
        )
        // No daily goal: the page offers passages, it doesn't keep score.
        val today = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM"))
        cursor.addRow(arrayOf<Any?>("The Canon", today, ACCENT_COLOR, ACCENT_ON_COLOR, GILT_COLOR, 0, 0, style(ep.themePreferences().themeMode.value)))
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
                "section",
            ),
        )
        val rows = runCatching { runBlocking { ep.frontPage().rows() } }.getOrDefault(emptyList())
        for (row in rows.drop(offset).take(limit)) {
            cursor.addRow(
                arrayOf<Any?>(
                    row.id,
                    row.title,
                    row.excerpt,
                    row.author,
                    row.source,
                    "",
                    0,
                    // Keep finished cycle passages visible on the feed, marked as read.
                    if (row.isRead) 1 else 0,
                    row.minutes,
                    if (row.continuation) MainActivity.EXTRA_NEXT_SET else MainActivity.EXTRA_OPEN_POST_ID,
                    if (row.image.isBlank()) "" else "content://$AUTHORITY/$PATH_IMAGE/${row.image}",
                    row.section,
                ),
            )
        }
        return cursor
    }

    /** Serves the fonts [style] names, and nothing else. */
    private fun openFont(uri: Uri): AssetFileDescriptor {
        val font = FONTS[uri.lastPathSegment] ?: throw FileNotFoundException(uri.toString())
        val resources = context!!.resources
        val pipe = openPipeHelper(uri, "font/ttf", null, font) { output, _, _, _, id ->
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(output).use { out ->
                    resources.openRawResource(id!!).use { it.copyTo(out) }
                }
            }
        }
        return AssetFileDescriptor(pipe, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    /** Serves a painting straight from the APK. Only files named by a pick can be opened. */
    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
        val ctx = context?.applicationContext ?: throw FileNotFoundException(uri.toString())
        FeedCallerAuth.requireAuthorizedCaller(ctx)
        if (matcher.match(uri) == CODE_FONT && mode == "r") return openFont(uri)
        val file = uri.lastPathSegment
        if (matcher.match(uri) == CODE_IMAGE && mode == "r" && file != null && localName.matches(file)) {
            val visible = runBlocking { entryPoint()?.frontPage()?.rows().orEmpty().any { it.image == file } }
            if (!visible) throw FileNotFoundException(file)
            val image = ctx.artFile(file)
            return AssetFileDescriptor(ParcelFileDescriptor.open(image, ParcelFileDescriptor.MODE_READ_ONLY), 0, image.length())
        }
        val known = matcher.match(uri) == CODE_IMAGE && mode == "r" &&
            file != null && !file.contains("..") && file in allowedImages()
        if (!known) throw FileNotFoundException(uri.toString())
        return context!!.assets.openFd("${PicksRepository.ASSET_DIR}/$file")
    }

    override fun getType(uri: Uri): String? = when (matcher.match(uri)) {
        CODE_META -> "vnd.android.cursor.item/vnd.$AUTHORITY.meta"
        CODE_POSTS -> "vnd.android.cursor.dir/vnd.$AUTHORITY.posts"
        CODE_IMAGE -> "image/jpeg"
        CODE_FONT -> "font/ttf"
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
        const val PATH_FONT = "font"
        val POSTS_URI: Uri = Uri.parse("content://$AUTHORITY/$PATH_POSTS")

        private const val CODE_META = 1
        private const val CODE_POSTS = 2
        private const val CODE_IMAGE = 3
        private const val CODE_FONT = 4
        private const val DEFAULT_LIMIT = 30
        private const val ACCENT_COLOR = 0xFF7A2418.toInt()     // CanonOxblood
        private const val ACCENT_ON_COLOR = 0xFFF5EDDC.toInt()  // CanonOnRibbon
        private const val GILT_COLOR = 0xFFB8913F.toInt()       // CanonGilt

        private val FONTS = mapOf(
            "cinzel_regular.ttf" to R.font.cinzel_regular,
            "cinzel_bold.ttf" to R.font.cinzel_bold,
            "eb_garamond_regular.ttf" to R.font.eb_garamond_regular,
            "eb_garamond_semibold.ttf" to R.font.eb_garamond_semibold,
        )

        // Ink on vellum under the oxblood ribbon, or the theme's dark palette
        private const val LIGHT = """"background": "#F5EDDC", "text": "#2B2118", "muted": "#6B5A48", "accent": "#7A2418""""
        private const val DARK = """"background": "#17130F", "text": "#F2E9D8", "muted": "#B5A894", "accent": "#B8913F""""

        /** Light unless the app itself is set to dark. */
        internal fun style(theme: ThemeMode): String = """{
            ${if (theme == ThemeMode.DARK) DARK else LIGHT},
            "title_size": 25, "body_size": 16, "hide_read": false,
            "fonts": {
                "masthead": [{"file": "cinzel_regular.ttf"}, {"file": "cinzel_bold.ttf", "weight": 700}],
                "title": [{"file": "eb_garamond_semibold.ttf", "weight": 600}],
                "body": [{"file": "eb_garamond_regular.ttf"}, {"file": "eb_garamond_semibold.ttf", "weight": 600}]
            },
            "masthead": {
                "background": "${if (theme == ThemeMode.DARK) "#4E1911" else "#7A2418"}", "content": "#F5EDDC", "pinned": true,
                "parts": [
                    {"text": "THE ", "size": 13, "spacing": 1.5, "color": "#E9D6A8"},
                    {"text": "CANON", "size": 21, "spacing": 2, "weight": 700}
                ]
            }
        }"""

        fun notifyChanged(context: Context) {
            runCatching { context.contentResolver.notifyChange(POSTS_URI, null) }
        }
    }
}
