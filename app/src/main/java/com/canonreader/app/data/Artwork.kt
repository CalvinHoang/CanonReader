package com.canonreader.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.canonreader.app.domain.Post
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

internal val localName = Regex("art-[0-9a-f]{64}\\.jpg")

internal fun Context.artFile(name: String): File {
    require(localName.matches(name))
    return File(noBackupFilesDir, "paintings/$name")
}

internal data class Picture(val image: String, val credit: String)
internal class Candidate(val picture: Picture, description: String) {
    val tags = keywords(description)
}

private val themes = listOf(
    "sea ocean waves shore boat ship sail harbor water",
    "faith angel prayer church jesus christ god virgin bible sacrifice abraham isaac",
    "battle war sword soldier army horse death",
    "night moon stars darkness evening twilight",
    "mountain hills trees forest landscape river valley wilderness",
    "love lovers kiss marriage heart wedding",
    "mother child family father children baby",
    "king queen court throne royal prince crown",
    "book reading scholar philosophy writing library",
).map { it.split(" ").toSet() }

internal fun keywords(text: String): Set<String> {
    val terms = Regex("[a-z]{4,}|\\b(?:sea|god|war|sun)\\b").findAll(text.lowercase())
        .map { it.value }.filterNot { it in stop }.toMutableSet()
    themes.forEachIndexed { i, group -> if (group.any { it in terms }) terms.add("#$i") }
    return terms
}
private val stop = "this that there with from they what when where would were have their which will into then than them your about more only shall been some also such upon these those other like very every over should could must said does without".split(" ").toSet()

@Singleton
class Artwork @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: CanonDatabase,
    private val mix: MixRepository,
) {
    private val bundled by lazy {
        val json = JSONArray(context.assets.open("picks/picks.json").bufferedReader().use { it.readText() })
        List(json.length()) {
            val o = json.getJSONObject(it)
            val credit = o.getString("painting") + " · " + o.getString("artist")
            Candidate(Picture(o.getString("image"), credit), credit + " " + o.getString("hook"))
        }
    }

    internal suspend fun resolve(post: Post): Picture? = withContext(Dispatchers.IO) {
        if (!post.workId.startsWith("personal-")) return@withContext null
        val db = database.get()
        val sql = """SELECT p.custom,b.custom,p.illustration,b.cover,p.html FROM my_posts p
            JOIN my_books b ON b.id=p.work_id WHERE p.id=?"""
        val body = db.rawQuery(sql, arrayOf(post.id.toString())).use { c ->
            if (!c.moveToFirst()) return@withContext null
            for (i in 0..3) {
                val file = c.getString(i) ?: continue
                if (file == "match") break
                if (context.artFile(file).exists()) return@withContext Picture(file, if (i < 2) "Your image" else "From the book")
            }
            c.getString(4)
        }
        val topic = keywords(post.title + " " + post.workTitle)
        val words = keywords(body)
        val pool = bundled + museum.collection()
        pool.maxByOrNull { item ->
            val score = item.tags.sumOf { term ->
                (if (term in topic) 6L else 0L) + (if (term in words) 1L else 0L)
            }
            score * 65536 + ((post.id.toString() + item.picture.image).hashCode() and 65535)
        }?.picture
    }

    internal val museum by lazy { Museum(context, this) }

    internal suspend fun choose(post: Post, whole: Boolean, uri: Uri?, match: Boolean = false) = withContext(Dispatchers.IO) {
        require(post.workId.startsWith("personal-"))
        val file = if (match) "match" else uri?.let {
            require(it.scheme == "content")
            val bytes = context.contentResolver.openInputStream(it)!!.use { stream -> stream.bounded(16 shl 20) }
            requireNotNull(store(bytes)) { "Unsupported image." }
        }
        if (whole) {
            database.get().execSQL("UPDATE my_books SET custom=? WHERE id=?", arrayOf<Any?>(file, post.workId))
        } else {
            database.get().execSQL("UPDATE my_posts SET custom=? WHERE id=?", arrayOf<Any?>(file, post.id))
        }
        mix.dayChanged()
    }

    internal fun store(bytes: ByteArray): String? {
        val name = "art-${bytes.fingerprint()}.jpg"
        val file = context.artFile(name)
        if (file.exists()) return name
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (opts.outWidth !in 1..32000 || opts.outHeight !in 1..32000) return null
        opts.inJustDecodeBounds = false
        while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize.coerceAtLeast(1) > 1400) {
            opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val dir = requireNotNull(file.parentFile)
        dir.mkdirs()
        val tmp = File.createTempFile("art", ".tmp", dir)
        try {
            tmp.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it)) }
            check(tmp.renameTo(file))
        } finally {
            bitmap.recycle()
            tmp.delete()
        }
        return name
    }
}
