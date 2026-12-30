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

/** "12 of 109 parts read" over a bar. Nothing at all until something has been read. */
@Composable
fun ReadingProgress(read: Int, total: Int, modifier: Modifier = Modifier) {
    if (read <= 0 || total <= 0) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            if (read >= total) "✓ Finished" else "$read of $total parts read",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        LinearProgressIndicator(progress = { read.toFloat() / total }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
    }
}
