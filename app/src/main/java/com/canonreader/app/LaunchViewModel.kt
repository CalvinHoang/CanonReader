package com.canonreader.app

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.canonreader.app.data.PicksRepository
import com.canonreader.app.data.SearchIndex
import com.canonreader.app.ui.navigation.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Where the app starts. Something opened from outside (the home screen, a widget) is the
 * start itself rather than a screen on top of the front page, so one Back returns to where
 * the reader came from.
 */
@HiltViewModel
class LaunchViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    searchIndex: SearchIndex,
    private val mix: com.canonreader.app.data.MixRepository,
) : ViewModel() {

    init {
        // After an update the index takes a while to build, so start before anyone searches.
        viewModelScope.launch { runCatching { searchIndex.get() } }
    }

    /** [route] is null for the front page. A new [serial] means a new back stack. */
    data class Launch(val serial: Int, val route: String?)

    private val _launch = MutableStateFlow(Launch(saved[KEY_SERIAL] ?: 0, saved[KEY_ROUTE]))
    val launch: StateFlow<Launch> = _launch.asStateFlow()

    fun open(id: Long) = start(if (PicksRepository.isPick(id)) Routes.pick(id) else Routes.post(id))

    /** The app was opened as an app: leave a passage behind, but not the reader's own place. */
    fun nextSet(token: Long) {
        start(null)
        viewModelScope.launch { mix.advance(token) }
    }

    fun openFrontPage() {
        if (_launch.value.route != null) start(null)
    }

    private fun start(route: String?) {
        val next = Launch(_launch.value.serial + 1, route)
        saved[KEY_SERIAL] = next.serial
        saved[KEY_ROUTE] = next.route
        _launch.value = next
    }

    private companion object {
        const val KEY_SERIAL = "launch_serial"
        const val KEY_ROUTE = "launch_route"
    }
}
