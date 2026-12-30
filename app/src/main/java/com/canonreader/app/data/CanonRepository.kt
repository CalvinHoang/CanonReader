package com.canonreader.app.data

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.canonreader.app.domain.Author
import com.canonreader.app.domain.Neighbour
import com.canonreader.app.domain.Post
import com.canonreader.app.domain.Work
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Everything the screens read from the bundled texts: authors, works, search and single posts.
 */
@Singleton
class CanonRepository @Inject constructor(
    private val database: CanonDatabase,
    private val searchIndex: SearchIndex,
) {
    @Volatile private var authorsMeta: List<Author>? = null
    @Volatile private var worksMeta: List<Work>? = null
    @Volatile private var totalPosts: Int = -1

    private suspend fun <T> read(block: (SQLiteDatabase) -> T): T {
        val db = database.get()
        return withContext(Dispatchers.IO) { block(db) }
    }

    /** Loads the small author and work tables once. */
    private suspend fun ensureMeta() {
        if (authorsMeta != null && worksMeta != null && totalPosts >= 0) return
        read { db ->
            val authors = mutableListOf<Author>()
            db.rawQuery("SELECT id, name, years, note, post_count, words FROM authors ORDER BY sort", null).use { c ->
                while (c.moveToNext()) {
                    authors += Author(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getInt(4), c.getInt(5))
                }
            }
            val works = mutableListOf<Work>()
            db.rawQuery("SELECT id, author_id, title, year, translator, source, post_count, words FROM works ORDER BY sort", null).use { c ->
                while (c.moveToNext()) {
                    works += Work(
                        id = c.getString(0),
                        authorId = c.getString(1),
                        title = c.getString(2),
                        year = if (c.isNull(3)) null else c.getInt(3),
                        translator = if (c.isNull(4)) null else c.getString(4),
                        source = c.getString(5),
                        postCount = c.getInt(6),
                        words = c.getInt(7),
                    )
                }
            }
            val total = db.rawQuery("SELECT COUNT(*) FROM posts", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
            authorsMeta = authors
            worksMeta = works
            totalPosts = total
        }
    }

    suspend fun total(): Int {
        ensureMeta()
        return totalPosts
    }

    // --- Lists -----------------------------------------------------------------------

    /** One work's posts in reading order. */
    suspend fun workPage(workId: String, offset: Int, limit: Int): List<Post> {
        return listQuery(
            "WHERE work_id = ? ORDER BY work_seq ASC LIMIT $limit OFFSET $offset",
            arrayOf(workId),
        )
    }

    /** Full-text search over titles and text; falls back to a plain scan if there's no index. */
    suspend fun searchPage(query: String, offset: Int, limit: Int): List<Post> {
        val fts = ftsQuery(query) ?: return emptyList()
        return try {
            postsByIds(searchIndex.search(fts, offset, limit))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val like = "%" + query.trim().replace("%", "").replace("_", "") + "%"
            listQuery(
                "WHERE (title LIKE ? OR html LIKE ?) ORDER BY id LIMIT $limit OFFSET $offset",
                arrayOf(like, like),
            )
        }
    }

    /** Turns what the reader typed into an FTS query: quoted phrases kept, other words prefix-matched. */
    private fun ftsQuery(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val parts = mutableListOf<String>()
        Regex("\"([^\"]+)\"|([\\p{L}\\p{N}]+)").findAll(trimmed).forEach { m ->
            val phrase = m.groups[1]?.value
            val word = m.groups[2]?.value
            if (phrase != null) {
                val words = Regex("[\\p{L}\\p{N}]+").findAll(phrase).map { it.value }.toList()
                if (words.isNotEmpty()) parts += "\"" + words.joinToString(" ") + "\""
            } else if (word != null) {
                parts += "$word*"
            }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }

    suspend fun postsByIds(ids: List<Long>): List<Post> {
        if (ids.isEmpty()) return emptyList()
        val found = listQuery("WHERE id IN (${ids.joinToString(",")})", emptyArray()).associateBy { it.id }
        return ids.mapNotNull { found[it] }
    }

    // --- Single posts ------------------------------------------------------------------

    suspend fun post(id: Long): Post? {
        ensureMeta()
        return read { db ->
            db.rawQuery("SELECT $COLUMNS, html FROM posts WHERE id = $id", null).use { c ->
                if (c.moveToFirst()) toPost(c, html = c.getString(COLUMN_COUNT)) else null
            }
        }
    }

    /** The post at [workSeq] in a work, without its body. */
    suspend fun postInWork(workId: String, workSeq: Int): Post? =
        listQuery("WHERE work_id = ? AND work_seq = $workSeq", arrayOf(workId)).firstOrNull()

    /** The part before ([delta] = -1) or after (+1) [post] in its work. */
    suspend fun neighbour(post: Post, delta: Int): Neighbour? =
        read { db ->
            db.rawQuery(
                "SELECT id, title FROM posts WHERE work_id = ? AND work_seq = ${post.workSeq + delta}",
                arrayOf(post.workId),
            ).use { c ->
                if (!c.moveToFirst()) return@use null
                Neighbour(id = c.getLong(0), title = c.getString(1))
            }
        }

    @Volatile private var parts: Map<String, List<Long>>? = null

    /** The post ids of every work, in reading order. */
    suspend fun partIds(): Map<String, List<Long>> = parts ?: read { db ->
        val ids = HashMap<String, MutableList<Long>>()
        db.rawQuery("SELECT work_id, id FROM posts ORDER BY work_id, work_seq", null).use { c ->
            while (c.moveToNext()) ids.getOrPut(c.getString(0)) { mutableListOf() } += c.getLong(1)
        }
        ids
    }.also { parts = it }

    @Volatile private var lengths: Map<Long, Int>? = null

    /** The words in every post. */
    suspend fun partWords(): Map<Long, Int> = lengths ?: read { db ->
        db.rawQuery("SELECT id, words FROM posts", null).use { c ->
            HashMap<Long, Int>(c.count * 2).apply { while (c.moveToNext()) put(c.getLong(0), c.getInt(1)) }
        }
    }.also { lengths = it }

    /** Lightweight (id, authorId) index of every post. */
    suspend fun postAuthors(): List<Pair<Long, String>> = read { db ->
        db.rawQuery("SELECT id, author_id FROM posts ORDER BY id ASC", null).use { c ->
            val out = ArrayList<Pair<Long, String>>(c.count)
            while (c.moveToNext()) out += c.getLong(0) to c.getString(1)
            out
        }
    }

    // --- Authors and works -------------------------------------------------------------

    suspend fun authors(): List<Author> {
        ensureMeta()
        return authorsMeta.orEmpty()
    }

    suspend fun author(id: String): Author? = authors().firstOrNull { it.id == id }

    suspend fun authorName(id: String): String = author(id)?.name.orEmpty()

    suspend fun works(authorId: String): List<Work> {
        ensureMeta()
        return worksMeta.orEmpty().filter { it.authorId == authorId }
    }

    suspend fun work(workId: String): Work? {
        ensureMeta()
        return worksMeta.orEmpty().firstOrNull { it.id == workId }
    }

    // --- Row mapping -------------------------------------------------------------------

    private suspend fun listQuery(where: String, args: Array<String>): List<Post> {
        ensureMeta()
        return read { db ->
            db.rawQuery("SELECT $COLUMNS FROM posts $where", args).use { c ->
                val out = ArrayList<Post>(c.count)
                while (c.moveToNext()) out += toPost(c, html = "")
                out
            }
        }
    }

    private fun toPost(c: Cursor, html: String): Post {
        val id = c.getLong(0)
        val authorId = c.getString(1)
        val workId = c.getString(2)
        val work = worksMeta.orEmpty().firstOrNull { it.id == workId }
        return Post(
            id = id,
            title = c.getString(4),
            authorId = authorId,
            authorName = authorsMeta.orEmpty().firstOrNull { it.id == authorId }?.name.orEmpty(),
            workId = workId,
            workTitle = work?.title.orEmpty(),
            workSeq = c.getInt(3),
            section = c.getString(5),
            excerpt = c.getString(6),
            html = html,
            words = c.getInt(7),
            translator = work?.translator,
            source = work?.source.orEmpty(),
        )
    }

    private companion object {
        const val COLUMNS = "id, author_id, work_id, work_seq, title, section, excerpt, words"
        const val COLUMN_COUNT = 8
    }
}
