package com.canonreader.app.ui.feed

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.canonreader.app.data.Pick
import com.canonreader.app.data.PicksRepository
import com.canonreader.app.ui.components.CanonMasthead
import com.canonreader.app.ui.components.OverflowMenu
import com.canonreader.app.ui.components.rememberTopOrRefreshAction
import com.canonreader.app.ui.picks.PickCard
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class FeedViewModel @Inject constructor(
    private val repository: PicksRepository,
) : ViewModel() {
    private val _picks = MutableStateFlow<List<Pick>>(emptyList())
    val picks: StateFlow<List<Pick>> = _picks.asStateFlow()

    /** Also runs each time the feed comes back on screen, to pick up a new day. */
    fun refresh() {
        viewModelScope.launch { runCatching { repository.out() }.onSuccess { _picks.value = it } }
    }
}

/** The front page: the day's picks, then earlier ones. The full run of posts is one tap away. */
@Composable
fun FeedScreen(
    onOpenPick: (Long) -> Unit,
    onOpenArchive: () -> Unit,
    onOpenSaved: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    viewModel: FeedViewModel = hiltViewModel(),
) {
    val picks by viewModel.picks.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val onHeaderTap = rememberTopOrRefreshAction(listState, viewModel::refresh)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    Column(Modifier.fillMaxSize()) {
        CanonMasthead(
            onTitleClick = onHeaderTap,
            actions = {
                OverflowMenu(onOpenSaved = onOpenSaved, onOpenSettings = onOpenSettings, onOpenAbout = onOpenAbout)
            },
        )
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            items(picks, key = { it.id }) { pick -> PickCard(pick, onClick = { onOpenPick(pick.id) }) }
            item(key = "archive") {
                Box(Modifier.fillMaxWidth().padding(bottom = 32.dp), contentAlignment = Alignment.Center) {
                    OutlinedButton(onClick = onOpenArchive) { Text("Browse the full archive") }
                }
            }
        }
    }
}
