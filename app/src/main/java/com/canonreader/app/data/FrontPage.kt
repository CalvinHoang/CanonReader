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
)

/** The books on the go in turn order, then the passages. */
@Singleton
class FrontPage @Inject constructor(
    private val books: BooksRepository,
    private val picks: PicksRepository,
) {
    suspend fun rows(): List<FrontRow> {
        val open = books.open()
        val bookRows = open.mapIndexed { index, book ->
            FrontRow(
                id = book.part.id,
                title = book.part.title,
                excerpt = book.teaser(),
                author = book.part.authorName,
                source = book.label(),
                minutes = book.minutesLeft(),
                section = if (open.size == 1) "Your book" else "Your books",
                image = if (index == 0) cover(book.part.workId).orEmpty() else "",
            )
        }
        val pickRows = picks.out().map {
            FrontRow(it.id, it.hook, "", it.authorName, it.workTitle, readingMinutes(it.words), if (open.isEmpty()) "" else "Passages", it.image)
        }
        return bookRows + pickRows
    }

    /** The painting of a passage from the same work, if there is one. */
    suspend fun cover(workId: String): String? = picks.all().firstOrNull { it.workId == workId }?.image
}

/** "Apology, part 3 of 8". */
fun OpenBook.label(): String = partOf(part.workTitle, part.workSeq, parts)

fun OpenBook.minutesLeft(): Int = readingMinutes((part.words * (1 - place)).toInt())

/** The part's first words, unless its title already is those words. */
fun OpenBook.teaser(): String =
    part.excerpt.takeUnless { it.startsWith(part.title.trimEnd('…', '.', ' ')) }.orEmpty()
