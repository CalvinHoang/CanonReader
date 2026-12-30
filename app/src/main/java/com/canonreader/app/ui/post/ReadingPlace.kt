package com.canonreader.app.ui.post

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.canonreader.app.ui.components.Passage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/**
 * Opens the [passage] at [place], a fraction of its length, and reports the new place through
 * [onMoved] when scrolling settles. After a long break ([stepBack]) it opens a little
 * earlier, so the last lines read are on screen again. Returns false until it is there.
 */
@Composable
internal fun rememberReadingPlace(
    contentKey: Any,
    listState: LazyListState,
    passage: Passage,
    place: Float,
    stepBack: Boolean,
    onMoved: (Float) -> Unit,
): Boolean {
    var isAtPlace by rememberSaveable(contentKey) { mutableStateOf(place <= 0f) }
    var moved by remember(contentKey) { mutableStateOf<Float?>(null) }
    LaunchedEffect(contentKey) {
        if (!isAtPlace) {
            val (piece, fraction) = passage.find(place)
            val index = TEXT_INDEX + piece
            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > index }
            listState.scrollToItem(index)
            val text = snapshotFlow { listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } }
                .filterNotNull().first()
            val back = if (stepBack) listState.layoutInfo.viewportSize.height * 2 / 5 else 0
            listState.scrollToItem(index, (text.size * fraction).toInt() - back)
            isAtPlace = true
        }
        snapshotFlow { listState.place(passage) }.drop(1).collectLatest { now ->
            moved = now
            delay(SETTLE_MS)
            onMoved(now)
            moved = null
        }
    }
    // Leaving straight after a scroll shouldn't lose it.
    DisposableEffect(contentKey) { onDispose { moved?.let(onMoved) } }
    return isAtPlace
}

private fun LazyListState.place(passage: Passage): Float {
    val index = firstVisibleItemIndex
    if (index < TEXT_INDEX) return 0f
    if (index >= TEXT_INDEX + passage.pieces.size) return 1f
    val text = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return 1f
    return passage.place(index - TEXT_INDEX, (firstVisibleItemScrollOffset.toFloat() / text.size).coerceIn(0f, 1f))
}

private const val SETTLE_MS = 400L
