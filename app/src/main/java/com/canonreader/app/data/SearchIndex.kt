package com.canonreader.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.core.database.sqlite.transaction
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The full-text index over the library. It is built on the phone, because shipping it made the
 * download three times the size, and only again when the texts change. It holds no text of its
 * own, only which posts each word is in.
 */
@Singleton
class SearchIndex @Inject constructor(
    @ApplicationContext private val context: Context,
    private val library: CanonDatabase,
) {
    private val mutex = Mutex()

    @Volatile
    private var db: SQLiteDatabase? = null

    /** The index, built first if need be. */
    suspend fun get(): SQLiteDatabase {
        db?.let { return it }
        return mutex.withLock {
            db ?: run {
                val posts = library.get()
                withContext(Dispatchers.IO) { open(posts) }.also { db = it }
            }
        }
    }

    /** The ids of the posts matching the FTS query [match], in order. */
    suspend fun search(match: String, offset: Int, limit: Int): List<Long> {
        val db = get()
        val personal = library.get()
        return withContext(Dispatchers.IO) {
            fun ids(source: SQLiteDatabase, table: String, count: Int, skip: Int): List<Long> =
                source.rawQuery("SELECT docid FROM $table WHERE $table MATCH ? ORDER BY docid LIMIT $count OFFSET $skip", arrayOf(match)).use { c ->
                    buildList { while (c.moveToNext()) add(c.getLong(0)) }
                }
            val first = ids(db, "posts_fts", limit, offset)
            if (first.size == limit) return@withContext first
            val skip = if (first.isNotEmpty() || offset == 0) 0 else {
                db.rawQuery("SELECT count(*) FROM posts_fts WHERE posts_fts MATCH ?", arrayOf(match)).use {
                    it.moveToFirst()
                    offset - it.getInt(0)
                }
            }
            first + ids(personal, "my_search", limit - first.size, skip)
        }
    }

    private fun open(posts: SQLiteDatabase): SQLiteDatabase {
        val version = posts.rawQuery("SELECT value FROM bundled.meta WHERE key = 'version'", null).use { c ->
            c.moveToFirst()
            c.getString(0)
        }
        val file = File(context.filesDir, "$PREFIX$version.db")
        if (!file.exists()) {
            // Clears the index of an earlier library, and one left half built.
            context.filesDir.listFiles { it.name.startsWith(PREFIX) }?.forEach { it.delete() }
            val tmp = File(context.filesDir, "$PREFIX$version.tmp")
            build(posts, tmp)
            check(tmp.renameTo(file)) { "Couldn't save the search index" }
        }
        return SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
    }

    private fun build(posts: SQLiteDatabase, file: File) = SQLiteDatabase.openOrCreateDatabase(file, null).use { index ->
        index.execSQL("CREATE VIRTUAL TABLE posts_fts USING fts4(content=\"\", title, body, tokenize=unicode61)")
        index.transaction {
            compileStatement("INSERT INTO posts_fts(docid, title, body) VALUES (?, ?, ?)").use { insert ->
                posts.rawQuery("SELECT id, title, html FROM bundled.posts ORDER BY id", null).use { c ->
                    while (c.moveToNext()) {
                        insert.bindLong(1, c.getLong(0))
                        insert.bindString(2, c.getString(1))
                        insert.bindString(3, plain(c.getString(2)))
                        insert.executeInsert()
                    }
                }
            }
        }
        index.execSQL("INSERT INTO posts_fts(posts_fts) VALUES ('optimize')")
    }

    private companion object {
        const val PREFIX = "canon-search-"
        val TAG = Regex("<[^>]+>")

        fun plain(html: String): String =
            html.replace(TAG, " ").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
    }
}
