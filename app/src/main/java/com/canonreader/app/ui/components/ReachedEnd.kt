package com.canonreader.app.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * Calls [onReached] once the item at [endIndex] has come on screen. Waits a few seconds first,
 * so opening a passage short enough to fit on one screen doesn't count as reading it.
 */
@Composable
fun ReachedEndEffect(contentKey: Any, listState: LazyListState, endIndex: Int, onReached: () -> Unit) {
    LaunchedEffect(contentKey) {
        delay(MIN_READ_MS)
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .first { it >= endIndex }
        onReached()
    }
}

private const val MIN_READ_MS = 8_000L
