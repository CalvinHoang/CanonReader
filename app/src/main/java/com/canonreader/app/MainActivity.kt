package com.canonreader.app

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canonreader.app.data.preferences.ThemeMode
import com.canonreader.app.ui.navigation.CanonApp
import com.canonreader.app.ui.theme.CanonTheme
import com.canonreader.app.ui.theme.ThemeViewModel
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val themeViewModel: ThemeViewModel by viewModels()

    private val launchViewModel: LaunchViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A restored activity still has its old intent; its place is already saved.
        if (savedInstanceState == null) openTarget(intent)
        updateRecentsScreenshot(launchViewModel.launch.value.route == null)
        // The oxblood ribbon sits under the status bar in both themes, so its icons stay light.
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT))
        setContent {
            val themeMode by themeViewModel.themeMode.collectAsStateWithLifecycle()
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            CanonTheme(darkTheme = darkTheme) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val launch by launchViewModel.launch.collectAsStateWithLifecycle()
                    LaunchedEffect(launch.route) {
                        updateRecentsScreenshot(launch.route == null)
                    }
                    key(launch.serial) {
                        CanonApp(
                            startRoute = launch.route,
                            onExit = {
                                if (launch.route != null) finishAndRemoveTask() else finish()
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!openTarget(intent)) launchViewModel.openFrontPage()
        updateRecentsScreenshot(launchViewModel.launch.value.route == null)
    }

    /**
     * Prevents Android from caching a screenshot of an externally opened passage as a task
     * snapshot, which would otherwise flash when the next passage is tapped from Lunar Home.
     */
    private fun updateRecentsScreenshot(allow: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(allow)
        }
    }

    /** Opens the passage [intent] names, if any. */
    private fun openTarget(intent: Intent?): Boolean {
        val id = runCatching { intent?.getLongExtra(EXTRA_OPEN_POST_ID, -1L) ?: -1L }
            .getOrDefault(-1L)
        if (id >= 0) launchViewModel.open(id)
        return id >= 0
    }

    companion object {
        const val EXTRA_OPEN_POST_ID = "open_post_id"
    }
}
