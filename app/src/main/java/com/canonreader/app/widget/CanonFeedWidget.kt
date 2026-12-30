package com.canonreader.app.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.canonreader.app.MainActivity
import com.canonreader.app.R
import com.canonreader.app.data.DripSchedule
import com.canonreader.app.domain.Post
import com.canonreader.app.domain.toArrivalString
import com.canonreader.app.domain.toShortDisplayString
import com.canonreader.app.domain.toTimeString
import java.time.LocalDate

/**
 * Scrollable "What's new" home-screen feed widget designed for launcher feed screens
 * (such as Luna's left feed page). Shows the publishing status line and the latest
 * published posts; tapping any row opens that post directly in Canon.
 */
class CanonFeedWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Single

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val entryPoint = widgetEntryPoint(context)
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val themeMode = entryPoint.themePreferences().themeMode.value
        val repo = entryPoint.canonRepository()
        val drip = entryPoint.dripSchedule()
        val savedIds = entryPoint.savedStore().entries.value.map { it.postId }.toHashSet()

        val posts = runCatching { repo.feedPage(offset = 0, limit = FEED_LIMIT) }.getOrDefault(emptyList())
        val statusLine = runCatching { buildStatusLine(repo.total(), drip) }.getOrDefault("Latest posts")

        provideContent {
            val palette = widgetPalette(themeMode)
            FeedWidgetContent(
                appWidgetId = appWidgetId,
                statusLine = statusLine,
                posts = posts,
                savedIds = savedIds,
                palette = palette,
            )
        }
    }

    companion object {
        private const val FEED_LIMIT = 20

        suspend fun refreshAll(context: Context) {
            runCatching { CanonFeedWidget().updateAll(context) }
        }
    }
}

class CanonFeedWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CanonFeedWidget()
}

class RefreshFeedWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        CanonFeedWidget().update(context, glanceId)
    }
}

internal fun buildStatusLine(total: Int, drip: DripSchedule): String {
    if (drip.unlockAll.value) return "Archive open · $total posts"
    val today = drip.publishedToday(total)
    val next = drip.nextArrival(total)
    return when {
        next == null -> "All $total posts published"
        next.toLocalDate() == LocalDate.now(next.zone) ->
            "$today new today · next at ${next.toTimeString()}"
        else -> "$today new today · next ${next.toArrivalString()}"
    }
}

@Composable
private fun FeedWidgetContent(
    appWidgetId: Int,
    statusLine: String,
    posts: List<Post>,
    savedIds: Set<Long>,
    palette: WidgetPalette,
) {
    val context = LocalContext.current
    val openAppIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(palette.surface)
            .cornerRadius(16.dp),
    ) {
        // Header: tap left to open the full feed, tap right to refresh for newly-dropped posts.
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = GlanceModifier
                    .defaultWeight()
                    .clickable(actionStartActivity(openAppIntent)),
            ) {
                Text(
                    text = "Canon",
                    style = TextStyle(
                        color = palette.accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                Text(
                    text = statusLine,
                    style = TextStyle(
                        color = palette.muted,
                        fontSize = 11.sp,
                    ),
                    maxLines = 1,
                )
            }

            Box(
                modifier = GlanceModifier
                    .size(44.dp)
                    .semantics { contentDescription = "Refresh feed" }
                    .clickable(actionRunCallback<RefreshFeedWidgetAction>()),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_refresh),
                    contentDescription = "Refresh feed",
                    colorFilter = ColorFilter.tint(palette.muted),
                    modifier = GlanceModifier.size(18.dp),
                )
            }
        }

        Box(
            modifier = GlanceModifier
                .fillMaxWidth()
                .height(1.dp)
                .background(palette.divider),
        ) {}

        if (posts.isEmpty()) {
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight()
                    .clickable(actionStartActivity(openAppIntent))
                    .padding(16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = "Open Canon to start reading",
                    style = TextStyle(
                        color = palette.ink,
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Serif,
                    ),
                )
            }
        } else {
            LazyColumn(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight(),
            ) {
                items(posts, itemId = { it.id }) { post ->
                    FeedWidgetRow(
                        appWidgetId = appWidgetId,
                        post = post,
                        isSaved = post.id in savedIds,
                        palette = palette,
                    )
                }
            }
        }
    }
}

@Composable
private fun FeedWidgetRow(
    appWidgetId: Int,
    post: Post,
    isSaved: Boolean,
    palette: WidgetPalette,
) {
    val context = LocalContext.current
    val openPostIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        data = Uri.parse("canonreader://feed-widget/$appWidgetId/post/${post.id}")
        putExtra(MainActivity.EXTRA_OPEN_POST_ID, post.id)
    }

    Column(
        modifier = GlanceModifier
            .fillMaxWidth()
            .clickable(actionStartActivity(openPostIntent)),
    ) {
        Column(
            modifier = GlanceModifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = post.title,
                    style = TextStyle(
                        color = palette.ink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 2,
                    modifier = GlanceModifier.defaultWeight(),
                )
                if (isSaved) {
                    Spacer(GlanceModifier.width(6.dp))
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_bookmark_filled),
                        contentDescription = "Saved",
                        colorFilter = ColorFilter.tint(palette.accent),
                        modifier = GlanceModifier.size(14.dp),
                    )
                }
            }
            if (post.excerpt.isNotBlank()) {
                Spacer(GlanceModifier.height(3.dp))
                Text(
                    text = post.excerpt,
                    style = TextStyle(
                        color = palette.muted,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Serif,
                    ),
                    maxLines = 2,
                )
            }
            Spacer(GlanceModifier.height(4.dp))
            val meta = listOfNotNull(
                post.authorName.takeIf { it.isNotBlank() },
                post.workTitle.takeIf { it.isNotBlank() },
                post.publishedAt?.toShortDisplayString(),
            ).joinToString(" · ")
            Text(
                text = meta,
                style = TextStyle(
                    color = palette.muted,
                    fontSize = 11.sp,
                ),
                maxLines = 1,
            )
        }
        Box(
            modifier = GlanceModifier
                .fillMaxWidth()
                .height(1.dp)
                .background(palette.divider),
        ) {}
    }
}
