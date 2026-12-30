package com.canonreader.app.data

import com.canonreader.app.domain.partOf
import com.canonreader.app.domain.readingMinutes
import javax.inject.Inject
import javax.inject.Singleton

/** One row of the front page, as Lunar Home's feed and the feed widget show it. */
data class FrontRow(
    val id: Long,
    val title: String,
    val excerpt: String,
    val author: String,
    val source: String,
    val minutes: Int,
    val section: String,
    /** File name under assets/picks, or blank. */
    val image: String,
    val isRead: Boolean = false,
)

/** The books on the go in turn order, then a set of books at random, then anything left partway through. */
@Singleton
class FrontPage @Inject constructor(
    private val books: BooksRepository,
    private val picks: PicksRepository,
    private val mix: MixRepository,
) {
    suspend fun rows(): List<FrontRow> {
        val open = books.open()
        val bookRows = open.mapIndexed { index, book ->
            row(book, if (open.size == 1) "Your book" else "Your books", if (index == 0) cover(book.part.workId).orEmpty() else "")
        }
        val today = mix.out()
        val mixRows = today.map { row(it.book, "Today", cover(it.book.part.workId).orEmpty(), it.isRead) }
        val halfRows = halfRead(today).map { row(it, "Continue") }
        return bookRows + mixRows + halfRows
    }

    /** What the reader left partway through, unless [today]'s set is already showing it. */
    suspend fun halfRead(today: List<MixRepository.Out>): List<OpenBook> {
        val shown = today.map { it.book.part.id }.toSet()
        return books.halfRead().filter { it.part.id !in shown }
    }

    private fun row(book: OpenBook, section: String, image: String = "", isRead: Boolean = false) = FrontRow(
        id = book.part.id,
        title = book.part.title,
        excerpt = book.teaser(),
        author = book.part.authorName,
        source = book.label(),
        minutes = book.minutesLeft(),
        section = section,
        image = image,
        isRead = isRead,
    )

    /** The painting of a passage from the same work, if there is one. */
    suspend fun cover(workId: String): String? = picks.all().firstOrNull { it.workId == workId }?.image
}

/** "Apology, part 3 of 8". */
fun OpenBook.label(): String = partOf(part.workTitle, part.workSeq, parts)

fun OpenBook.minutesLeft(): Int = readingMinutes((part.words * (1 - place)).toInt())

/** The part's first words, unless its title already is those words. */
fun OpenBook.teaser(): String =
    part.excerpt.takeUnless { it.startsWith(part.title.trimEnd('…', '.', ' ')) }.orEmpty()
