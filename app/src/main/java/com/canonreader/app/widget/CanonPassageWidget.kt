package com.canonreader.app.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider as DayNightColorProvider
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
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.canonreader.app.MainActivity
import com.canonreader.app.R
import com.canonreader.app.data.SavedStore
import com.canonreader.app.data.preferences.ThemeMode
import com.canonreader.app.data.preferences.ThemePreferences
import com.canonreader.app.ui.theme.CanonGilt
import com.canonreader.app.ui.theme.CanonInk
import com.canonreader.app.ui.theme.CanonOxblood
import com.canonreader.app.ui.theme.CanonSepia
import com.canonreader.app.ui.theme.CanonVellum
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun passageWidgetRepository(): PassageWidgetRepository
    fun canonRepository(): com.canonreader.app.data.CanonRepository
    fun dripSchedule(): com.canonreader.app.data.DripSchedule
    fun savedStore(): SavedStore
    fun themePreferences(): ThemePreferences
}

internal fun widgetEntryPoint(context: Context): WidgetEntryPoint =
    EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java)

class CanonPassageWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(COMPACT_SIZE, EXPANDED_SIZE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val entryPoint = widgetEntryPoint(context)
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val themeMode = entryPoint.themePreferences().themeMode.value
        val passage = runCatching {
            entryPoint.passageWidgetRepository().resolvePassage(widgetId = appWidgetId)
        }.getOrNull()

        provideContent {
            val palette = widgetPalette(themeMode)
            if (passage == null) {
                EmptyPassageCard(palette = palette)
            } else {
                PassageCard(
                    appWidgetId = appWidgetId,
                    passage = passage,
                    palette = palette,
                )
            }
        }
    }

    companion object {
        private val COMPACT_SIZE = DpSize(250.dp, 110.dp)
        private val EXPANDED_SIZE = DpSize(250.dp, 220.dp)

        suspend fun refreshAll(context: Context) {
            runCatching { CanonPassageWidget().updateAll(context) }
        }
    }
}

internal data class WidgetPalette(
    val surface: ColorProvider,
    val ink: ColorProvider,
    val muted: ColorProvider,
    val accent: ColorProvider,
    val divider: ColorProvider,
)

internal fun widgetPalette(mode: ThemeMode): WidgetPalette {
    val lightDivider = Color(0xFFE4D8BD)
    val darkPaper = Color(0xFF17130F)
    val darkInk = Color(0xFFE9DEC6)
    val darkMuted = Color(0xFFB3A48C)
    val darkDivider = Color(0xFF30281F)
    return when (mode) {
        ThemeMode.LIGHT -> WidgetPalette(
            surface = ColorProvider(CanonVellum),
            ink = ColorProvider(CanonInk),
            muted = ColorProvider(CanonSepia),
            accent = ColorProvider(CanonOxblood),
            divider = ColorProvider(lightDivider),
        )
        ThemeMode.DARK -> WidgetPalette(
            surface = ColorProvider(darkPaper),
            ink = ColorProvider(darkInk),
            muted = ColorProvider(darkMuted),
            accent = ColorProvider(CanonGilt),
            divider = ColorProvider(darkDivider),
        )
        ThemeMode.SYSTEM -> WidgetPalette(
            surface = DayNightColorProvider(day = CanonVellum, night = darkPaper),
            ink = DayNightColorProvider(day = CanonInk, night = darkInk),
            muted = DayNightColorProvider(day = CanonSepia, night = darkMuted),
            accent = DayNightColorProvider(day = CanonOxblood, night = CanonGilt),
            divider = DayNightColorProvider(day = lightDivider, night = darkDivider),
        )
    }
}

@Composable
private fun PassageCard(
    appWidgetId: Int,
    passage: WidgetPassage,
    palette: WidgetPalette,
) {
    val context = LocalContext.current
    val size = LocalSize.current
    val isExpanded = size.height >= 200.dp
    val openIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        data = Uri.parse("canonreader://widget/$appWidgetId/post/${passage.postId}")
        putExtra(MainActivity.EXTRA_OPEN_POST_ID, passage.postId)
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(palette.surface)
            .cornerRadius(16.dp)
            .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 6.dp),
    ) {
        // Text area takes all remaining space above the reserved control row.
        Column(
            modifier = GlanceModifier
                .fillMaxWidth()
                .defaultWeight()
                .clickable(actionStartActivity(openIntent)),
        ) {
            val attribution = listOf(passage.authorName, passage.workTitle)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            Text(
                text = attribution,
                style = TextStyle(
                    color = palette.muted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
            )
            if (isExpanded && passage.section.isNotBlank()) {
                Text(
                    text = passage.section,
                    style = TextStyle(
                        color = palette.muted,
                        fontSize = 11.sp,
                    ),
                    maxLines = 1,
                )
            }
            Spacer(GlanceModifier.height(6.dp))
            Text(
                text = if (isExpanded) passage.expandedBody else passage.compactBody,
                style = TextStyle(
                    color = palette.ink,
                    fontSize = 14.sp,
                    fontFamily = FontFamily.Serif,
                ),
                maxLines = if (isExpanded) 12 else 4,
            )
        }

        // Controls row is always reserved at the bottom with 48dp touch targets.
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            horizontalAlignment = Alignment.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val saveLabel = if (passage.isSaved) "Remove from saved" else "Save post"
            Box(
                modifier = GlanceModifier
                    .size(48.dp)
                    .semantics { contentDescription = saveLabel }
                    .clickable(
                        actionRunCallback<ToggleSaveAction>(
                            actionParametersOf(
                                KEY_POST_ID to passage.postId,
                                KEY_TARGET_SAVED to !passage.isSaved,
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(
                        if (passage.isSaved) {
                            R.drawable.ic_widget_bookmark_filled
                        } else {
                            R.drawable.ic_widget_bookmark_outline
                        },
                    ),
                    contentDescription = saveLabel,
                    colorFilter = ColorFilter.tint(
                        if (passage.isSaved) palette.accent else palette.muted,
                    ),
                    modifier = GlanceModifier.size(20.dp),
                )
            }

            if (passage.canAdvance) {
                Box(
                    modifier = GlanceModifier
                        .size(48.dp)
                        .semantics { contentDescription = "Next passage" }
                        .clickable(actionRunCallback<NextPassageAction>()),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_next),
                        contentDescription = "Next passage",
                        colorFilter = ColorFilter.tint(palette.muted),
                        modifier = GlanceModifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyPassageCard(palette: WidgetPalette) {
    val context = LocalContext.current
    val openApp = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(palette.surface)
            .cornerRadius(16.dp)
            .clickable(actionStartActivity(openApp))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Canon",
            style = TextStyle(color = palette.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium),
        )
        Spacer(GlanceModifier.height(6.dp))
        Text(
            text = "Open Canon",
            style = TextStyle(color = palette.ink, fontSize = 15.sp, fontFamily = FontFamily.Serif),
        )
    }
}

class ToggleSaveAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val postId = parameters[KEY_POST_ID] ?: return
        val targetSaved = parameters[KEY_TARGET_SAVED] ?: return
        widgetEntryPoint(context).savedStore().setSaved(postId, targetSaved)
        CanonPassageWidget.refreshAll(context)
        CanonFeedWidget.refreshAll(context)
    }
}

class NextPassageAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        widgetEntryPoint(context).passageWidgetRepository().resolvePassage(
            widgetId = appWidgetId,
            forceRotate = true,
        )
        CanonPassageWidget().update(context, glanceId)
    }
}

private val KEY_POST_ID = ActionParameters.Key<Long>("post_id")
private val KEY_TARGET_SAVED = ActionParameters.Key<Boolean>("target_saved")
