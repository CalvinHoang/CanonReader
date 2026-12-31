package com.canonreader.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** A fixed public-domain query. No book data or reading history enters the requests. */
internal class Museum(private val context: Context, private val artwork: Artwork) {
    private val directory = File(context.noBackupFilesDir, "museum")
    private val entries by lazy {
        directory.mkdirs()
        directory.listFiles().orEmpty().filter { it.extension == "json" }.mapNotNull { file ->
            runCatching {
                val o = JSONObject(file.readText())
                val name = o.getString("image")
                if (!context.artFile(name).exists()) return@runCatching null
                file.nameWithoutExtension to Candidate(Picture(name, o.getString("credit")), o.getString("tags"))
            }.getOrNull()
        }.toMap().toMutableMap()
    }
    @Synchronized fun collection() = entries.toSortedMap().values.toList()

    private fun fetch(url: String): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 12000
        conn.readTimeout = 20000
        conn.setRequestProperty("User-Agent", "CanonReader (https://github.com/CalvinHoang/CanonReader)")
        return try {
            conn.inputStream.use { it.bounded(4 shl 20) }
        } finally { conn.disconnect() }
    }

    suspend fun download(progress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val query = """{"query":{"bool":{"filter":[{"term":{"is_public_domain":true}},{"match_phrase":{"artwork_type_title":"Painting"}},{"exists":{"field":"image_id"}}]}}}"""
        val params = JSONObject(query)
            .put("fields", "id,image_id,title,artist_title,thumbnail,term_titles,is_public_domain,artwork_type_title")
            .put("limit", 50)
        val url = "https://api.artic.edu/api/v1/artworks/search?params="
        var count = collection().size
        progress(count)
        for (page in 1..60) {
            if (count >= 1000) break
            delay(1100)
            val request = url + android.net.Uri.encode(params.put("page", page).toString())
            val items = JSONObject(fetch(request).decodeToString()).getJSONArray("data")
            if (items.length() == 0) break
            for (i in 0 until items.length()) {
                val item = items.getJSONObject(i)
                val id = item.getLong("id").toString()
                val image = item.optString("image_id")
                if (item.optString("artwork_type_title") != "Painting" || !item.optBoolean("is_public_domain") || !image.matches(Regex("[a-fA-F0-9-]{36}")) ||
                    synchronized(this@Museum) { entries.containsKey(id) }) continue
                delay(1100)
                val bytes = try {
                    fetch("https://www.artic.edu/iiif/2/$image/full/600,/0/default.jpg")
                } catch (_: java.io.FileNotFoundException) { continue }
                val name = artwork.store(bytes) ?: continue
                val credit = item.optString("title") + " · " + item.optString("artist_title") + " · Art Institute of Chicago"
                val tags = credit + " " + item.optJSONObject("thumbnail")?.optString("alt_text").orEmpty() + " " + item.optJSONArray("term_titles")
                val temp = File(directory, "$id.tmp")
                temp.writeText(JSONObject().put("image", name).put("credit", credit).put("tags", tags).toString())
                check(temp.renameTo(File(directory, "$id.json")))
                synchronized(this@Museum) { entries[id] = Candidate(Picture(name, credit), tags) }
                progress(++count)
                if (count >= 1000) break
            }
        }
        require(count > 0) { "No paintings available. Try again later." }
    }
}
