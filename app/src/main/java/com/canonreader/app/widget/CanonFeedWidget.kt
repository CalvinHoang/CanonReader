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
import com.canonreader.app.data.FrontRow

/**
 * Scrollable home-screen widget with the front page: the books on the go and the passages.
 * Tapping a row opens it in Canon.
 */
class CanonFeedWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Single

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val entryPoint = widgetEntryPoint(context)
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val themeMode = entryPoint.themePreferences().themeMode.value

        val posts = runCatching { entryPoint.frontPage().rows() }.getOrDefault(emptyList())

        provideContent {
            val palette = widgetPalette(themeMode)
            FeedWidgetContent(
                appWidgetId = appWidgetId,
                posts = posts,
                palette = palette,
            )
        }
    }

    companion object {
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

@Composable
private fun FeedWidgetContent(
    appWidgetId: Int,
    posts: List<FrontRow>,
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
        // Header: tap left to open the full feed, tap right to refresh.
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
                    text = posts.firstOrNull { it.inSet }?.section?.takeUnless { it == "Today" } ?: "Canon",
                    style = TextStyle(
                        color = palette.accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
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
    post: FrontRow,
    palette: WidgetPalette,
) {
    val context = LocalContext.current
    val openPostIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        data = Uri.parse("canonreader://feed-widget/$appWidgetId/post/${post.id}")
        putExtra(if (post.continuation) MainActivity.EXTRA_NEXT_SET else MainActivity.EXTRA_OPEN_POST_ID, post.id)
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
        ) content@{
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (post.isRead) "✓  ${post.title}" else post.title,
                    style = TextStyle(
                        color = when {
                            post.continuation -> palette.accent
                            post.isRead -> palette.muted
                            else -> palette.ink
                        },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 2,
                    modifier = GlanceModifier.defaultWeight(),
                )
            }
            if (post.continuation) return@content
            if (!post.isRead && post.excerpt.isNotBlank()) {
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
                post.author.takeIf { it.isNotBlank() },
                post.source.takeIf { it.isNotBlank() },
                "${post.minutes} min",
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
