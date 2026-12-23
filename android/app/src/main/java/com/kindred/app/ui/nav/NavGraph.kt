package com.kindred.app.ui.nav

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.kindred.app.data.SessionStore
import com.kindred.app.ui.components.LoadingState
import com.kindred.app.ui.explore.ExploreScreen
import com.kindred.app.ui.home.HomeScreen
import com.kindred.app.ui.library.LibraryScreen
import com.kindred.app.ui.onboarding.OnboardingScreen
import com.kindred.app.ui.play.PlayScreen
import com.kindred.app.ui.profile.CreditsScreen
import com.kindred.app.ui.profile.ProfileScreen
import com.kindred.app.ui.story.StoryScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class RootViewModel @Inject constructor(private val session: SessionStore) : ViewModel() {
    /** null until the saved session has been read. */
    val signedIn: StateFlow<Boolean?> = session.signedIn.map { it as Boolean? }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun signOut() {
        viewModelScope.launch { session.clear() }
    }
}

private enum class Tab(val route: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    Home("home", "Home", Icons.Outlined.Home, Icons.Rounded.Home),
    Explore("explore", "Explore", Icons.Outlined.Explore, Icons.Rounded.Explore),
    Library("library", "My stories", Icons.Outlined.AutoStories, Icons.Rounded.AutoStories),
    Profile("profile", "Profile", Icons.Outlined.Person, Icons.Rounded.Person),
}

@Composable
fun KindredApp(root: RootViewModel = hiltViewModel()) {
    val signedIn by root.signedIn.collectAsState()
    when (signedIn) {
        null -> LoadingState()
        false -> OnboardingScreen(onFinished = {})
        true -> MainNav(onSignedOut = root::signOut)
    }
}

@Composable
private fun MainNav(onSignedOut: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBar = Tab.entries.any { it.route == route }

    Scaffold(
        bottomBar = {
            if (showBar) NavigationBar(containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow) {
                Tab.entries.forEach { tab ->
                    val selected = route == tab.route
                    NavigationBarItem(
                        selected = selected,
                        onClick = { nav.switchTab(tab.route) },
                        icon = { Icon(if (selected) tab.selectedIcon else tab.icon, null) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(bottom = if (showBar) pad.calculateBottomPadding() else androidx.compose.ui.unit.Dp(0f))) {
            NavHost(nav, startDestination = Tab.Home.route) {
                val openStory: (String) -> Unit = { nav.navigate("story/$it") }
                val openPlay: (String) -> Unit = { nav.navigate("play/$it") }
                val openCredits: () -> Unit = { nav.navigate("credits") }
                composable(Tab.Home.route) {
                    HomeScreen(onOpenStory = openStory, onContinue = openPlay, onCredits = openCredits, onSignedOut = onSignedOut)
                }
                composable(Tab.Explore.route) { ExploreScreen(onOpenStory = openStory) }
                composable(Tab.Library.route) {
                    LibraryScreen(onContinue = openPlay, onOpenStory = openStory, onExplore = { nav.switchTab(Tab.Explore.route) })
                }
                composable(Tab.Profile.route) { ProfileScreen(onCredits = openCredits, onSignedOut = onSignedOut) }
                composable("story/{storyId}") {
                    StoryScreen(
                        onBack = { nav.popBackStack() },
                        onPlay = { id -> nav.navigate("play/$id") { popUpTo("story/{storyId}") { inclusive = false } } },
                        onPremium = openCredits,
                    )
                }
                composable("play/{playthroughId}") {
                    PlayScreen(onBack = { nav.popBackStack() }, onCredits = openCredits, onExplore = { nav.switchTab(Tab.Explore.route) })
                }
                composable("credits") { CreditsScreen(onBack = { nav.popBackStack() }) }
            }
        }
    }
}

private fun NavHostController.switchTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}
