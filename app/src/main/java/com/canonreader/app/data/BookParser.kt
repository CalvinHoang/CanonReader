package com.canonreader.app.data

import org.jsoup.Jsoup
import org.jsoup.nodes.Entities
import org.jsoup.parser.Parser
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipInputStream

internal fun InputStream.bounded(limit: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buf = ByteArray(16384)
    while (true) {
        val n = read(buf)
        if (n < 0) break
        require(output.size() + n <= limit) { "File exceeds the import size limit." }
        output.write(buf, 0, n)
    }
    return output.toByteArray()
}

internal fun ByteArray.fingerprint() = MessageDigest.getInstance("SHA-256").digest(this)
    .joinToString("") { "%02x".format(it) }

internal data class Part(val heading: String, val text: String, val image: String?) {
    val words = Regex("\\S+").findAll(text).count()
    val html get() = text.lines().joinToString("") { "<p>${Entities.escape(it)}</p>" }
}

internal data class Draft(
    val key: String, val title: String, val author: String, val parts: List<Part>,
    val cover: String?, val images: Map<String, ByteArray>,
) {
    // Deterministic even after reinstall. The DB primary key rejects any collision.
    fun id(seq: Int) = 2_000_000L + key.take(11).toLong(16) * 16384L + seq
}

internal object BookParser {
    fun parse(bytes: ByteArray, filename: String): Draft {
        val parser = Builder(filename.substringBeforeLast('.').take(180))
        when (filename.substringAfterLast('.').lowercase()) {
            "epub" -> parser.epub(bytes)
            "html", "htm", "xhtml" -> parser.html(bytes.decodeToString(), "")
            "txt", "md", "markdown" -> parser.plain(bytes.decodeToString(throwOnInvalidSequence = true))
            else -> error("Choose a DRM-free EPUB, UTF-8 text, Markdown or HTML file.")
        }
        return parser.finish(bytes.fingerprint())
    }

    private class Builder(var title: String) {
        var author = ""
        var cover: String? = null
        val images = mutableMapOf<String, ByteArray>()
        val parts = mutableListOf<Part>()
        var heading = ""
        var illustration: String? = null
        val lines = mutableListOf<String>()
        var count = 0
        var characters = 0

        fun flush() {
            if (lines.isEmpty()) return
            require(parts.size < 16384) { "Too many passages." }
            parts += Part(heading, lines.joinToString("\n"), illustration)
            lines.clear()
            count = 0
            characters = 0
            illustration = null
        }

        fun add(raw: String, section: Boolean = false) {
            val line = raw.trim()
            if (line.isEmpty()) return
            if (section) {
                flush()
                heading = line.take(160)
            }
            // Bound even unbroken OCR output so each SQLite row fits a cursor window.
            for (piece in line.chunked(24000)) {
                val words = Regex("\\S+").findAll(piece).count()
                if (count + words > 2000 || count >= 1400 || characters + piece.length > 48000) flush()
                lines += piece
                count += words
                characters += piece.length
                if (piece.length >= 24000) flush()
            }
        }

        fun plain(text: String) {
            val chapter = Regex("(?i)^(#{1,6}\\s+|(?:chapter|book|part)\\s+[0-9ivxlcdm]+\\b)")
            text.removePrefix("\uFEFF").lineSequence().forEach {
                val line = it.trim()
                add(line, line.length < 160 && chapter.containsMatchIn(line))
            }
        }

        fun path(base: String, href: String): String {
            val root = URI(null, null, "/$base", null)
            val resolved = root.resolve(href.replace(" ", "%20")).normalize()
            require(resolved.scheme == null && resolved.authority == null) { "External EPUB resource." }
            return resolved.path.removePrefix("/")
        }

        fun epub(bytes: ByteArray) {
            val files = mutableMapOf<String, ByteArray>()
            var left = 48 shl 20
            ZipInputStream(bytes.inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    require(files.size < 4096 && entry.name !in files) { "Invalid or oversized EPUB." }
                    val data = zip.bounded(minOf(left, 12 shl 20))
                    left -= data.size
                    files[entry.name] = data
                }
            }
            fun xml(name: String) = Jsoup.parse(files.getValue(name).decodeToString(), "", Parser.xmlParser())
            val opf = xml("META-INF/container.xml").selectFirst("rootfile")!!.attr("full-path")
            val book = xml(opf)
            fun field(name: String) = book.getAllElements().firstOrNull { it.tagName().substringAfterLast(':') == name }?.text().orEmpty()
            title = field("title").ifBlank { title }.take(180)
            author = field("creator").take(120)
            val cid = book.selectFirst("meta[name=cover]")?.attr("content")
            val manifest = mutableMapOf<String, String>()
            for (item in book.select("item")) {
                val url = runCatching { path(opf, item.attr("href")) }.getOrNull() ?: continue
                val id = item.attr("id")
                manifest[id] = url
                if (item.attr("media-type").startsWith("image/")) {
                    files[url]?.let { images[url] = it }
                    if (id == cid || item.attr("properties").contains("cover-image")) cover = url
                }
            }
            var size = 0
            for (ref in book.select("itemref")) {
                val url = manifest.getValue(ref.attr("idref"))
                val data = files.getValue(url)
                size += data.size
                require(size <= (8 shl 20)) { "EPUB text exceeds 8 MiB." }
                html(data.decodeToString(throwOnInvalidSequence = true), url)
            }
        }

        fun html(source: String, base: String) {
            val doc = Jsoup.parse(source)
            if (base.isEmpty()) {
                title = doc.title().ifBlank { title }.take(180)
                author = doc.selectFirst("meta[name=author]")?.attr("content").orEmpty().take(120)
            }
            doc.select("script, style, noscript, iframe, object").remove()
            heading = ""
            val buffer = StringBuilder()
            fun emit(isHeading: Boolean = false) {
                add(buffer.toString(), isHeading)
                buffer.clear()
            }
            doc.body().traverse(object : org.jsoup.select.NodeVisitor {
                override fun head(node: org.jsoup.nodes.Node, depth: Int) {
                    when (node) {
                        is org.jsoup.nodes.TextNode -> buffer.append(node.text())
                        is org.jsoup.nodes.Element -> when (node.tagName()) {
                            "img", "image" -> {
                                val src = listOf("src", "href", "xlink:href").map { node.attr(it) }.firstOrNull { it.isNotBlank() } ?: return
                                val name = runCatching { path(base, src) }.getOrNull() ?: return
                                if (name in images) {
                                    if (parts.isEmpty() && lines.isEmpty() && cover == null) cover = name
                                    if (illustration != null) flush()
                                    illustration = name
                                }
                            }
                            "br" -> emit()
                            else -> if (node.isBlock) emit()
                        }
                    }
                }
                override fun tail(node: org.jsoup.nodes.Node, depth: Int) {
                    if (node is org.jsoup.nodes.Element && node.isBlock) emit(node.tagName() in headings)
                }
            })
            emit()
            flush()
        }

        fun finish(key: String): Draft {
            flush()
            require(parts.isNotEmpty()) { "No readable text. Check that this book is DRM-free." }
            return Draft(key, title, author, parts, cover, images)
        }
    }
    private val headings = setOf("h1", "h2", "h3", "h4", "h5", "h6")
}
