package com.canonreader.app.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import javax.inject.Inject
import javax.inject.Singleton

/** A short, self-contained passage with a painting, cut from [postId] by pipeline/picks.py. */
data class Pick(
    val id: Long,
    /** A line from the passage itself, used as the headline. */
    val hook: String,
    val html: String,
    val words: Int,
    /** File name under assets/picks. */
    val image: String,
    val painting: String,
    val artist: String,
    val postId: Long,
    val authorName: String,
    val workId: String,
    val workTitle: String,
    val translator: String?,
) {
    /** Where the painting is, by the prefix picks.py gives its file. */
    val museum: String
        get() = if (image.startsWith("aic-")) "Art Institute of Chicago, CC0" else "The Met, Open Access"
}

@Singleton
class PicksRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val canon: CanonRepository,
    private val readStore: ReadStore,
) {
    private val mutex = Mutex()
    @Volatile private var loaded: List<Pick>? = null

    suspend fun all(): List<Pick> = loaded ?: mutex.withLock {
        loaded ?: load().also { loaded = it }
    }

    suspend fun pick(id: Long): Pick? = all().firstOrNull { it.id == id }

    /** A pick at random, unread if there is one. */
    suspend fun random(except: Long? = null): Pick? {
        val picks = all().filter { it.id != except }
        val read = readStore.readIds()
        return picks.filter { it.id !in read }.ifEmpty { picks }.randomOrNull()
    }

    private suspend fun load(): List<Pick> = withContext(Dispatchers.IO) {
        val json = JSONArray(context.assets.open("$ASSET_DIR/picks.json").bufferedReader().use { it.readText() })
        (0 until json.length()).mapNotNull { n ->
            val o = json.getJSONObject(n)
            val work = o.getString("work")
            // Looked up by place in the work, since feed ids move when the corpus grows.
            val post = canon.postInWork(work, o.getInt("seq")) ?: return@mapNotNull null
            Pick(
                id = ID_BASE + n,
                hook = o.getString("hook"),
                html = o.getString("html"),
                words = o.getInt("words"),
                image = o.getString("image"),
                painting = o.getString("painting"),
                artist = o.getString("artist"),
                postId = post.id,
                authorName = post.authorName,
                workId = post.workId,
                workTitle = post.workTitle,
                translator = post.translator,
            )
        }
    }

    companion object {
        const val ASSET_DIR = "picks"

        /**
         * Pick ids sit far above post ids, so a pick can travel through the same
         * open-post extra and read store. Only append to the list in picks.py: an id
         * is its position.
         */
        const val ID_BASE = 1_000_000L

        fun isPick(id: Long): Boolean = id in ID_BASE until 2_000_000L
    }
}
