package com.canonreader.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PersonalBooksTest {
    @Test fun folderAcceptsOnlySupportedFiles() {
        assertTrue(BookFolder.supports("A Book.EPUB"))
        assertTrue(BookFolder.supports("Notes.md"))
        assertFalse(BookFolder.supports("photo.jpg"))
        assertFalse(BookFolder.supports("book.epub.zip"))
        assertFalse(BookFolder.supports("txt"))
    }

    @Test fun epubSpineAndArtwork() {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
            put("META-INF/container.xml", """<rootfile full-path="OPS/package.opf"/>""")
            put("OPS/package.opf", """<package xmlns:dc="urn:test"><metadata><dc:title>Lake</dc:title><dc:creator>Tess</dc:creator></metadata>
                <manifest><item id="a" href="a.html"/><item id="b" href="b.html"/>
                <item id="art" href="art.jpg" media-type="image/jpeg" properties="cover-image"/></manifest>
                <spine><itemref idref="b"/><itemref idref="a"/></spine></package>""")
            put("OPS/a.html", "<p>Last.</p>")
            put("OPS/b.html", """<h1>First</h1><script>bad()</script><img src="art.jpg"><p>A &amp; B</p>""")
            put("OPS/art.jpg", "test")
        }
        val draft = BookParser.parse(output.toByteArray(), "sample.epub")
        assertEquals("Lake", draft.title)
        assertEquals("Tess", draft.author)
        assertEquals("OPS/art.jpg", draft.cover)
        assertEquals(draft.cover, draft.parts.first().image)
        assertEquals(listOf("First\nA & B", "Last."), draft.parts.map { it.text })
        assertTrue(draft.parts.first().html.contains("&amp;"))
    }

    @Test fun historyAndSearchSurviveReopening(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        fun open() = CanonDatabase(context).let { CanonRepository(it, SearchIndex(context, it)) }
        val repo = open()
        val initial = repo.total()
        repo.partIds()
        val source = "# One\nXyzzysample here\n# Two\nXyzzysample again".toByteArray()
        val draft = BookParser.parse(source, "Story.md")
        repo.importBook(draft, emptyMap())
        assertEquals(initial + 2, repo.total())
        assertEquals(2, repo.partIds().getValue("personal-${draft.key}").size)
        assertTrue(runCatching { repo.importBook(draft, emptyMap()) }.isFailure)
        val id = draft.id(1)
        assertFalse(PicksRepository.isPick(id))
        ReadStore(context).markRead(id)
        SavedStore(context).setSaved(id, true)
        val reopened = open()
        assertEquals(id, reopened.searchPage("Xyzzysample", 1, 1).single().id)
        assertEquals("Story", reopened.post(id)?.workTitle)
        assertTrue(ReadStore(context).isRead(id))
        assertTrue(SavedStore(context).isSaved(id))
        assertEquals(id, BookParser.parse(source, "Renamed.md").id(1))
    }

    @Test fun rejectsOversizedInputAndEscapesText() {
        assertTrue(runCatching { "1234".byteInputStream().bounded(3) }.isFailure)
        assertTrue(BookParser.parse("<script>".toByteArray(), "Book.txt").parts.single().html.contains("&lt;"))
        assertTrue(keywords("Abraham").intersect(keywords("sacrifice")).isNotEmpty())
    }
}
