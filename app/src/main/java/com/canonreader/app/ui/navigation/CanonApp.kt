package com.canonreader.app.ui.navigation

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.canonreader.app.ui.about.AboutScreen
import com.canonreader.app.ui.author.AuthorScreen
import com.canonreader.app.ui.calendar.CalendarScreen
import com.canonreader.app.ui.explore.ExploreScreen
import com.canonreader.app.ui.feed.FeedScreen
import com.canonreader.app.ui.picks.PickScreen
import com.canonreader.app.ui.post.PostDetailScreen
import com.canonreader.app.ui.postlist.ListKind
import com.canonreader.app.ui.postlist.PostListScreen
import com.canonreader.app.ui.saved.SavedScreen
import com.canonreader.app.ui.settings.SettingsScreen
import kotlinx.coroutines.launch

object Routes {
    const val HOME = "home"
    const val FEED = "feed"
    const val EXPLORE = "explore"
    const val SAVED = "saved"
    const val CALENDAR = "calendar"
    const val POST = "post/{id}"
    const val PICK = "pick/{id}"
    const val AUTHOR = "author/{authorId}"
    const val POSTS = "posts?kind={kind}&arg={arg}&title={title}"
    const val ABOUT = "about"
    const val SETTINGS = "settings"
    fun post(id: Long) = "post/$id"
    fun pick(id: Long) = "pick/$id"
    fun author(id: String) = "author/${Uri.encode(id)}"
    fun posts(kind: String, arg: String, title: String) =
        "posts?kind=${Uri.encode(kind)}&arg=${Uri.encode(arg)}&title=${Uri.encode(title)}"
}

private data class BottomTab(val route: String, val label: String, val icon: ImageVector)

private val bottomTabs = listOf(
    BottomTab(Routes.FEED, "Feed", Icons.Filled.Home),
    BottomTab(Routes.EXPLORE, "Explore", Icons.Filled.Search),
    BottomTab(Routes.SAVED, "Saved", Icons.Filled.Bookmarks),
    BottomTab(Routes.CALENDAR, "Calendar", Icons.Filled.CalendarMonth),
)

/**
 * [startRoute] is the passage the app was opened to show, or null for the front page.
 * Leaving a start route calls [onExit]: there is nothing of ours to go back to.
 */
@Composable
fun CanonApp(startRoute: String?, onExit: () -> Unit) {
    val navController = rememberNavController()
    val onBack: () -> Unit = {
        // Ignores a second tap while the first is still animating.
        if (navController.currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED) {
            if (navController.previousBackStackEntry == null) onExit() else navController.popBackStack()
        }
    }

    // Android would only move a finished passage to the background, and the app icon would
    // then keep coming back to it. The NavHost's own handler runs first while it has a stack.
    BackHandler(enabled = startRoute != null, onBack = onExit)

    // Reading on takes the place of what was just read, so Back still leaves in one step.
    val readOn: (String) -> Unit = { route ->
        val current = navController.currentDestination?.id
        navController.navigate(route) { if (current != null) popUpTo(current) { inclusive = true } }
    }

    val openPost: (Long) -> Unit = { id -> navController.navigate(Routes.post(id)) }
    val openPick: (Long) -> Unit = { id -> navController.navigate(Routes.pick(id)) }
    val openAuthor: (String) -> Unit = { id -> navController.navigate(Routes.author(id)) }
    val openWork: (String, String) -> Unit = { workId, title ->
        navController.navigate(Routes.posts(ListKind.WORK, workId, title))
    }
    val openSettings: () -> Unit = { navController.navigate(Routes.SETTINGS) }
    val openAbout: () -> Unit = { navController.navigate(Routes.ABOUT) }
    val openSaved: () -> Unit = { navController.navigate(Routes.SAVED) }

    NavHost(navController = navController, startDestination = startRoute ?: Routes.HOME) {
        composable(Routes.HOME) {
            HomeTabs(
                onOpenPick = openPick,
                onOpenPost = openPost,
                onOpenAuthor = openAuthor,
                onSearch = { query ->
                    navController.navigate(Routes.posts(ListKind.SEARCH, query, "“$query”"))
                },
                onOpenSaved = openSaved,
                onOpenSettings = openSettings,
                onOpenAbout = openAbout,
            )
        }
        composable(Routes.SAVED) {
            SavedScreen(
                onBack = onBack,
                onOpenPost = openPost,
                onOpenSettings = openSettings,
                onOpenAbout = openAbout,
            )
        }
        composable(Routes.ABOUT) {
            AboutScreen(onBack = onBack)
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(onBack = onBack)
        }
        composable(
            route = Routes.AUTHOR,
            arguments = listOf(navArgument("authorId") { type = NavType.StringType }),
        ) {
            AuthorScreen(
                onBack = onBack,
                onOpenWork = openWork,
                onOpenSettings = openSettings,
                onOpenAbout = openAbout,
            )
        }
        composable(
            route = Routes.POSTS,
            arguments = listOf(
                navArgument("kind") { type = NavType.StringType },
                navArgument("arg") { type = NavType.StringType },
                navArgument("title") { type = NavType.StringType },
            ),
        ) {
            PostListScreen(
                onBack = onBack,
                onOpenPost = openPost,
                onOpenSettings = openSettings,
                onOpenAbout = openAbout,
            )
        }
        composable(
            route = Routes.PICK,
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) {
            PickScreen(
                onBack = onBack,
                onOpenPost = openPost,
                onOpenPick = { readOn(Routes.pick(it)) },
            )
        }
        composable(
            route = Routes.POST,
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) {
            PostDetailScreen(
                onBack = onBack,
                onOpenPost = { readOn(Routes.post(it)) },
                onOpenWork = openWork,
                onOpenAuthor = openAuthor,
                onOpenSettings = openSettings,
                onOpenAbout = openAbout,
            )
        }
    }
}

/**
 * Bottom navigation is tap-driven so inner surfaces can own horizontal swipes
 * without gesture conflict.
 */
@Composable
private fun HomeTabs(
    onOpenPick: (Long) -> Unit,
    onOpenPost: (Long) -> Unit,
    onOpenAuthor: (String) -> Unit,
    onSearch: (String) -> Unit,
    onOpenSaved: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { bottomTabs.size })
    val scope = rememberCoroutineScope()
    var barVisible by remember { mutableStateOf(true) }

    LaunchedEffect(pagerState.currentPage) { barVisible = true }

    val hideOnScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -SCROLL_REVEAL_THRESHOLD) barVisible = false
                else if (available.y > SCROLL_REVEAL_THRESHOLD) barVisible = true
                return Offset.Zero
            }
        }
    }

    val savedTabIndex = remember { bottomTabs.indexOfFirst { it.route == Routes.SAVED } }
    val showSavedTab: () -> Unit = { scope.launch { pagerState.animateScrollToPage(savedTabIndex) } }

    Scaffold(
        contentWindowInsets = WindowInsets(0.dp),
        bottomBar = {
            AnimatedVisibility(
                visible = barVisible,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                NavigationBar {
                    bottomTabs.forEachIndexed { index, tab ->
                        NavigationBarItem(
                            selected = pagerState.currentPage == index,
                            onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = null,
                            alwaysShowLabel = false,
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = false,
            modifier = Modifier
                .padding(innerPadding)
                .nestedScroll(hideOnScroll),
        ) { page ->
            when (bottomTabs[page].route) {
                Routes.FEED -> FeedScreen(
                    onOpenPost = onOpenPost,
                    onOpenLibrary = { scope.launch { pagerState.animateScrollToPage(1) } },
                    onOpenSaved = showSavedTab,
                    onOpenSettings = onOpenSettings,
                    onOpenAbout = onOpenAbout,
                )
                Routes.EXPLORE -> ExploreScreen(
                    onSearch = onSearch,
                    onOpenAuthor = onOpenAuthor,
                    onOpenPick = onOpenPick,
                    onOpenSaved = showSavedTab,
                    onOpenSettings = onOpenSettings,
                    onOpenAbout = onOpenAbout,
                )
                Routes.SAVED -> SavedScreen(
                    onBack = {},
                    onOpenPost = onOpenPost,
                    onOpenSettings = onOpenSettings,
                    onOpenAbout = onOpenAbout,
                    showBack = false,
                )
                Routes.CALENDAR -> CalendarScreen(
                    onOpenPost = onOpenPost,
                    onOpenSaved = showSavedTab,
                    onOpenSettings = onOpenSettings,
                    onOpenAbout = onOpenAbout,
                )
            }
        }
    }
}

private const val SCROLL_REVEAL_THRESHOLD = 1f
