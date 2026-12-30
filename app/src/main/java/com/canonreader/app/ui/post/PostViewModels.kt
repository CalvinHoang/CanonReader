package com.canonreader.app.ui.post

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.canonreader.app.data.BookStore
import com.canonreader.app.data.CanonRepository
import com.canonreader.app.data.ReadStore
import com.canonreader.app.data.SavedStore
import com.canonreader.app.domain.Neighbour
import com.canonreader.app.domain.Post
import com.canonreader.app.ui.components.Passage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Holds the ordered list of post ids the reader was browsing when they opened a post,
 * so the detail screen can swipe through the same deck: feed, author, work, search or
 * saved. Set by a list screen just before it navigates.
 */
@Singleton
class PostDeckHolder @Inject constructor() {
    @Volatile
    var ids: List<Long> = emptyList()
}

/** Resolves the deck the detail pager swipes through. */
@HiltViewModel
class PostPagerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    deckHolder: PostDeckHolder,
) : ViewModel() {
    private val startId: Long = checkNotNull(savedStateHandle.get<Long>("id"))

    val ids: List<Long> = deckHolder.ids.takeIf { startId in it } ?: listOf(startId)

    val startIndex: Int = ids.indexOf(startId).coerceAtLeast(0)
}

/** One instance backs one post in the pager (keyed by id); the pager [bind]s it. */
@HiltViewModel
class PostDetailViewModel @Inject constructor(
    private val repository: CanonRepository,
    private val savedStore: SavedStore,
    private val readStore: ReadStore,
    private val bookStore: BookStore,
) : ViewModel() {

    data class UiState(
        val post: Post? = null,
        val passage: Passage? = null,
        val isLoading: Boolean = true,
        val previous: Neighbour? = null,
        val next: Neighbour? = null,
        /** How far into the text to open it, 0 to 1. */
        val place: Float = 0f,
        /** It has been a while since this book was last read. */
        val isStale: Boolean = false,
        /** The end of the previous part, when a book is picked up after a while. */
        val recap: String = "",
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _id = MutableStateFlow<Long?>(null)

    val isSaved: StateFlow<Boolean> = combine(_id, savedStore.entries) { id, entries ->
        id != null && entries.any { it.postId == id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val isRead: StateFlow<Boolean> = combine(_id, readStore.entries) { id, entries ->
        id != null && entries.any { it.postId == id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun bind(id: Long) {
        if (_id.value == id) return
        _id.value = id
        _state.value = UiState()
        viewModelScope.launch {
            val post = runCatching { repository.post(id) }.getOrNull()
            if (post == null) {
                _state.value = UiState(isLoading = false)
                return@launch
            }
            val book = bookStore.shelf.value.book(post.workId)?.takeIf { it.open && it.nextPart == post.workSeq }
            val stale = book != null && book.lastReadAt > 0 && System.currentTimeMillis() - book.lastReadAt > STALE_MS
            val place = bookStore.place(post)
            val passage = withContext(Dispatchers.Default) { Passage.of(post.html) }
            _state.value = UiState(post = post, passage = passage, isLoading = false, place = place, isStale = stale)
            if (stale && place == 0f) {
                val before = runCatching { repository.neighbour(post, -1)?.let { repository.post(it.id) } }.getOrNull()
                _state.value = _state.value.copy(recap = withContext(Dispatchers.Default) { before?.let { lastLines(it.html) }.orEmpty() })
            }
            val previous = runCatching { repository.neighbour(post, -1) }.getOrNull()
            val next = runCatching { repository.neighbour(post, +1) }.getOrNull()
            _state.value = _state.value.copy(previous = previous, next = next)
        }
    }

    fun toggleSave() {
        _id.value?.let { savedStore.toggle(it) }
    }

    private var finished = false

    fun markRead() {
        val post = _state.value.post ?: return
        finished = true
        readStore.markRead(post.id)
        viewModelScope.launch {
            repository.work(post.workId)?.let { bookStore.finished(post, it.postCount) }
        }
    }

    fun toggleRead() {
        val post = _state.value.post ?: return
        if (readStore.isRead(post.id)) {
            finished = false
            readStore.toggle(post.id)
            bookStore.unfinished(post)
        } else {
            markRead()
        }
    }

    /** Remembers how far the reader has got, until they finish. */
    fun savePlace(place: Float) {
        val post = _state.value.post ?: return
        if (!finished) bookStore.savePlace(post, place)
    }

    private companion object {
        const val STALE_MS = 7 * 24 * 60 * 60 * 1000L
    }
}

/** The closing sentences of a part, without its notes, enough to remember where the book was. */
internal fun lastLines(html: String): String {
    val text = Jsoup.parse(html.substringBefore("<hr/><h4>Notes</h4>")).select("p").map { it.text() }.filter { it.isNotBlank() }.takeLast(4).joinToString(" ")
    val sentences = text.split(Regex("(?<=[.?!][”’]?)\\s+(?=[\\p{Lu}“‘])"))
    var lines = ""
    for (sentence in sentences.asReversed()) {
        if (lines.isNotEmpty() && lines.length + sentence.length > RECAP_CHARS) break
        lines = "$sentence $lines".trim()
    }
    return if (lines.length <= RECAP_CHARS * 2) lines else "…" + lines.takeLast(RECAP_CHARS).substringAfter(' ')
}

private const val RECAP_CHARS = 320
