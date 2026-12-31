package com.canonreader.app.data

import android.database.sqlite.SQLiteDatabase
import androidx.core.database.sqlite.transaction
import com.canonreader.app.domain.partLabel

internal fun SQLiteDatabase.insertBook(book: Draft, images: Map<String, String>) {
    val work = "personal-${book.key}"
    val name = book.author.trim().ifEmpty { "Unknown author" }
    val author = "author-" + name.lowercase().toByteArray().fingerprint()
    transaction {
        rawQuery("SELECT 1 FROM my_books WHERE id=?", arrayOf(work)).use {
            require(!it.moveToFirst()) { "This file is already in your library." }
        }
        execSQL("INSERT INTO my_books VALUES (?,?,?,?,?,?,?,NULL)",
            arrayOf<Any?>(work, author, name, book.title, book.parts.size, book.parts.sumOf { it.words }, book.cover?.let(images::get)))
        book.parts.forEachIndexed { n, part ->
            val id = book.id(n)
            val plain = part.text.replace('\n', ' ')
            val title = part.heading.ifBlank { plain.take(78) + if (plain.length > 78) "…" else "" }
            val section = partLabel(n, book.parts.size).ifBlank { book.title }
            execSQL("INSERT INTO my_posts VALUES (?,?,?,?,?,?,?,?,?,?,NULL)",
                arrayOf<Any?>(id, author, work, n, title, section, plain.take(320), part.html, part.words, part.image?.let(images::get)))
            execSQL("INSERT INTO my_search(docid,title,body) VALUES (?,?,?)", arrayOf<Any?>(id, title, plain))
        }
    }
}
