package com.canonreader.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.canonreader.app.data.BookOffer
import com.canonreader.app.data.MixRepository
import com.canonreader.app.data.ReadStore
import com.canonreader.app.data.preferences.ThemeMode
import com.canonreader.app.data.preferences.ThemePreferences
import com.canonreader.app.domain.partLabel
import com.canonreader.app.ui.components.TitleRibbon
import com.canonreader.app.ui.theme.CanonOnRibbon
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val themePreferences: ThemePreferences,
    readStore: ReadStore,
    private val mix: MixRepository,
) : ViewModel() {
    val recentReading: Pair<Int, Int> = readStore.recent(days = 14)
    val themeMode: StateFlow<ThemeMode> = themePreferences.themeMode

    val lotterySize: StateFlow<Int> = mix.size

    /** The books the lottery is limited to; none when it draws on all of them. */
    val lotteryBooks: StateFlow<List<BookOffer>> = mix.changes.map { mix.pool() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setLotterySize(size: Int) = mix.setSize(size)

    fun swap(workId: String) {
        viewModelScope.launch { mix.swap(workId) }
    }

    fun setThemeMode(mode: ThemeMode) = themePreferences.setThemeMode(mode)
}

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val lotterySize by viewModel.lotterySize.collectAsStateWithLifecycle()
    val lotteryBooks by viewModel.lotteryBooks.collectAsStateWithLifecycle()

    Scaffold(
        contentWindowInsets = WindowInsets(0.dp),
        topBar = {
            TitleRibbon(
                title = "Settings",
                navigation = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = CanonOnRibbon)
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            SectionHeader("Your reading")
            val (finished, onDays) = viewModel.recentReading
            Note(
                if (finished == 0) "Nothing finished in the last 14 days."
                else "Last 14 days: $finished finished, on $onDays ${if (onDays == 1) "day" else "days"}.",
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader("Today's four are drawn from")
            MixRepository.SIZES.forEach { size ->
                OptionRow(if (size == MixRepository.ALL) "All books" else "$size books", lotterySize == size) { viewModel.setLotterySize(size) }
            }
            if (lotteryBooks.isNotEmpty()) {
                Note("When you finish one of these, another takes its place.")
                lotteryBooks.forEach { book -> LotteryRow(book, onSwap = { viewModel.swap(book.workId) }) }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader("Appearance")
            OptionRow("Follow system", themeMode == ThemeMode.SYSTEM) { viewModel.setThemeMode(ThemeMode.SYSTEM) }
            OptionRow("Light", themeMode == ThemeMode.LIGHT) { viewModel.setThemeMode(ThemeMode.LIGHT) }
            OptionRow("Dark", themeMode == ThemeMode.DARK) { viewModel.setThemeMode(ThemeMode.DARK) }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@Composable
private fun LotteryRow(book: BookOffer, onSwap: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(book.title, style = MaterialTheme.typography.bodyLarge)
            Text(
                "${book.authorName} · ${partLabel(book.nextPart, book.parts)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onSwap) {
            Icon(Icons.Filled.SwapHoriz, contentDescription = "Swap ${book.title} for another", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun OptionRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
    }
}
