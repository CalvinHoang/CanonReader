package com.canonreader.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.canonreader.app.data.ReadSoFar
import java.util.Locale

/** "12 of 109 parts · 14%" over a bar, which goes by words. Nothing at all until something has been read. */
@Composable
fun ReadingProgress(read: ReadSoFar?, parts: Int, words: Int, modifier: Modifier = Modifier) {
    if (read == null || words <= 0 || read.parts == 0 && read.words * 1000L < words) return
    val fraction = (read.words.toFloat() / words).coerceAtMost(1f)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            when {
                read.parts >= parts -> "✓ Finished"
                read.parts == 0 -> "${percent(fraction)} read"
                else -> "${read.parts} of $parts parts · ${percent(fraction)}"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
    }
}

/** Small amounts get a decimal place, so that an evening with a very long book shows. */
internal fun percent(fraction: Float): String =
    if (fraction < 0.1f) String.format(Locale.ROOT, "%.1f%%", fraction * 100) else "${(fraction * 100).toInt().coerceAtMost(99)}%"
