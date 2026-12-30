package com.canonreader.app.ui.books

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.canonreader.app.data.BookOffer
import com.canonreader.app.data.BookStore
import com.canonreader.app.data.BooksRepository
import com.canonreader.app.data.CanonRepository
import com.canonreader.app.data.OpenBook
import com.canonreader.app.data.ReadStore
import com.canonreader.app.data.label
import com.canonreader.app.domain.partLabel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class BookButtonViewModel @Inject constructor(
    private val books: BooksRepository,
    private val store: BookStore,
    private val canon: CanonRepository,
    private val readStore: ReadStore,
) : ViewModel() {
    data class UiState(val offer: BookOffer, val isOpen: Boolean, val isFull: Boolean, val onTheGo: List<OpenBook>)

    private val workId = MutableStateFlow<String?>(null)
    private val _state = MutableStateFlow<UiState?>(null)
    val state: StateFlow<UiState?> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(workId.filterNotNull(), books.shelf, readStore.entries) { id, shelf, _ -> id to shelf }.collect { (id, shelf) ->
                _state.value = runCatching { books.offer(id) }.getOrNull()?.let { offer ->
                    UiState(offer, isOpen = shelf.book(id)?.open == true, isFull = shelf.isFull, onTheGo = books.open())
                }
            }
        }
    }

    fun bind(id: String) {
        workId.value = id
    }

    fun putDown(id: String) = store.putDown(id)

    /** Puts the work on the shelf if it isn't there and opens its waiting part. */
    fun read(onOpenPost: (Long) -> Unit) {
        val id = workId.value ?: return
        viewModelScope.launch {
            store.start(id, books.nextPart(id))
            canon.postInWork(id, store.shelf.value.book(id)?.nextPart ?: 0)?.let { onOpenPost(it.id) }
        }
    }
}

/** Starts a work as one of the books on the go, carries on with it, or puts it down. */
@Composable
fun BookButton(
    workId: String,
    onOpenPost: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BookButtonViewModel = hiltViewModel(key = "book-$workId"),
) {
    LaunchedEffect(workId) { viewModel.bind(workId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var choosing by remember { mutableStateOf(false) }
    val current = state ?: return
    val offer = current.offer

    Column(modifier) {
        Button(onClick = { if (current.isFull && !current.isOpen) choosing = true else viewModel.read(onOpenPost) }) {
            Text(offerLabel(offer))
        }
        if (current.isOpen) {
            TextButton(onClick = { viewModel.putDown(workId) }) { Text("Put it down for now") }
        }
    }

    if (choosing) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text("Three books are on the go") },
            text = {
                Column {
                    Text("Put one down to make room for ${offer.title}. It keeps its place.")
                    current.onTheGo.forEach { book ->
                        TextButton(onClick = {
                            choosing = false
                            viewModel.putDown(book.book.workId)
                            viewModel.read(onOpenPost)
                        }) { Text(book.label()) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = false }) { Text("Cancel") } },
        )
    }
}

/** "Start Apology from the beginning" or "Carry on with Apology, part 3 of 8". */
fun offerLabel(offer: BookOffer): String = when {
    offer.nextPart > 0 -> "Carry on with ${offer.title}, ${partLabel(offer.nextPart, offer.parts)}"
    offer.parts > 1 -> "Start ${offer.title} from the beginning"
    else -> "Read ${offer.title}"
}
