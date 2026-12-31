package com.canonreader.app

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.work.WorkManager
import com.canonreader.app.data.BookStore
import com.canonreader.app.data.MixRepository
import com.canonreader.app.data.ReadStore
import com.canonreader.app.data.SavedStore
import com.canonreader.app.data.preferences.ThemePreferences
import com.canonreader.app.feed.CanonFeedProvider
import com.canonreader.app.widget.CanonFeedWidget
import com.canonreader.app.widget.CanonPassageWidget
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class CanonApplication : Application() {

    @Inject
    lateinit var savedStore: dagger.Lazy<SavedStore>

    @Inject
    lateinit var readStore: dagger.Lazy<ReadStore>

    @Inject
    lateinit var bookStore: dagger.Lazy<BookStore>

    @Inject
    lateinit var mix: dagger.Lazy<MixRepository>

    @Inject
    lateinit var themePreferences: dagger.Lazy<ThemePreferences>

    @Inject lateinit var bookFolder: dagger.Lazy<com.canonreader.app.data.BookFolder>

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        bookFolder.get().refresh()
        // Versions up to 0.4 checked for new posts in the background.
        appScope.launch { runCatching { WorkManager.getInstance(this@CanonApplication).cancelUniqueWork("new-posts-periodic") } }

        val dayChange = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = mix.get().dayChanged()
        }
        val filter = IntentFilter(Intent.ACTION_DATE_CHANGED).apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(this, dayChange, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        // Keep home-screen widgets and native launcher feeds in sync when state changes.
        appScope.launch {
            merge(
                savedStore.get().entries.drop(1),
                readStore.get().entries.drop(1),
                bookStore.get().shelf.drop(1),
                mix.get().changes.drop(1),
                themePreferences.get().themeMode.drop(1),
            ).collect {
                CanonPassageWidget.refreshAll(this@CanonApplication)
                CanonFeedWidget.refreshAll(this@CanonApplication)
                CanonFeedProvider.notifyChanged(this@CanonApplication)
            }
        }
    }
}
