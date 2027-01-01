package com.canonreader.app.data

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/** A book in the set drawn on [since] (an epoch day), at [part] (0-based). */
data class MixSlot(val workId: String, val part: Int, val since: Long)

/** A work the lottery can draw, with the first part not read yet. */
data class MixBook(val workId: String, val authorId: String, val nextPart: Int, /** Some of it has been read. */ val begun: Boolean)

/** Draws an author, then one of their works, so one with many books comes up no more than one with a single book. */
private fun List<MixBook>.draw(random: Random): MixBook {
    val author = map { it.authorId }.distinct().random(random)
    return filter { it.authorId == author }.random(random)
}

/**
 * Which books are in the front page's set of four. The books are a lottery; the parts of each
 * come in order. A set lasts until the day ends or the reader asks for another.
 */
object MixRotation {
    const val SLOTS = 4

    /**
     * The set to show, or with [shuffle] a new one. No author comes up twice in a set, and a book
     * passed over in the last set sits this one out, as long as there are others to draw.
     */
    fun next(
        slots: List<MixSlot>,
        books: List<MixBook>,
        today: Long,
        random: Random,
        shuffle: Boolean = false,
        isRead: (MixSlot) -> Boolean,
        isStarted: (MixSlot) -> Boolean,
    ): List<MixSlot> {
        val byId = books.associateBy { it.workId }
        // A book that leaves the lottery leaves the set too, and another fills its place.
        val current = slots.filter { it.since == today && (isRead(it) || it.workId in byId) }.take(SLOTS)
        val kept = if (shuffle) emptyList() else current
        val passedOver = slots.filter { it !in kept && !isRead(it) && !isStarted(it) }.map { it.workId }.toSet()
        val authors = kept.mapNotNull { byId[it.workId]?.authorId }.toMutableSet()
        val left = books.filter { book -> kept.none { it.workId == book.workId } }.toMutableList()
        val fresh = mutableListOf<MixSlot>()
        while (kept.size + fresh.size < SLOTS && left.isNotEmpty()) {
            val new = left.filter { it.workId !in passedOver }
            val book = new.filter { it.authorId !in authors }
                .ifEmpty { new }
                .ifEmpty { left.filter { it.authorId !in authors } }
                .ifEmpty { left }
                .draw(random)
            fresh += MixSlot(book.workId, book.nextPart, today)
            authors += book.authorId
            left -= book
        }
        return kept + fresh
    }
}

/** The books the lottery is limited to, when the reader has limited it. */
object MixPool {
    /**
     * [pool] at [size] books: those finished drop out and others take their places, books already
     * begun first and then new authors. One made smaller keeps the begun ones.
     */
    fun fill(pool: List<String>, books: List<MixBook>, size: Int, random: Random): List<String> {
        val byId = books.associateBy { it.workId }
        val kept = pool.mapNotNull(byId::get).let { if (it.size > size) it.sortedByDescending(MixBook::begun).take(size) else it }.toMutableList()
        while (kept.size < size) {
            val left = books - kept.toSet()
            if (left.isEmpty()) break
            val authors = kept.map { it.authorId }.toSet()
            kept += left.filter { it.begun }
                .ifEmpty { left.filter { it.authorId !in authors } }
                .ifEmpty { left }
                .draw(random)
        }
        return kept.map { it.workId }
    }

    /** [pool] with another book in place of [workId]. */
    fun swap(pool: List<String>, workId: String, books: List<MixBook>, random: Random): List<String> {
        val others = books.filter { it.workId !in pool }
        if (workId !in pool || others.isEmpty()) return pool
        val authors = books.filter { it.workId in pool && it.workId != workId }.map { it.authorId }.toSet()
        val new = others.filter { it.authorId !in authors }.ifEmpty { others }.draw(random)
        return pool.map { if (it == workId) new.workId else it }
    }
}

/** Four books by lottery, each at the reader's next part. */
@Singleton
class MixRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val canon: CanonRepository,
    private val readStore: ReadStore,
    private val store: BookStore,
    private val books: BooksRepository,
) {
    private val prefs = context.getSharedPreferences("mix", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    data class Out(val book: OpenBook, val isRead: Boolean)

    private val _size = MutableStateFlow(prefs.getInt(KEY_SIZE, ALL))
    /** How many books the lottery draws from: one of [SIZES]. */
    val size: StateFlow<Int> = _size.asStateFlow()

    private val _changes = MutableStateFlow(0)
    /** Goes up when the reader shuffles or changes the lottery, and when the day changes. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    data class Today(
        val rows: List<Out> = emptyList(),
        val heading: String = "Today",
        val nextToken: Long? = null,
        val nextLabel: String = "Read another four",
    ) {
        val complete get() = rows.isNotEmpty() && rows.all { it.isRead }
    }

    suspend fun out(): List<Out> = today().rows

    /** Keep the rows, heading and continuation action on the same draw. */
    suspend fun today(): Today {
        val (slots, token) = mutex.withLock {
            draw(shuffle = false) to prefs.getLong(KEY_TOKEN, 0L)
        }
        val parts = canon.partIds()
        val rows = slots.mapNotNull { slot ->
            val post = canon.postInWork(slot.workId, slot.part) ?: return@mapNotNull null
            val count = parts[slot.workId]?.size ?: return@mapNotNull null
            Out(OpenBook(Book(slot.workId, slot.part), post, count, store.place(post)), readStore.isRead(post.id))
        }.sortedBy { it.isRead }
        val finished = rows.isNotEmpty() && rows.all { it.isRead }
        val count = readStore.entries.value.count {
            !PicksRepository.isPick(it.postId) && it.epochDay() == slots.firstOrNull()?.since
        }
        val heading = when {
            finished -> "${rows.size} of ${rows.size} completed"
            else -> "Today"
        } + if (count > MixRotation.SLOTS) " · $count passages read today" else ""
        val available = if (finished) candidates().size else 0
        return Today(rows, heading, if (available > 0) token else null,
            if (available >= MixRotation.SLOTS) "Read another four" else "Keep reading")
    }

    /** Ignore double taps and actions from an old launcher or widget snapshot. */
    suspend fun advance(token: Long) {
        mutex.withLock {
            val slots = draw(shuffle = false)
            if (token <= 0 || prefs.getLong(KEY_TOKEN, 0L) != token || slots.isEmpty()) return
            val ids = canon.partIds()
            val read = readStore.readIds()
            if (slots.any { ids[it.workId]?.getOrNull(it.part) !in read }) return
            draw(shuffle = true)
        }
        _changes.update { it + 1 }
    }

    /** Replaces the set with a new one. */
    suspend fun shuffle() {
        mutex.withLock { draw(shuffle = true) }
        _changes.update { it + 1 }
    }

    /** The date has changed while the app is running, so the set is out of date. */
    fun dayChanged() = _changes.update { it + 1 }

    fun setSize(size: Int) {
        prefs.edit { putInt(KEY_SIZE, size) }
        _size.value = size
        _changes.update { it + 1 }
    }

    /** The books the lottery is limited to, or none when it draws on all of them. */
    suspend fun pool(): List<BookOffer> =
        mutex.withLock { if (size.value == ALL) emptyList() else fillPool(candidates()) }.mapNotNull { books.offer(it) }

    /** Takes [workId] out of the pool and draws another. */
    suspend fun swap(workId: String) {
        mutex.withLock { savePool(MixPool.swap(readPool(), workId, candidates(), Random.Default)) }
        _changes.update { it + 1 }
    }

    private suspend fun draw(shuffle: Boolean): List<MixSlot> {
        val parts = canon.partIds()
        val read = readStore.readIds()
        val all = candidates()
        val pool = if (size.value == ALL) null else fillPool(all).toSet()
        val before = readSlots()
        val next = MixRotation.next(
            slots = before,
            books = if (pool == null) all else all.filter { it.workId in pool },
            today = LocalDate.now().toEpochDay(),
            random = Random.Default,
            shuffle = shuffle,
            isRead = { slot -> parts[slot.workId]?.getOrNull(slot.part) in read },
            isStarted = { store.place(it.workId, it.part) > 0f },
        )
        if (next != before || !prefs.contains(KEY_TOKEN)) {
            prefs.edit {
                putString(KEY_SLOTS, next.joinToString(",") { "${it.workId}:${it.part}:${it.since}" })
                putLong(KEY_TOKEN, java.security.SecureRandom().nextLong().ushr(2) or (1L shl 61))
            }
        }
        return next
    }

    private fun fillPool(all: List<MixBook>): List<String> =
        MixPool.fill(readPool(), all, size.value, Random.Default).also(::savePool)

    private fun readPool(): List<String> = prefs.getString(KEY_POOL, "").orEmpty().split(',').filter { it.isNotEmpty() }

    private fun savePool(pool: List<String>) {
        if (pool != readPool()) prefs.edit { putString(KEY_POOL, pool.joinToString(",")) }
    }

    /** Every work with something left to read, apart from the reader's own books, which are always on the front page. */
    private suspend fun candidates(): List<MixBook> {
        val parts = canon.partIds()
        val read = readStore.readIds()
        val shelf = store.shelf.value
        return canon.authors().flatMap { canon.works(it.id) }.filter { shelf.book(it.id)?.open != true }.mapNotNull { work ->
            val ids = parts[work.id].orEmpty()
            val next = books.nextPart(work.id)
            if (next !in ids.indices || ids[next] in read) return@mapNotNull null
            MixBook(work.id, work.authorId, next, begun = next > 0 || store.place(work.id, next) > 0f)
        }
    }

    private fun readSlots(): List<MixSlot> = prefs.getString(KEY_SLOTS, "").orEmpty().split(',').mapNotNull { entry ->
        val (work, part, since) = entry.split(':').takeIf { it.size == 3 } ?: return@mapNotNull null
        MixSlot(work, part.toIntOrNull() ?: return@mapNotNull null, since.toLongOrNull() ?: return@mapNotNull null)
    }

    companion object {
        /** The size that stands for every book. */
        const val ALL = 0
        val SIZES = listOf(ALL, 4, 8, 12)

        private const val KEY_TOKEN = "draw_token"
        private const val KEY_SLOTS = "slots"
        private const val KEY_SIZE = "size"
        private const val KEY_POOL = "pool"
    }
}
