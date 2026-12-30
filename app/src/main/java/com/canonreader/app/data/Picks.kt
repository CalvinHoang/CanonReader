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
    val authorName: String,
    val workId: String,
    val workTitle: String,
    val translator: String?,
)

/** A pick on the front page since [since] (an epoch day). */
data class PickSlot(val index: Int, val since: Long)

/** Which passages are on the front page. */
object PickRotation {
    const val SLOTS = 4

    /** Days a passage waits before another takes its place. */
    const val PATIENCE_DAYS = 3L

    /**
     * Today's passages. One that was finished before today, or that has been ignored for
     * [PATIENCE_DAYS], gives way to the next in the list; the rest stay where they are.
     * [readOn] gives the epoch day a pick was last finished, or null. [cursor] is the index to
     * continue from, and the new one is returned with the slots.
     */
    fun next(slots: List<PickSlot>, cursor: Int, total: Int, today: Long, readOn: (Int) -> Long?): Pair<List<PickSlot>, Int> {
        fun stays(slot: PickSlot): Boolean {
            val read = readOn(slot.index)?.takeIf { it >= slot.since }
            return slot.index < total && if (read != null) read >= today else today - slot.since < PATIENCE_DAYS
        }

        val kept = slots.take(SLOTS).filter(::stays)
        val fresh = mutableListOf<PickSlot>()
        val leaving = slots.map { it.index }.toSet()
        // Unread passages first, then any, so the list can go round again.
        val order = (0 until total).map { (cursor + it) % total }.filter { it !in leaving }
        val queue = order.sortedBy { readOn(it) != null }
        var at = cursor
        for (index in queue.take((SLOTS - kept.size).coerceAtLeast(0))) {
            fresh += PickSlot(index, today)
            at = (index + 1) % total
        }
        return (fresh + kept) to at
    }
}

@Singleton
class PicksRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val canon: CanonRepository,
    private val readStore: ReadStore,
) {
    private val prefs = context.getSharedPreferences("picks", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    @Volatile private var loaded: List<Pick>? = null

    suspend fun all(): List<Pick> = loaded ?: mutex.withLock {
        loaded ?: load().also { loaded = it }
    }

    suspend fun pick(id: Long): Pick? = all().firstOrNull { it.id == id }

    /** A pick currently in the front-page cycle, along with whether it was read in this cycle. */
    data class OutPick(val pick: Pick, val isRead: Boolean)

    /** The passages on the front page that are still to be read, newest first. */
    suspend fun out(): List<Pick> = outWithState().filterNot { it.isRead }.map { it.pick }

    /** All passages in the current cycle, including those already read today so they stay visible. */
    suspend fun outWithState(): List<OutPick> {
        val picks = all()
        return mutex.withLock {
            val readOn = readStore.entries.value.associate { it.postId to it.epochDay() }
            val today = LocalDate.now().toEpochDay()
            val before = readSlots()
            val (slots, cursor) = PickRotation.next(before, prefs.getInt(KEY_CURSOR, 0), picks.size, today) { readOn[ID_BASE + it] }
            if (slots != before) {
                prefs.edit {
                    putString(KEY_SLOTS, slots.joinToString(",") { "${it.index}:${it.since}" })
                    putInt(KEY_CURSOR, cursor)
                }
            }
            val mapped = slots.map { slot ->
                val isRead = readOn[ID_BASE + slot.index]?.let { it >= slot.since } == true
                OutPick(picks[slot.index], isRead)
            }
            mapped.filterNot { it.isRead } + mapped.filter { it.isRead }
        }
    }

    private fun readSlots(): List<PickSlot> = prefs.getString(KEY_SLOTS, "").orEmpty().split(',').mapNotNull { entry ->
        val (index, since) = entry.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
        PickSlot(index.toIntOrNull() ?: return@mapNotNull null, since.toLongOrNull() ?: return@mapNotNull null)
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
        private const val KEY_SLOTS = "slots"
        private const val KEY_CURSOR = "cursor"

        fun isPick(id: Long): Boolean = id >= ID_BASE
    }
}
