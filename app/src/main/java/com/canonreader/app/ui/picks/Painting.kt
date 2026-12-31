package com.canonreader.app.ui.picks

import android.graphics.BitmapFactory
import com.canonreader.app.data.artFile
import com.canonreader.app.data.localName
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.canonreader.app.data.PicksRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val cache = LruCache<String, ImageBitmap>(6)

/** A pick's painting from the app's assets, at the 3:2 shape the pipeline crops to. */
@Composable
fun Painting(image: String, description: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bitmap by produceState(initialValue = cache.get(image), image) {
        value = cache.get(image)
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    if (localName.matches(image)) BitmapFactory.decodeFile(context.artFile(image).path)?.asImageBitmap()
                    else context.assets.open("${PicksRepository.ASSET_DIR}/$image")
                        .use(BitmapFactory::decodeStream)
                        ?.asImageBitmap()
                }.getOrNull()
            }?.also { cache.put(image, it) }
        }
    }
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(3f / 2f)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        bitmap?.let {
            Image(it, contentDescription = description, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}
