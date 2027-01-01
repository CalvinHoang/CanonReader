package com.canonreader.app.ui.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.canonreader.app.data.CanonRepository
import com.canonreader.app.data.ReadStore
import com.canonreader.app.data.ReadingStreaks
import com.canonreader.app.domain.Post
import com.canonreader.app.ui.components.OverflowMenu
import com.canonreader.app.ui.components.TitleRibbon
import com.canonreader.app.ui.post.PostDeckHolder
import com.canonreader.app.ui.postlist.PostRow
import com.canonreader.app.ui.theme.CanonGilt
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CalendarViewModel @Inject constructor(
    private val repository: CanonRepository,
    readStore: ReadStore,
    private val deckHolder: PostDeckHolder,
) : ViewModel() {

    data class UiState(
        val streaks: ReadingStreaks = ReadingStreaks(),
        val today: LocalDate = LocalDate.now(),
        val displayedMonth: YearMonth = YearMonth.now(),
        val selectedDate: LocalDate = LocalDate.now(),
        val selectedPosts: List<Post> = emptyList(),
        val isLoaded: Boolean = false,
    )

    private val todayFlow = MutableStateFlow(LocalDate.now())
    private val displayedMonthFlow = MutableStateFlow(YearMonth.now())
    private val selectedDateFlow = MutableStateFlow(LocalDate.now())

    val state: StateFlow<UiState> = combine(
        readStore.entries,
        todayFlow,
        displayedMonthFlow,
        selectedDateFlow,
    ) { entries, today, month, selected ->
        val streaks = ReadingStreaks.compute(entries, today = today)
        Triple(streaks, today, month to selected)
    }.mapLatest { (streaks, today, monthAndSelected) ->
        val (month, selected) = monthAndSelected
        val ids = streaks.entriesOn(selected).map { it.postId }
        val posts = if (ids.isEmpty()) emptyList() else runCatching { repository.postsByIds(ids) }.getOrDefault(emptyList())
        UiState(
            streaks = streaks,
            today = today,
            displayedMonth = month,
            selectedDate = selected,
            selectedPosts = posts,
            isLoaded = true,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        UiState(),
    )

    fun refresh() {
        val now = LocalDate.now()
        if (todayFlow.value != now) {
            val wasToday = selectedDateFlow.value == todayFlow.value
            val wasCurrentMonth = displayedMonthFlow.value == YearMonth.from(todayFlow.value)
            todayFlow.value = now
            if (wasCurrentMonth) displayedMonthFlow.value = YearMonth.from(now)
            if (wasToday) selectedDateFlow.value = now
        }
    }

    fun selectDate(date: LocalDate) {
        if (date.isAfter(todayFlow.value)) return
        selectedDateFlow.value = date
        displayedMonthFlow.value = YearMonth.from(date)
    }

    fun previousMonth() {
        val target = displayedMonthFlow.value.minusMonths(1)
        displayedMonthFlow.value = target
        selectedDateFlow.value = defaultDateForMonth(target)
    }

    fun nextMonth() {
        val currentMonth = YearMonth.from(todayFlow.value)
        val target = displayedMonthFlow.value.plusMonths(1)
        if (target.isAfter(currentMonth)) return
        displayedMonthFlow.value = target
        selectedDateFlow.value = if (target == currentMonth) todayFlow.value else defaultDateForMonth(target)
    }

    fun jumpToToday() {
        val today = todayFlow.value
        displayedMonthFlow.value = YearMonth.from(today)
        selectedDateFlow.value = today
    }

    fun rememberDeck() {
        deckHolder.ids = state.value.selectedPosts.map { it.id }
    }

    private fun defaultDateForMonth(month: YearMonth): LocalDate {
        val latestInMonth = state.value.streaks.byDate.keys
            .filter { YearMonth.from(it) == month }
            .maxOrNull()
        return latestInMonth ?: month.atDay(1)
    }
}

@Composable
fun CalendarScreen(
    onOpenPost: (Long) -> Unit,
    onOpenSaved: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    viewModel: CalendarViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    Scaffold(
        contentWindowInsets = WindowInsets(0.dp),
        topBar = {
            TitleRibbon(
                title = "Calendar",
                actions = {
                    OverflowMenu(
                        onOpenSaved = onOpenSaved,
                        onOpenSettings = onOpenSettings,
                        onOpenAbout = onOpenAbout,
                    )
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(key = "streaks") {
                StreakSummaryCard(
                    streaks = state.streaks,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }
            item(key = "calendar") {
                MonthCalendarCard(
                    month = state.displayedMonth,
                    today = state.today,
                    selectedDate = state.selectedDate,
                    streaks = state.streaks,
                    onPreviousMonth = viewModel::previousMonth,
                    onNextMonth = viewModel::nextMonth,
                    onJumpToToday = viewModel::jumpToToday,
                    onSelectDate = viewModel::selectDate,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            item(key = "day-header") {
                DaySectionHeader(
                    date = state.selectedDate,
                    today = state.today,
                    count = state.streaks.countOn(state.selectedDate),
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp),
                )
            }
            if (state.selectedPosts.isNotEmpty()) {
                items(state.selectedPosts, key = { "${state.selectedDate}-${it.id}" }) { post ->
                    PostRow(
                        post = post,
                        showWork = true,
                        onClick = {
                            viewModel.rememberDeck()
                            onOpenPost(post.id)
                        },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            } else if (state.isLoaded) {
                item(key = "day-empty") {
                    val message = when {
                        state.selectedDate == state.today && state.streaks.currentStreak > 0 && !state.streaks.activeToday ->
                            "Nothing finished yet today. Finish a passage to extend your ${state.streaks.currentStreak}-day streak."
                        state.selectedDate == state.today ->
                            "No passages finished today yet."
                        else ->
                            "No passages finished on this day."
                    }
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StreakSummaryCard(
    streaks: ReadingStreaks,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp, horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val streakTint = when {
                streaks.activeToday -> MaterialTheme.colorScheme.primary
                streaks.currentStreak > 0 -> CanonGilt
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val streakCaption = when {
                streaks.activeToday -> "Active today"
                streaks.currentStreak > 0 -> "Read today"
                else -> "Current streak"
            }
            StreakStat(
                icon = Icons.Filled.LocalFireDepartment,
                iconTint = streakTint,
                value = streaks.currentStreak.toString(),
                label = if (streaks.currentStreak == 1) "Day streak" else "Days streak",
                sublabel = if (streaks.currentStreak > 0) streakCaption else null,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .width(1.dp)
                    .height(44.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
            StreakStat(
                icon = Icons.Filled.EmojiEvents,
                iconTint = CanonGilt,
                value = streaks.longestStreak.toString(),
                label = "Best streak",
                sublabel = null,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .width(1.dp)
                    .height(44.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
            StreakStat(
                icon = Icons.Filled.CalendarToday,
                iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                value = streaks.totalDays.toString(),
                label = if (streaks.totalDays == 1) "Day read" else "Days read",
                sublabel = null,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StreakStat(
    icon: ImageVector,
    iconTint: Color,
    value: String,
    label: String,
    sublabel: String?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (sublabel != null) {
            Text(
                text = sublabel,
                style = MaterialTheme.typography.labelSmall,
                color = iconTint,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun MonthCalendarCard(
    month: YearMonth,
    today: LocalDate,
    selectedDate: LocalDate,
    streaks: ReadingStreaks,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onJumpToToday: () -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = LocalLocale.current.platformLocale
    val firstDayOfWeek = remember(locale) { WeekFields.of(locale).firstDayOfWeek }
    val weekdayOrder = remember(firstDayOfWeek) {
        List(7) { offset -> firstDayOfWeek.plus(offset.toLong()) }
    }
    val currentMonth = YearMonth.from(today)
    val canGoNext = month.isBefore(currentMonth)

    val monthEntries = remember(month, streaks) {
        streaks.byDate.entries.filter { YearMonth.from(it.key) == month }
    }
    val monthDaysRead = monthEntries.size
    val monthPassages = monthEntries.sumOf { it.value.size }

    val monthTitle = remember(month, locale) {
        "${month.month.getDisplayName(TextStyle.FULL, locale)} ${month.year}"
    }
    val weeks = remember(month, firstDayOfWeek) { buildMonthGrid(month, firstDayOfWeek) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onPreviousMonth) {
                    Icon(Icons.Filled.ChevronLeft, contentDescription = "Previous month")
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = monthTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (monthDaysRead == 0) {
                            "No passages finished"
                        } else {
                            val d = if (monthDaysRead == 1) "1 day" else "$monthDaysRead days"
                            val p = if (monthPassages == 1) "1 passage" else "$monthPassages passages"
                            "$d · $p"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (canGoNext) {
                    TextButton(
                        onClick = onJumpToToday,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text("Today", style = MaterialTheme.typography.labelMedium)
                    }
                }
                IconButton(onClick = onNextMonth, enabled = canGoNext) {
                    Icon(Icons.Filled.ChevronRight, contentDescription = "Next month")
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(Modifier.fillMaxWidth()) {
                weekdayOrder.forEach { dayOfWeek ->
                    Text(
                        text = dayOfWeek.getDisplayName(TextStyle.NARROW, locale),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            weeks.forEach { week ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    week.forEachIndexed { colIndex, date ->
                        if (date == null) {
                            Spacer(Modifier.weight(1f))
                        } else {
                            val count = streaks.countOn(date)
                            val isRead = count > 0
                            val prevInRowRead = colIndex > 0 && week[colIndex - 1]?.let { streaks.countOn(it) > 0 } == true
                            val nextInRowRead = colIndex < 6 && week[colIndex + 1]?.let { streaks.countOn(it) > 0 } == true
                            DayCell(
                                date = date,
                                count = count,
                                isToday = date == today,
                                isSelected = date == selectedDate,
                                isFuture = date.isAfter(today),
                                connectLeft = isRead && prevInRowRead,
                                connectRight = isRead && nextInRowRead,
                                onClick = { onSelectDate(date) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    count: Int,
    isToday: Boolean,
    isSelected: Boolean,
    isFuture: Boolean,
    connectLeft: Boolean,
    connectRight: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isRead = count > 0
    val connectorColor = MaterialTheme.colorScheme.primaryContainer
    val description = buildString {
        append(date.toString())
        if (count > 0) append(", $count finished")
    }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .semantics { contentDescription = description }
            .then(
                if (!isFuture) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (connectLeft || connectRight) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp),
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(if (connectLeft) connectorColor else Color.Transparent),
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(if (connectRight) connectorColor else Color.Transparent),
                )
            }
        }

        Box(
            modifier = Modifier
                .size(40.dp)
                .then(
                    if (isSelected) Modifier.border(2.dp, CanonGilt, CircleShape) else Modifier,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .then(
                        when {
                            isRead -> Modifier.background(MaterialTheme.colorScheme.primary)
                            isToday -> Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
                            else -> Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = date.dayOfMonth.toString(),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = if (isRead || isToday || isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = when {
                        isRead -> MaterialTheme.colorScheme.onPrimary
                        isFuture -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                        isToday -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                )
                if (count > 1) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 3.dp)
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(CanonGilt),
                    )
                }
            }
        }
    }
}

@Composable
private fun DaySectionHeader(
    date: LocalDate,
    today: LocalDate,
    count: Int,
    modifier: Modifier = Modifier,
) {
    val locale = LocalLocale.current.platformLocale
    val formatted = remember(date, today, locale) {
        val pattern = if (date.year == today.year) "EEEE, d MMMM" else "EEEE, d MMMM yyyy"
        val base = date.format(DateTimeFormatter.ofPattern(pattern, locale))
        when (date) {
            today -> "Today · $base"
            today.minusDays(1) -> "Yesterday · $base"
            else -> base
        }
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = formatted,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (count > 0) {
            Text(
                text = if (count == 1) "1 passage" else "$count passages",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** Splits [month] into 7-column week rows aligned to [firstDayOfWeek], with nulls for padding cells. */
internal fun buildMonthGrid(month: YearMonth, firstDayOfWeek: DayOfWeek): List<List<LocalDate?>> {
    val firstDay = month.atDay(1)
    val leadingBlanks = (firstDay.dayOfWeek.value - firstDayOfWeek.value + 7) % 7
    val cells = ArrayList<LocalDate?>(leadingBlanks + month.lengthOfMonth() + 6)
    repeat(leadingBlanks) { cells += null }
    for (day in 1..month.lengthOfMonth()) {
        cells += month.atDay(day)
    }
    while (cells.size % 7 != 0) {
        cells += null
    }
    return cells.chunked(7)
}
