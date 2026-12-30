package com.canonreader.app.ui.postlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.canonreader.app.data.BookStore
import com.canonreader.app.data.CanonRepository
import com.canonreader.app.data.ReadStore
import com.canonreader.app.domain.Post
import com.canonreader.app.ui.books.BookButton
import com.canonreader.app.ui.components.OverflowMenu
import com.canonreader.app.ui.components.ReadingProgress
import com.canonreader.app.ui.components.TitleRibbon
import com.canonreader.app.ui.post.PostDeckHolder
import com.canonreader.app.ui.theme.CanonOnRibbon
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** What a post list shows: one work in reading order, or search results. */
object ListKind {
    const val WORK = "work"
    const val SEARCH = "search"
}

@HiltViewModel
class PostListViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: CanonRepository,
    private val deckHolder: PostDeckHolder,
    private val readStore: ReadStore,
    private val bookStore: BookStore,
) : ViewModel() {

    val kind: String = checkNotNull(savedStateHandle["kind"])
    val arg: String = checkNotNull(savedStateHandle["arg"])
    val title: String = checkNotNull(savedStateHandle["title"])

    val paginator = Paginator(viewModelScope) { offset, limit ->
        when (kind) {
            ListKind.WORK -> repository.workPage(arg, offset, limit)
            else -> repository.searchPage(arg, offset, limit)
        }
    }

    /** The ids of everything read. */
    val readIds: StateFlow<Set<Long>> = readStore.entries.map { entries -> entries.map { it.postId }.toHashSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), readStore.readIds())

    /** Every part of the work shown, for its progress; empty for a search. */
    val partIds: StateFlow<List<Long>> = flow {
        if (kind == ListKind.WORK) emit(repository.partIds()[arg].orEmpty())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun progress(post: Post, read: Set<Long>): Float = if (post.id in read) 1f else bookStore.place(post).coerceAtMost(.99f)

    /** Record the current list order so the detail screen can swipe through it. */
    fun rememberDeck() {
        deckHolder.ids = paginator.state.value.posts.map { it.id }
    }
}

@Composable
fun PostListScreen(
    onBack: () -> Unit,
    onOpenPost: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    viewModel: PostListViewModel = hiltViewModel(),
) {
    val state by viewModel.paginator.state.collectAsStateWithLifecycle()
    val read by viewModel.readIds.collectAsStateWithLifecycle()
    val parts by viewModel.partIds.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    Scaffold(
        contentWindowInsets = WindowInsets(0.dp),
        topBar = {
            TitleRibbon(
                title = viewModel.title,
                navigation = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = CanonOnRibbon)
                    }
                },
                actions = {
                    OverflowMenu(onOpenSettings = onOpenSettings, onOpenAbout = onOpenAbout)
                },
            )
        },
    ) { innerPadding ->
        PostList(
            state = state,
            listState = listState,
            onOpenPost = { id ->
                viewModel.rememberDeck()
                onOpenPost(id)
            },
            onLoadMore = viewModel.paginator::loadNext,
            onRefresh = viewModel.paginator::refresh,
            modifier = Modifier.padding(innerPadding),
            header = if (viewModel.kind == ListKind.WORK) {
                {
                    item(key = "book") {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            BookButton(viewModel.arg, onOpenPost)
                            ReadingProgress(parts.count { it in read }, parts.size)
                        }
                    }
                }
            } else {
                null
            },
            progress = { viewModel.progress(it, read) },
            showWork = viewModel.kind != ListKind.WORK,
            emptyMessage = when (viewModel.kind) {
                ListKind.SEARCH -> "Nothing matches that search."
                else -> "Nothing here yet."
            },
            endMessage = when (viewModel.kind) {
                ListKind.WORK -> "The end"
                else -> "End of results"
            },
        )
    }
}
