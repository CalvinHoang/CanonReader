package com.canonreader.app.ui.post

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.canonreader.app.data.Artwork
import com.canonreader.app.data.Picture
import com.canonreader.app.domain.Post
import com.canonreader.app.ui.picks.Painting
import kotlinx.coroutines.launch

@Composable
internal fun PersonalPicture(post: Post, artwork: Artwork) {
    var picture by remember(post.id) { mutableStateOf<Picture?>(null) }
    var menu by remember { mutableStateOf(false) }
    var book by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(post.id) { picture = runCatching { artwork.resolve(post) }.getOrNull() }
    fun change(uri: android.net.Uri?, match: Boolean = false) {
        scope.launch {
            error = runCatching {
                artwork.choose(post, book, uri, match)
                picture = artwork.resolve(post)
            }.isFailure
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) change(uri)
    }
    picture?.let { Painting(it.image, it.credit) }
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(if (error) "Couldn’t load that image" else picture?.credit.orEmpty(),
            style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
        Box {
            TextButton(onClick = { menu = true }) { Text("Artwork") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                for (whole in listOf(false, true)) {
                    val label = if (whole) "book" else "passage"
                    DropdownMenuItem(text = { Text("Choose $label image") }, onClick = {
                        menu = false
                        book = whole
                        picker.launch(arrayOf("image/*"))
                    })
                    DropdownMenuItem(text = { Text("Match paintings for $label") }, onClick = {
                        menu = false
                        book = whole
                        change(null, match = true)
                    })
                    DropdownMenuItem(text = { Text("Reset $label image") }, onClick = {
                        menu = false
                        book = whole
                        change(null)
                    })
                }
            }
        }
    }
}
