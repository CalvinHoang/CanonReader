package com.canonreader.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** One read-only SAF grant. No polling, broad storage permissions or writes to source files. */
@Singleton
class BookFolder @Inject constructor(
    @ApplicationContext context: Context,
    private val database: CanonDatabase,
    private val repository: CanonRepository,
    private val artwork: Artwork,
    private val mix: MixRepository,
) {
    private val prefs = context.getSharedPreferences("book_folder", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
    private var scan: Job? = null
    val connected = MutableStateFlow(prefs.contains("root"))
    val progress = MutableStateFlow("")
    val running = MutableStateFlow(false)
    val revision = MutableStateFlow(0)

    fun connect(tree: Uri) {
        try {
            resolver.takePersistableUriPermission(tree, read)
        } catch (_: SecurityException) {
            progress.value = "Choose a folder that allows persistent access."
            return
        }
        prefs.edit { putString("root", tree.toString()) }
        connected.value = true
        refresh()
    }

    fun disconnect() {
        scan?.cancel()
        val old = prefs.getString("root", null)
        prefs.edit { clear() }
        connected.value = false
        if (old != null) runCatching { resolver.releasePersistableUriPermission(Uri.parse(old), read) }
        progress.value = "Folder disconnected. Imported books and progress are still available."
    }

    fun refresh() {
        val tree = prefs.getString("root", null)?.let(Uri::parse) ?: return
        if (running.value) return
        running.value = true
        progress.value = "Checking folder…"
        scan = scope.launch {
            var added = 0
            var skipped = 0
            var failed = 0
            var firstFailure = ""
            try {
                val directories = ArrayDeque<String>()
                directories.add(DocumentsContract.getTreeDocumentId(tree))
                val seen = hashSetOf<String>()
                val db = database.get()
                while (directories.isNotEmpty()) {
                    ensureActive()
                    val dir = directories.removeFirst()
                    if (!seen.add(dir)) continue
                    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, dir)
                    val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
                        Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
                    requireNotNull(resolver.query(children, columns, null, null, null)).use { c ->
                        while (c.moveToNext()) {
                            ensureActive()
                            val id = c.getString(0)
                            if (c.getString(2) == Document.MIME_TYPE_DIR) {
                                directories.add(id)
                                continue
                            }
                            val name = c.getString(1) ?: continue
                            if (!supports(name)) continue
                            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                            val signature = "${c.getLong(3)}:${c.getLong(4)}"
                            val key = uri.toString().toByteArray().fingerprint()
                            if (c.getLong(4) > 0 && prefs.getString(key, null) == signature) {
                                skipped++
                                continue
                            }
                            try {
                                val bytes = readFile(uri, name)
                                val work = "personal-" + bytes.fingerprint()
                                if (db.rawQuery("SELECT 1 FROM my_books WHERE id=?", arrayOf(work)).use { it.moveToFirst() }) {
                                    skipped++
                                } else {
                                    save(BookParser.parse(bytes, name))
                                    added++
                                    progress.value = "Imported $added…"
                                }
                                ensureActive()
                                prefs.edit { putString(key, signature) }
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) {
                                failed++
                                if (firstFailure.isEmpty()) firstFailure = " · Check $name"
                            }
                        }
                    }
                }
                progress.value = "$added added · $skipped unchanged · $failed failed$firstFailure"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { progress.value = "Couldn’t read the folder. Reconnect it to try again." }
            finally {
                running.value = false
                if (added > 0) {
                    revision.value++
                    mix.dayChanged()
                }
            }
        }
    }

    internal fun readFile(uri: Uri, name: String): ByteArray {
        require(uri.scheme == "content" && supports(name))
        val limit = if (name.endsWith(".epub", true)) 32 else 8
        return requireNotNull(resolver.openInputStream(uri)).use { it.bounded(limit shl 20) }
    }

    internal suspend fun save(book: Draft) = withContext(Dispatchers.IO) {
        val names = (book.parts.mapNotNull { it.image } + listOfNotNull(book.cover)).distinct()
        val files = names.mapNotNull { key ->
            ensureActive()
            book.images[key]?.let { artwork.store(it) }?.let { key to it }
        }.toMap()
        repository.importBook(book, files)
    }

    companion object {
        internal fun supports(name: String) = name.substringAfterLast('.', "").lowercase() in
            setOf("epub", "txt", "md", "markdown", "html", "htm", "xhtml")
    }
}
