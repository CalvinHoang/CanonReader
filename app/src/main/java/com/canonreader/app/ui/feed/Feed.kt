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
import com.canonreader.app.data.OpenBook
import com.canonreader.app.data.Pick
import com.canonreader.app.data.PicksRepository
import com.canonreader.app.data.label
import com.canonreader.app.data.minutesLeft
import com.canonreader.app.data.teaser
import com.canonreader.app.ui.books.offerLabel
import com.canonreader.app.ui.components.CanonMasthead
import com.canonreader.app.ui.components.OverflowMenu
import com.canonreader.app.ui.components.rememberTopOrRefreshAction
import com.canonreader.app.ui.picks.Painting
import com.canonreader.app.ui.picks.PickCard
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class FeedViewModel @Inject constructor(
    private val picks: PicksRepository,
    private val books: BooksRepository,
    private val store: BookStore,
    private val canon: CanonRepository,
    private val frontPage: FrontPage,
) : ViewModel() {
    data class UiState(
        val books: List<OpenBook> = emptyList(),
        /** Painting for the book at the top. */
        val cover: String? = null,
        val offers: List<BookOffer> = emptyList(),
        val picks: List<Pick> = emptyList(),
        val isLoaded: Boolean = false,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch { books.shelf.collect { load() } }
    }

    /** Also runs each time the feed comes back on screen, to pick up a new day. */
    fun refresh() {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        runCatching {
            val open = books.open()
            UiState(open, open.firstOrNull()?.let { frontPage.cover(it.part.workId) }, books.offers(), picks.out(), isLoaded = true)
        }.onSuccess { _state.value = it }
    }

    fun putDown(workId: String) = store.putDown(workId)

    fun start(offer: BookOffer, onOpenPost: (Long) -> Unit) {
        store.start(offer.workId)
        viewModelScope.launch { canon.postInWork(offer.workId, offer.nextPart)?.let { onOpenPost(it.id) } }
    }
}

/** The front page: the books on the go, whichever is next first, then short passages. */
@Composable
fun FeedScreen(
    onOpenPick: (Long) -> Unit,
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
            if (state.offers.isNotEmpty()) {
                item(key = "offers") {
                    OfferCard(state.offers, hasBooks = state.books.isNotEmpty(), onStart = { viewModel.start(it, onOpenPost) })
                }
            }
            items(state.picks, key = { it.id }) { pick -> PickCard(pick, onClick = { onOpenPick(pick.id) }) }
            if (state.isLoaded) {
                item(key = "library") {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp).padding(bottom = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (state.picks.isEmpty()) {
                            Text(
                                "You've read every passage here. New ones come tomorrow.",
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

/** A book's waiting part. It stays until it is read. */
@Composable
internal fun BookCard(book: OpenBook, cover: String?, onClick: () -> Unit, onPutDown: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        if (cover != null) Painting(cover, "")
        Row(Modifier.padding(start = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                book.label(),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onPutDown) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "Put down ${book.part.workTitle}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
            "${book.part.authorName} · ${book.minutesLeft()} min${if (book.place > 0f) " left" else ""}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 20.dp),
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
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
