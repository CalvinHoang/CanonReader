package com.canonreader.app.ui.explore

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.canonreader.app.data.*
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import javax.inject.Inject

@HiltViewModel
class LibraryToolsModel @Inject constructor(
    @ApplicationContext private val context: Context,
    val folder: BookFolder,
    private val artwork: Artwork,
    private val mix: MixRepository,
) : ViewModel() {
    internal var draft by mutableStateOf<Draft?>(null)
    var busy by mutableStateOf(false)
    var status by mutableStateOf("")
    var added by mutableIntStateOf(0)
    var downloading by mutableStateOf(false)
    var count by mutableIntStateOf(0)
    private var download: Job? = null

    init {
        viewModelScope.launch { count = withContext(Dispatchers.IO) { artwork.museum.collection().size } }
    }

    fun pick(uri: Uri) {
        if (busy) return
        viewModelScope.launch {
            busy = true
            status = "Reading file…"
            try {
                draft = withContext(Dispatchers.IO) {
                    require(uri.scheme == "content")
                    val resolver = context.contentResolver
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    } ?: "book"
                    BookParser.parse(folder.readFile(uri, name), name)
                }
                status = ""
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status = "Can’t open this file. Choose an unencrypted EPUB, UTF-8 TXT, Markdown or HTML book." }
            finally { busy = false }
        }
    }

    fun save() {
        val book = draft ?: return
        if (busy) return
        draft = null
        viewModelScope.launch {
            busy = true
            status = "Adding book…"
            try {
                folder.save(book)
                added++
                mix.dayChanged()
                status = "Added ${book.title} under ${book.author.ifBlank { "Unknown author" }}."
            } catch (e: CancellationException) { throw e }
            catch (e: IllegalArgumentException) { status = e.message ?: "Invalid book." }
            catch (e: Exception) { status = "Import failed. Check available storage and try again." }
            finally { busy = false }
        }
    }

    fun paintings() {
        if (downloading) {
            download?.cancel()
            return
        }
        download = viewModelScope.launch {
            downloading = true
            try {
                artwork.museum.download { n -> viewModelScope.launch { count = n } }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status = "Download interrupted. Tap Paintings to resume." }
            finally {
                downloading = false
                mix.dayChanged()
            }
        }
    }
}

@Composable
internal fun LibraryTools(reload: () -> Unit, model: LibraryToolsModel = hiltViewModel()) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::pick) }
    val folder = model.folder
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(folder::connect) }
    val connected by folder.connected.collectAsState()
    val scanning by folder.running.collectAsState()
    val progress by folder.progress.collectAsState()
    val revision by folder.revision.collectAsState()
    var consent by remember { mutableStateOf(false) }
    if (consent) AlertDialog(
        onDismissRequest = { consent = false },
        title = { Text("Connect a books folder") },
        text = { Text("All EPUB, TXT, Markdown and HTML files in this folder and its subfolders will be imported now and checked on launch. Choose a dedicated books folder. Excerpts and pictures may appear on widgets and Lunar Home. Disconnecting stops scans and keeps imported books.") },
        dismissButton = { TextButton(onClick = { consent = false }) { Text("Cancel") } },
        confirmButton = { TextButton(onClick = { consent = false; tree.launch(null) }) { Text("Choose folder") } },
    )
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(model.added, revision) { if (model.added > 0 || revision > 0) reload() }
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AssistChip(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !model.busy, label = { Text("Import book") })
            AssistChip(onClick = { if (model.downloading) model.paintings() else confirm = true },
                label = { Text(if (model.downloading) "Pause · ${model.count}/1000" else "Paintings · ${model.count}") })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (connected) {
                AssistChip(onClick = folder::refresh, enabled = !scanning, label = { Text("Rescan folder") })
                TextButton(onClick = folder::disconnect) { Text("Disconnect") }
            } else {
                AssistChip(onClick = { consent = true }, enabled = !scanning, label = { Text("Connect folder") })
            }
        }
        if (progress.isNotBlank()) Text(progress, style = MaterialTheme.typography.bodySmall)
        if (model.status.isNotBlank()) Text(model.status, style = MaterialTheme.typography.bodySmall)
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Offline paintings") },
        text = { Text("Download up to 1,000 public-domain paintings from the Art Institute of Chicago. Use Wi-Fi and keep Explore open. You can pause and resume. Matching happens on your phone. Your books and history stay private.") },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        confirmButton = { TextButton(onClick = { confirm = false; model.paintings() }) { Text("Download") } },
    )
    model.draft?.let { book ->
        AlertDialog(
            onDismissRequest = { model.draft = null },
            title = { Text("Import book") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(book.title, { model.draft = book.copy(title = it.take(180)) }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(book.author, { model.draft = book.copy(author = it.take(120)) }, label = { Text("Author") }, singleLine = true)
                    Text("${book.parts.size} parts · ${book.parts.sumOf { it.words }} words")
                    Text(book.parts.first().text.take(280), style = MaterialTheme.typography.bodyMedium)
                    Text("Stored on this device. Passages and artwork can appear on your widgets and Lunar Home.", style = MaterialTheme.typography.bodySmall)
                }
            },
            dismissButton = { TextButton(onClick = { model.draft = null }) { Text("Cancel") } },
            confirmButton = { TextButton(onClick = model::save, enabled = book.title.isNotBlank()) { Text("Add book") } },
        )
    }
}
