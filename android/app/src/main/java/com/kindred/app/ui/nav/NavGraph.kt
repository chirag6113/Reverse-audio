package com.kindred.app.ui.nav

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Egg
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Egg
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.kindred.app.data.BuddyRepository
import com.kindred.app.data.FoliAction
import com.kindred.app.data.FoliStore
import com.kindred.app.data.SessionStore
import com.kindred.app.ui.buddy.BuddyChatScreen
import com.kindred.app.ui.buddy.BuddyScreen
import com.kindred.app.ui.buddy.BuddySettings
import com.kindred.app.ui.buddy.BuddySounds
import com.kindred.app.ui.buddy.BuddyViewModel
import com.kindred.app.ui.buddy.EvolutionScreen
import com.kindred.app.ui.buddy.HatchScreen
import com.kindred.app.ui.buddy.JournalScreen
import com.kindred.app.ui.buddy.LocalBuddySounds
import com.kindred.app.ui.buddy.TodayScreen
import com.kindred.app.ui.components.LoadingState
import com.kindred.app.ui.components.TextUpTo
import com.kindred.app.ui.explore.ExploreScreen
import com.kindred.app.ui.foli.FoliChat
import com.kindred.app.ui.foli.FoliOverlay
import com.kindred.app.ui.foli.FoliViewModel
import com.kindred.app.ui.foli.LocalFoli
import com.kindred.app.ui.home.HomeScreen
import com.kindred.app.ui.library.LibraryScreen
import com.kindred.app.ui.onboarding.OnboardingScreen
import com.kindred.app.ui.play.PlayScreen
import com.kindred.app.ui.profile.CreditsScreen
import com.kindred.app.ui.profile.ProfileScreen
import com.kindred.app.ui.story.StoryScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class RootViewModel @Inject constructor(private val session: SessionStore, private val foli: FoliStore, private val buddy: BuddyRepository, val sounds: BuddySounds) : ViewModel() {
    /** null until the saved session has been read. */
    val signedIn: StateFlow<Boolean?> = session.signedIn.map { it as Boolean? }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun signOut() {
        viewModelScope.launch { foli.clear(); buddy.clear(); session.clear() }
    }
}

private enum class Tab(val route: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    Home("home", "Home", Icons.Outlined.Home, Icons.Rounded.Home),
    Explore("explore", "Explore", Icons.Outlined.Explore, Icons.Rounded.Explore),
    Buddy("buddy", "Buddy", Icons.Outlined.Egg, Icons.Rounded.Egg),
    Library("library", "My stories", Icons.Outlined.AutoStories, Icons.Rounded.AutoStories),
    Profile("profile", "Profile", Icons.Outlined.Person, Icons.Rounded.Person),
}

@Composable
fun KindredApp(openBuddy: Boolean = false, onOpened: () -> Unit = {}, root: RootViewModel = hiltViewModel()) {
    val signedIn by root.signedIn.collectAsState()
    AnimatedContent(
        signedIn, label = "signed in",
        transitionSpec = { if (initialState == null) EnterTransition.None togetherWith ExitTransition.None else fadeIn(tween(260, delayMillis = 120)) togetherWith fadeOut(tween(120)) },
    ) { who ->
        when (who) {
            null -> LoadingState()
            false -> OnboardingScreen(onFinished = {})
            true -> CompositionLocalProvider(LocalBuddySounds provides root.sounds) { MainNav(openBuddy, onOpened, onSignedOut = root::signOut) }
        }
    }
}

@Composable
private fun MainNav(openBuddy: Boolean, onOpened: () -> Unit, onSignedOut: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBar = route == null || Tab.entries.any { it.route == route } // null: the very first moment, before Home
    val foli: FoliViewModel = hiltViewModel()
    val foliShown by foli.shown.collectAsState()

    val openStory: (String) -> Unit = { nav.open("story/$it") }
    val openPlay: (String) -> Unit = { nav.open("play/$it") }
    val openCredits: () -> Unit = { nav.open("credits") }
    val follow: (FoliAction) -> Unit = { a ->
        when (a.type) {
            "open_story" -> openStory(a.id)
            "continue_story" -> openPlay(a.id)
            "explore" -> nav.switchTab(Tab.Explore.route)
            "credits" -> openCredits()
            "profile" -> nav.switchTab(Tab.Profile.route)
            "chat" -> foli.openChat()
            "buddy" -> nav.switchTab(Tab.Buddy.route)
            "tour" -> foli.startTour()
        }
    }
    // A tap on a reminder goes straight to the buddy.
    LaunchedEffect(openBuddy, route != null) { if (openBuddy && route != null) { nav.switchTab(Tab.Buddy.route); onOpened() } }
    // Foli notices each new screen, and the tour can ask for one.
    LaunchedEffect(entry?.id) {
        foli.arrived(route?.substringBefore('/'), entry?.arguments?.getString("storyId"), entry?.arguments?.getString("playthroughId"))
    }
    LaunchedEffect(foli.tourRoute) {
        foli.tourRoute?.let { if (it != nav.currentDestination?.route) nav.switchTab(it); foli.tourArrived() }
    }

    // Any touch counts as company, so Foli only dozes off when the phone is really left alone.
    val company = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) foli.stayAwake()
        }
    }
    CompositionLocalProvider(LocalFoli provides foli.guide) {
    Box(Modifier.fillMaxSize().then(company)) {
    val systemBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val barHeight = TabBarHeight + systemBar
    // Each tab keeps its own room for the bar, so the page you leave doesn't stretch while the bar slides away.
    val tab = Modifier.fillMaxSize().padding(bottom = barHeight)
    var lastTab by remember { mutableStateOf(Tab.Home.route) }
    SideEffect { if (showBar && route != null) lastTab = route }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        NavHost(
            nav, startDestination = Tab.Home.route, Modifier.fillMaxSize(),
            enterTransition = { turnTo(back = false) }, exitTransition = { turnFrom(back = false) },
            popEnterTransition = { turnTo(back = true) }, popExitTransition = { turnFrom(back = true) },
        ) {
            composable(Tab.Home.route) { Box(tab) {
                HomeScreen(onBuddy = { nav.switchTab(Tab.Buddy.route) }, onOpenStory = openStory, onContinue = openPlay, onCredits = openCredits, onSignedOut = onSignedOut)
            } }
            composable(Tab.Explore.route) { Box(tab) { ExploreScreen(onOpenStory = openStory) } }
            composable(Tab.Buddy.route) { Box(tab) {
                BuddyScreen(
                    onHatch = { nav.open("buddy/hatch") }, onChat = { nav.open("buddy/chat") }, onJournal = { nav.open("buddy/journal") },
                    onToday = { nav.open("buddy/today/$it") }, onEvolve = { nav.open("buddy/evolve") }, onSettings = { nav.open("buddy/settings") },
                    onStories = { nav.switchTab(Tab.Library.route) },
                )
            } }
            composable("buddy/hatch") { HatchScreen(hiltViewModel(), onDone = { nav.popBackStack(Tab.Buddy.route, false) }) }
            composable("buddy/evolve") { EvolutionScreen(hiltViewModel(), onDone = { nav.popBackStack(Tab.Buddy.route, false) }) }
            composable("buddy/chat") { BuddyChatScreen(onBack = nav::back) }
            composable("buddy/journal") { JournalScreen(onBack = nav::back, onOpenStory = openStory) }
            composable("buddy/today/{id}") { TodayScreen(onBack = nav::back) }
            composable("buddy/settings") {
                val vm: BuddyViewModel = hiltViewModel()
                val buddy = vm.state.collectAsState().value.buddy
                if (buddy?.hatched == true) BuddySettings(buddy, vm, onBack = nav::back) else LaunchedEffect(Unit) { nav.popBackStack(Tab.Buddy.route, false) }
            }
            composable(Tab.Library.route) { Box(tab) {
                LibraryScreen(onContinue = openPlay, onOpenStory = openStory, onExplore = { nav.switchTab(Tab.Explore.route) })
            } }
            composable(Tab.Profile.route) { Box(tab) {
                ProfileScreen(onCredits = openCredits, onSignedOut = onSignedOut, onTour = { foli.startTour() })
            } }
            composable("story/{storyId}") {
                StoryScreen(
                    onBack = nav::back,
                    onPlay = { id -> nav.navigate("play/$id") { popUpTo("story/{storyId}") { inclusive = false } } },
                    onPremium = openCredits,
                )
            }
            composable("play/{playthroughId}") {
                PlayScreen(onBack = nav::back, onCredits = openCredits, onExplore = { nav.switchTab(Tab.Explore.route) }, onBuddy = { nav.switchTab(Tab.Buddy.route) })
            }
            composable("credits") { CreditsScreen(onBack = nav::back) }
        }
        AnimatedVisibility(
            showBar, Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(260, easing = FastOutSlowInEasing)) { it }, exit = slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { it },
        ) {
            // Five names side by side only have so much room: past a point larger text would run into its neighbour.
            TextUpTo(1.1f) { NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                Tab.entries.forEach { tab ->
                    val selected = (route.takeIf { showBar } ?: lastTab) == tab.route
                    NavigationBarItem(
                        selected = selected,
                        onClick = { nav.switchTab(tab.route) },
                        icon = { Icon(if (selected) tab.selectedIcon else tab.icon, null) },
                        label = { Text(tab.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible) },
                    )
                }
            } }
        }
    }
    // On the buddy's own screens Foli steps back: one little creature at a time.
    if (foliShown == true && (route?.startsWith("buddy") != true || foli.touring)) {
        // It fades from its corner while the chat with the big Foli slides up.
        AnimatedVisibility(!foli.talking, enter = EnterTransition.None, exit = fadeOut(tween(220, delayMillis = 60))) {
            FoliOverlay(foli, bottomBar = if (showBar) barHeight else systemBar, onAction = follow)
        }
        if (foli.talking) FoliChat(foli, onAction = follow)
    }
    }
    }
}

/** Material's own height for the bar. */
private val TabBarHeight = 80.dp

/*
 * Changing pages. The old page is gone before the new one is clearly there, so two pages of text never lie on top of
 * each other: tabs simply change places, a page you open comes in from the right, and going back is the reverse.
 */
private typealias Turn = AnimatedContentTransitionScope<NavBackStackEntry>

private fun Turn.sideBySide() = listOf(initialState, targetState).all { e -> Tab.entries.any { it.route == e.destination.route } }

private fun Turn.turnTo(back: Boolean): EnterTransition {
    if (sideBySide()) return fadeIn(tween(190, delayMillis = 60))
    return slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { if (back) -it / 14 else it / 7 } + fadeIn(tween(210, delayMillis = 60))
}

private fun Turn.turnFrom(back: Boolean): ExitTransition {
    if (sideBySide()) return fadeOut(tween(80))
    return slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { if (back) it / 7 else -it / 14 } + fadeOut(tween(110))
}

/** False while a page is still arriving, so tapping twice doesn't open a page twice, or go back twice into nothing. */
private val NavHostController.settled get() = currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED
private fun NavHostController.open(route: String) { if (settled) navigate(route) { launchSingleTop = true } }
private fun NavHostController.back() { if (settled) popBackStack() }

private fun NavHostController.switchTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}
