package com.canonreader.app

import android.app.Application
import androidx.work.Configuration
import com.canonreader.app.data.DripSchedule
import com.canonreader.app.data.ReadStore
import com.canonreader.app.data.SavedStore
import com.canonreader.app.data.preferences.ThemePreferences
import com.canonreader.app.feed.CanonFeedProvider
import com.canonreader.app.notifications.NewPostsScheduler
import com.canonreader.app.notifications.NewPostsWorkerFactory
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
class CanonApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: NewPostsWorkerFactory

    @Inject
    lateinit var newPostsScheduler: dagger.Lazy<NewPostsScheduler>

    @Inject
    lateinit var savedStore: dagger.Lazy<SavedStore>

    @Inject
    lateinit var readStore: dagger.Lazy<ReadStore>

    @Inject
    lateinit var dripSchedule: dagger.Lazy<DripSchedule>

    @Inject
    lateinit var themePreferences: dagger.Lazy<ThemePreferences>

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        // Keep the periodic new-posts check aligned with settings.
        newPostsScheduler.get().sync()

        // Keep home-screen widgets and native launcher feeds in sync when state changes.
        appScope.launch {
            merge(
                savedStore.get().entries.drop(1),
                readStore.get().entries.drop(1),
                dripSchedule.get().changes.drop(1),
                themePreferences.get().themeMode.drop(1),
            ).collect {
                CanonPassageWidget.refreshAll(this@CanonApplication)
                CanonFeedWidget.refreshAll(this@CanonApplication)
                CanonFeedProvider.notifyChanged(this@CanonApplication)
            }
        }
    }
}
