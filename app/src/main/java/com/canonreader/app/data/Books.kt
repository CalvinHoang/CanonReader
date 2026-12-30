package com.canonreader.app.data

import android.content.Context
import androidx.core.content.edit
import com.canonreader.app.domain.Post
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/** A work being read: [nextPart] (0-based) waits until it is finished, however long that takes. */
data class Book(
    val workId: String,
    val nextPart: Int = 0,
    val lastReadAt: Long = 0L,
    /** False once put down. The book keeps its place for when it is picked up again. */
    val open: Boolean = true,
)

/**
 * The books on the go, in turn order: the first is the one to read next, and finishing a part
 * sends its book to the back. Nothing here depends on the date.
 */
data class Shelf(val books: List<Book> = emptyList()) {
    val open: List<Book> get() = books.filter { it.open }
    val putDown: List<Book> get() = books.filterNot { it.open }
    val isFull: Boolean get() = open.size >= MAX_OPEN

    fun book(workId: String): Book? = books.firstOrNull { it.workId == workId }

    /** Opens a new book at the front, or picks a put-down one back up where it was left or, if given, at [part]. */
    fun start(workId: String, part: Int? = null): Shelf {
        val book = (book(workId) ?: Book(workId)).let { if (part == null || it.open && it in books) it else it.copy(nextPart = part) }
        if (isFull || (book in open)) return this
        return Shelf(listOf(book.copy(open = true)) + books.filterNot { it.workId == workId })
    }

    fun putDown(workId: String): Shelf =
        Shelf(books.map { if (it.workId == workId) it.copy(open = false) else it })

    fun touched(workId: String, now: Long): Shelf =
        Shelf(books.map { if (it.workId == workId) it.copy(lastReadAt = now) else it })

    /** [part] was read to its end. Only the waiting part moves a book on; the last one ends it. */
    fun finished(workId: String, part: Int, parts: Int, now: Long): Shelf {
        val book = book(workId)?.takeIf { it.open && it.nextPart == part } ?: return this
        val others = books.filterNot { it.workId == workId }
        if (part + 1 >= parts) return Shelf(others)
        return Shelf(others + book.copy(nextPart = part + 1, lastReadAt = now))
    }

    /** Takes back [finished], when the reader unmarks the part just before the waiting one. */
    fun unfinished(workId: String, part: Int): Shelf =
        Shelf(books.map { if (it.workId == workId && it.nextPart == part + 1) it.copy(nextPart = part) else it })

    companion object {
        const val MAX_OPEN = 3
    }
}

/** A book with the part that is waiting. */
data class OpenBook(val book: Book, val part: Post, val parts: Int, /** How far into the part, 0 to 1. */ val place: Float)

/** A place kept inside an unfinished part, last read [at]. */
data class HalfRead(val workId: String, val part: Int, val place: Float, val at: Long)

/** How much of a work has been read: whole parts, and words, which count the unfinished parts too. */
data class ReadSoFar(val parts: Int = 0, val words: Int = 0) {
    operator fun plus(other: ReadSoFar) = ReadSoFar(parts + other.parts, words + other.words)
}

/** Keeps the [Shelf] and the reader's place inside each unfinished part. */
@Singleton
class BookStore @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("books", Context.MODE_PRIVATE)

    private val _shelf = MutableStateFlow(readShelf())
    val shelf: StateFlow<Shelf> = _shelf.asStateFlow()

    fun start(workId: String, part: Int? = null) = update { it.start(workId, part) }
    fun putDown(workId: String) = update { it.putDown(workId) }

    fun finished(post: Post, parts: Int) {
        clearPlace(post)
        update { it.finished(post.workId, post.workSeq, parts, System.currentTimeMillis()) }
    }

    fun unfinished(post: Post) = update { it.unfinished(post.workId, post.workSeq) }

    /** How far into [post] the reader got: 0 is the top of the text, 1 its end. */
    fun place(post: Post): Float = place(post.workId, post.workSeq)

    fun place(workId: String, part: Int): Float = prefs.getFloat(placeKey(workId, part), 0f)

    fun savePlace(post: Post, place: Float) {
        if (place <= 0f) return clearPlace(post)
        val key = placeKey(post.workId, post.workSeq)
        prefs.edit {
            putFloat(key, place.coerceAtMost(1f))
            putLong(AT + key, System.currentTimeMillis())
            remove(AWAY + key)
        }
        update { it.touched(post.workId, System.currentTimeMillis()) }
    }

    private fun clearPlace(post: Post) = prefs.edit {
        val key = placeKey(post.workId, post.workSeq)
        listOf(key, AT + key, AWAY + key).forEach(::remove)
    }

    /** Every unfinished part, the last one read first, apart from those the reader has put [away]. */
    fun halfRead(): List<HalfRead> = prefs.all.mapNotNull { (key, place) ->
        if (!key.startsWith(PLACE) || place !is Float || prefs.getBoolean(AWAY + key, false)) return@mapNotNull null
        val part = key.substringAfterLast('_').toIntOrNull() ?: return@mapNotNull null
        HalfRead(key.removePrefix(PLACE).substringBeforeLast('_'), part, place, prefs.getLong(AT + key, 0L))
    }.sortedByDescending { it.at }

    /** Takes a part out of [halfRead] until it is next read. Its place is kept. */
    fun away(post: Post) = prefs.edit { putBoolean(AWAY + placeKey(post.workId, post.workSeq), true) }

    /** The furthest place in each unfinished part of each work. */
    fun places(): Map<String, Map<Int, Float>> = prefs.all.entries
        .filter { (key, place) -> key.startsWith(PLACE) && place is Float }
        .groupBy({ it.key.removePrefix(PLACE).substringBeforeLast('_') }) { it.key.substringAfterLast('_').toInt() to it.value as Float }
        .mapValues { it.value.toMap() }

    // By place in the work, since post ids move when the corpus grows.
    private fun placeKey(workId: String, part: Int) = "$PLACE${workId}_$part"

    @Synchronized
    private fun update(change: (Shelf) -> Shelf) {
        val next = change(_shelf.value)
        if (next == _shelf.value) return
        val json = JSONArray()
        next.books.forEach {
            json.put(
                JSONObject().put("work", it.workId).put("next", it.nextPart).put("read", it.lastReadAt).put("open", it.open),
            )
        }
        prefs.edit { putString(KEY_SHELF, json.toString()) }
        _shelf.value = next
    }

    private fun readShelf(): Shelf = runCatching {
        val json = JSONArray(prefs.getString(KEY_SHELF, "[]"))
        Shelf(
            (0 until json.length()).map(json::getJSONObject).map {
                Book(it.getString("work"), it.getInt("next"), it.getLong("read"), it.getBoolean("open"))
            },
        )
    }.getOrDefault(Shelf())

    private companion object {
        const val KEY_SHELF = "shelf"
        const val PLACE = "place_"
        const val AT = "at_"
        const val AWAY = "away_"
    }
}

/** A work the front page can offer, with the part the reader would start at. */
data class BookOffer(val workId: String, val title: String, val authorName: String, val parts: Int, val nextPart: Int)

/** Resolves the shelf against the texts. */
@Singleton
class BooksRepository @Inject constructor(
    private val store: BookStore,
    private val canon: CanonRepository,
    private val readStore: ReadStore,
) {
    val shelf: StateFlow<Shelf> = store.shelf

    suspend fun open(): List<OpenBook> = store.shelf.value.open.mapNotNull { book ->
        val work = canon.work(book.workId) ?: return@mapNotNull null
        val part = canon.postInWork(book.workId, book.nextPart) ?: return@mapNotNull null
        OpenBook(book, part, work.postCount, store.place(part))
    }

    /** What to start next: books put down come first, then short ones. Empty when three are open. */
    suspend fun offers(): List<BookOffer> {
        val shelf = store.shelf.value
        if (shelf.isFull) return emptyList()
        val ids = shelf.putDown.map { it.workId } + SHORT_WORKS.filter { shelf.book(it) == null }
        return ids.take(OFFERS).mapNotNull { offer(it) }
    }

    suspend fun offer(workId: String): BookOffer? = canon.work(workId)?.let {
        BookOffer(it.id, it.title, canon.authorName(it.authorId), it.postCount, nextPart(workId))
    }

    /** How much of each work has been read; works not begun are left out. */
    suspend fun progress(): Map<String, ReadSoFar> {
        val read = readStore.readIds()
        val words = canon.partWords()
        val places = store.places()
        return canon.partIds().mapValues { (workId, ids) ->
            ids.foldIndexed(ReadSoFar()) { part, sum, id ->
                val length = words[id] ?: 0
                val place = places[workId]?.get(part)
                when {
                    id in read -> sum + ReadSoFar(1, length)
                    place != null -> sum + ReadSoFar(0, (length * place).toInt())
                    else -> sum
                }
            }
        }.filterValues { it.words > 0 }
    }

    /**
     * Parts left partway through, the last one read first. Not those waiting on the shelf, which
     * the front page shows anyway, nor those the reader only glanced at.
     */
    suspend fun halfRead(): List<OpenBook> {
        val read = readStore.readIds()
        val ids = canon.partIds()
        val begun = store.halfRead().mapNotNull { half ->
            val id = ids[half.workId]?.getOrNull(half.part) ?: return@mapNotNull null
            val waiting = store.shelf.value.book(half.workId)?.let { it.open && it.nextPart == half.part } == true
            if (id in read || waiting) null else id to half
        }.toMap()
        return canon.postsByIds(begun.keys.toList()).mapNotNull { post ->
            val half = begun.getValue(post.id)
            if (half.place * post.words < GLANCE_WORDS) return@mapNotNull null
            OpenBook(Book(half.workId, half.part, half.at), post, ids.getValue(half.workId).size, half.place)
        }
    }

    /**
     * Where the reader is up to in a work: the waiting part of an open book, and otherwise the
     * first part not read yet, however the earlier ones came to be read. A work read to the end
     * starts again.
     */
    suspend fun nextPart(workId: String): Int {
        val book = store.shelf.value.book(workId)
        val from = book?.nextPart ?: 0
        if (book?.open == true) return from
        val read = readStore.readIds()
        val ids = canon.partIds()[workId].orEmpty()
        return (from until ids.size).firstOrNull { ids[it] !in read } ?: from
    }

    private companion object {
        const val OFFERS = 2

        /** About a screenful. */
        const val GLANCE_WORDS = 150

        /** Good places to begin, shortest first: four to eight parts each. */
        val SHORT_WORKS = listOf("crito", "euthyphro", "apology", "ion", "laches", "lysis", "meno")
    }
}
