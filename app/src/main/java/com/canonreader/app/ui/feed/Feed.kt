package com.canonreader.app.ui.feed

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.canonreader.app.data.BookOffer
import com.canonreader.app.data.BookStore
import com.canonreader.app.data.BooksRepository
import com.canonreader.app.data.CanonRepository
import com.canonreader.app.data.FrontPage
import com.canonreader.app.data.MixRepository
import com.canonreader.app.data.OpenBook
import com.canonreader.app.data.label
import com.canonreader.app.data.minutesLeft
import com.canonreader.app.data.teaser
import com.canonreader.app.domain.timeLabel
import com.canonreader.app.ui.books.offerLabel
import com.canonreader.app.ui.components.CanonMasthead
import com.canonreader.app.ui.components.OverflowMenu
import com.canonreader.app.ui.components.percent
import com.canonreader.app.ui.components.rememberTopOrRefreshAction
import com.canonreader.app.ui.picks.Painting
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class FeedViewModel @Inject constructor(
    private val books: BooksRepository,
    private val store: BookStore,
    private val canon: CanonRepository,
    private val frontPage: FrontPage,
    private val mix: MixRepository,
) : ViewModel() {
    data class UiState(
        val books: List<OpenBook> = emptyList(),
        /** Painting for the book at the top. */
        val cover: String? = null,
        /** The set of books at random, still to be read, each with a painting if there is one. */
        val mix: List<Pair<OpenBook, String?>> = emptyList(),
        /** Parts left partway through that aren't shown above. */
        val halfRead: List<OpenBook> = emptyList(),
        val offers: List<BookOffer> = emptyList(),
        val isLoaded: Boolean = false,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch { merge(books.shelf, mix.changes).collect { load() } }
    }

    /** Also runs each time the feed comes back on screen, to pick up a new day. */
    fun refresh() {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        runCatching {
            val open = books.open()
            val today = mix.out()
            UiState(
                books = open,
                cover = open.firstOrNull()?.let { frontPage.cover(it.part.workId) },
                mix = today.filterNot { it.isRead }.map { it.book to frontPage.cover(it.book.part.workId) },
                halfRead = frontPage.halfRead(today),
                offers = books.offers(),
                isLoaded = true,
            )
        }.onSuccess { _state.value = it }
    }

    fun shuffle() {
        viewModelScope.launch { mix.shuffle() }
    }

    fun putDown(workId: String) = store.putDown(workId)

    fun putAway(book: OpenBook) {
        store.away(book.part)
        refresh()
    }

    fun start(offer: BookOffer, onOpenPost: (Long) -> Unit) {
        store.start(offer.workId, offer.nextPart)
        viewModelScope.launch { canon.postInWork(offer.workId, offer.nextPart)?.let { onOpenPost(it.id) } }
    }
}

/** The front page: the books on the go, whichever is next first, a set of books at random, and what was left unfinished. */
@Composable
fun FeedScreen(
    onOpenPost: (Long) -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenSaved: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    viewModel: FeedViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val onHeaderTap = rememberTopOrRefreshAction(listState, viewModel::refresh)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    // The list keeps its place by key, which would hide a book that has just moved to the top.
    val firstBook = state.books.firstOrNull()?.part?.id
    var shownFirst by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(firstBook) {
        if (firstBook != null && firstBook != shownFirst) {
            shownFirst = firstBook
            listState.scrollToItem(0)
        }
    }

    Column(Modifier.fillMaxSize()) {
        CanonMasthead(
            onTitleClick = onHeaderTap,
            actions = {
                OverflowMenu(onOpenSaved = onOpenSaved, onOpenSettings = onOpenSettings, onOpenAbout = onOpenAbout)
            },
        )
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(state.books, key = { _, book -> book.book.workId }) { index, book ->
                BookCard(
                    book = book,
                    cover = state.cover.takeIf { index == 0 },
                    onClick = { onOpenPost(book.part.id) },
                    onPutDown = { viewModel.putDown(book.book.workId) },
                )
            }
            if (state.mix.isNotEmpty()) {
                item(key = "today") {
                    Row(Modifier.padding(start = 16.dp, top = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Today", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        IconButton(onClick = viewModel::shuffle) {
                            Icon(Icons.Filled.Shuffle, contentDescription = "Shuffle", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                items(state.mix, key = { (book, _) -> "mix-${book.book.workId}" }) { (book, cover) ->
                    BookCard(book, cover, onClick = { onOpenPost(book.part.id) }, onPutDown = null)
                }
            }
            if (state.halfRead.isNotEmpty()) {
                item(key = "continue") {
                    Text(
                        "Continue",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp).padding(top = 20.dp, bottom = 4.dp),
                    )
                }
                items(state.halfRead, key = { "half-${it.part.id}" }) { book ->
                    ContinueRow(book, onClick = { onOpenPost(book.part.id) }, onPutAway = { viewModel.putAway(book) })
                }
            }
            if (state.offers.isNotEmpty()) {
                item(key = "offers") {
                    OfferCard(state.offers, hasBooks = state.books.isNotEmpty(), onStart = { viewModel.start(it, onOpenPost) })
                }
            }
            if (state.isLoaded) {
                item(key = "library") {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp).padding(bottom = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (state.mix.isEmpty()) {
                            Text(
                                "You've read the whole library.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 12.dp),
                            )
                        }
                        OutlinedButton(onClick = onOpenLibrary) { Text("Browse the library") }
                    }
                }
            }
        }
    }
}

/** A book's waiting part. One of the reader's own stays until it is read or, with [onPutDown], put down. */
@Composable
internal fun BookCard(book: OpenBook, cover: String?, onClick: () -> Unit, onPutDown: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        if (cover != null) Painting(cover, "")
        Row(Modifier.padding(start = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                book.label(),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            if (onPutDown != null) {
                IconButton(onClick = onPutDown) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Put down ${book.part.workTitle}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Text(book.part.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 16.dp))
        val teaser = book.teaser()
        if (teaser.isNotBlank()) {
            Text(
                teaser,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp).padding(top = 6.dp),
            )
        }
        Text(
            "${book.part.authorName} · ${timeLabel(book.minutesLeft())}${if (book.place > 0f) " left" else ""}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 20.dp),
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** A part left partway through. It stays until it is finished or put away. */
@Composable
private fun ContinueRow(book: OpenBook, onClick: () -> Unit, onPutAway: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
            Text(book.label(), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Text(book.part.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                "${book.part.authorName} · ${percent(book.place)} · ${timeLabel(book.minutesLeft())} left",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        IconButton(onClick = onPutAway) {
            Icon(
                Icons.Filled.Close,
                contentDescription = "Remove ${book.part.workTitle} from Continue",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun OfferCard(offers: List<BookOffer>, hasBooks: Boolean, onStart: (BookOffer) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Text(
            if (hasBooks) "Room for another book" else "Read a whole book, a part at a time",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        offers.forEach { offer ->
            Column(Modifier.fillMaxWidth().clickable { onStart(offer) }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(offerLabel(offer), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                Text(
                    "${offer.authorName} · ${offer.parts} parts",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
