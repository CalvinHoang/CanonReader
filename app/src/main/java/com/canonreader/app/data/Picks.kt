package com.canonreader.app.data

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.time.LocalDate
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
    /** The first part of the work, for reading it from the start. */
    val workStartId: Long,
    val authorName: String,
    val workId: String,
    val workTitle: String,
    val translator: String?,
)

/** Which picks are out: [PER_DAY] new ones each day, then round again once all have run. */
object PickCalendar {
    const val PER_DAY = 2

    /** Days already on the calendar at first launch, so the page doesn't open nearly empty. */
    const val BACKLOG_DAYS = 2

    /** Indices of the picks that are out on [day] (0 = the calendar's first), newest day first. */
    fun out(day: Int, total: Int): List<Int> {
        if (total <= 0 || day < 0) return emptyList()
        val rounds = (total + PER_DAY - 1) / PER_DAY
        return (0..minOf(day, rounds - 1)).flatMap { back ->
            val first = ((day - back) % rounds) * PER_DAY
            (first until minOf(first + PER_DAY, total))
        }
    }
}

@Singleton
class PicksRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val canon: CanonRepository,
) {
    private val prefs = context.getSharedPreferences("picks", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    @Volatile private var loaded: List<Pick>? = null

    suspend fun all(): List<Pick> = loaded ?: mutex.withLock {
        loaded ?: load().also { loaded = it }
    }

    suspend fun pick(id: Long): Pick? = all().firstOrNull { it.id == id }

    /** Everything out so far, today's first. */
    suspend fun out(): List<Pick> {
        val picks = all()
        return PickCalendar.out(calendarDay(), picks.size).map { picks[it] }
    }

    private fun calendarDay(): Int {
        val today = LocalDate.now().toEpochDay()
        if (!prefs.contains(KEY_START_DAY)) {
            prefs.edit { putLong(KEY_START_DAY, today - PickCalendar.BACKLOG_DAYS) }
        }
        return (today - prefs.getLong(KEY_START_DAY, today)).coerceAtLeast(0).toInt()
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
                workStartId = canon.postInWork(work, 0)?.id ?: post.id,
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
        private const val KEY_START_DAY = "start_epoch_day"

        fun isPick(id: Long): Boolean = id >= ID_BASE
    }
}
