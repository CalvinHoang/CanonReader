package com.canonreader.app.domain

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * One post: a passage cut from a work at the author's own boundaries.
 * [id] is the post's place in the corpus.
 */
data class Post(
    val id: Long,
    val title: String,
    val authorId: String,
    val authorName: String,
    val workId: String,
    val workTitle: String,
    val workSeq: Int,
    /** Where the passage sits in the work, e.g. "Book I · Part 3 of 9". */
    val section: String,
    val excerpt: String,
    /** Full body HTML. Empty for list rows, which only need the excerpt. */
    val html: String,
    val words: Int,
    val translator: String?,
    /** Who published the edition: Standard Ebooks or Project Gutenberg. */
    val source: String = "",
)

data class Author(
    val id: String,
    val name: String,
    val years: String,
    val note: String,
    val postCount: Int,
    val words: Int,
)

data class Work(
    val id: String,
    val authorId: String,
    val title: String,
    val year: Int?,
    val translator: String?,
    val source: String,
    val postCount: Int,
    val words: Int,
)

/** The previous or next part of the same work. */
data class Neighbour(
    val id: Long,
    val title: String,
)

/** Minutes to read at an unhurried 230 words a minute. */
fun readingMinutes(words: Int): Int = max(1, (words / 230.0).roundToInt())

/** "12 min", or "9 hr 43 min" for the chapters that run long. */
fun timeLabel(minutes: Int): String = when {
    minutes < 90 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} hr"
    else -> "${minutes / 60} hr ${minutes % 60} min"
}

/** "part 3 of 8", or nothing for a work in one piece. */
fun partLabel(seq: Int, parts: Int): String = if (parts > 1) "part ${seq + 1} of $parts" else ""

/** "Apology, part 3 of 8". */
fun partOf(title: String, seq: Int, parts: Int): String =
    listOf(title, partLabel(seq, parts)).filter { it.isNotBlank() }.joinToString(", ")
