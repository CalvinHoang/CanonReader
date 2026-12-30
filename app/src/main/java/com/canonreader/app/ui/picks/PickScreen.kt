package com.canonreader.app.ui.picks

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.canonreader.app.data.Pick
import com.canonreader.app.data.PicksRepository
import com.canonreader.app.data.ReadStore
import com.canonreader.app.domain.readingMinutes
import com.canonreader.app.ui.components.ErrorState
import com.canonreader.app.ui.components.HtmlContent
import com.canonreader.app.ui.components.LoadingState
import com.canonreader.app.ui.components.ReachedEndEffect
import com.canonreader.app.ui.components.TitleRibbon
import com.canonreader.app.ui.theme.CanonOnRibbon
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PickViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val picks: PicksRepository,
    private val readStore: ReadStore,
) : ViewModel() {
    data class UiState(val pick: Pick? = null, val next: Pick? = null, val isLoading: Boolean = true)

    private val id: Long = checkNotNull(savedStateHandle["id"])
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val pick = runCatching { picks.pick(id) }.getOrNull()
            val read = readStore.readIds()
            val next = runCatching { picks.out() }.getOrDefault(emptyList())
                .firstOrNull { it.id != id && it.id !in read }
            _state.value = UiState(pick, next, isLoading = false)
        }
    }

    fun markRead() = readStore.markRead(id)
}

/** One pick: painting, headline, the passage, then ways further in. */
@Composable
fun PickScreen(
    onBack: () -> Unit,
    onOpenPost: (Long) -> Unit,
    onOpenPick: (Long) -> Unit,
    viewModel: PickViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val pick = state.pick

    Scaffold(
        contentWindowInsets = WindowInsets(0.dp),
        topBar = {
            TitleRibbon(
                title = "",
                navigation = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = CanonOnRibbon)
                    }
                },
                actions = {
                    if (pick != null) {
                        IconButton(onClick = {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "${pick.hook}\n\n— ${pick.authorName}, ${pick.workTitle}")
                            }
                            context.startActivity(Intent.createChooser(send, "Share passage"))
                        }) {
                            Icon(Icons.Filled.Share, contentDescription = "Share passage", tint = CanonOnRibbon)
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        when {
            pick != null -> PickContent(
                pick = pick,
                next = state.next,
                onFinished = viewModel::markRead,
                onOpenPost = onOpenPost,
                onOpenPick = onOpenPick,
                modifier = Modifier.padding(innerPadding),
            )
            state.isLoading -> LoadingState(Modifier.padding(innerPadding))
            else -> ErrorState("This passage couldn't be opened.", Modifier.padding(innerPadding))
        }
    }
}

@Composable
fun PickContent(
    pick: Pick,
    next: Pick?,
    onFinished: () -> Unit,
    onOpenPost: (Long) -> Unit,
    onOpenPick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    // The passage is finished when its last line has been on screen, not the links below it.
    ReachedEndEffect(pick.id, listState, endIndex = CREDIT_INDEX, onReached = onFinished)

    LazyColumn(state = listState, modifier = modifier.fillMaxSize()) {
        item { Painting(pick.image, "${pick.painting}, ${pick.artist}") }
        item {
            Column(Modifier.padding(horizontal = 20.dp).padding(top = 20.dp, bottom = 20.dp)) {
                Text(pick.hook, style = MaterialTheme.typography.headlineSmall)
                Text(
                    "${pick.authorName} · ${pick.workTitle} · ${readingMinutes(pick.words)} min",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        item {
            HtmlContent(pick.html, modifier = Modifier.padding(horizontal = 20.dp), selectable = true)
        }
        item {
            Text(
                buildString {
                    append(pick.workTitle)
                    pick.translator?.let { append(", translated by ").append(it) }
                    append(".\nPainting: ${pick.painting}, ${pick.artist}. The Met, Open Access.")
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp),
            )
        }
        item {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedButton(onClick = { onOpenPost(pick.postId) }) { Text("Read the section it comes from") }
                if (pick.workStartId != pick.postId) {
                    TextButton(onClick = { onOpenPost(pick.workStartId) }) {
                        Text("Start ${pick.workTitle} from the beginning")
                    }
                }
            }
        }
        if (next != null) {
            item {
                PickCard(next, onClick = { onOpenPick(next.id) }, modifier = Modifier.padding(top = 32.dp))
            }
        }
        item { Spacer(Modifier.navigationBarsPadding().padding(bottom = 24.dp)) }
    }
}

/** Full-width painting, headline and source: the whole pitch for a passage. */
@Composable
fun PickCard(pick: Pick, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Painting(pick.image, "${pick.painting}, ${pick.artist}")
        Text(
            pick.hook,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = 16.dp).padding(top = 14.dp),
        )
        Text(
            "${pick.authorName} · ${readingMinutes(pick.words)} min",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 28.dp),
        )
    }
}

/** Position of the source credit in the list: painting, headline, passage, credit. */
private const val CREDIT_INDEX = 3
