package com.kindred.app.ui.buddy

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kindred.app.data.isoMillis
import com.kindred.app.ui.components.ErrorState
import com.kindred.app.ui.components.LoadingState
import kotlinx.coroutines.delay

/** The Buddy tab: choosing an egg, the nest, or home, depending on how far you two are. */
@Composable
fun BuddyScreen(
    onHatch: () -> Unit, onChat: () -> Unit, onJournal: () -> Unit, onToday: (String) -> Unit, onEvolve: () -> Unit, onSettings: () -> Unit, onStories: () -> Unit,
    vm: BuddyViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsState()
    val today by vm.today.collectAsState()
    val celebrate by vm.celebrate.collectAsState()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    val buddy = state.buddy

    // An egg gets warmer by itself. Look again every minute while it's on screen, and right when it should be ready.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(buddy?.id, buddy?.warmth?.ready) {
        if (buddy == null || buddy.hatched || buddy.warmth?.ready == true) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val left = (isoMillis(vm.state.value.buddy?.warmth?.readyAt) ?: 0L) - System.currentTimeMillis()
                delay(left.coerceIn(3_000, 60_000)); vm.refresh()
            }
        }
    }
    LaunchedEffect(buddy?.id, buddy?.named, state.stale) { if (buddy?.hatched == true && !buddy.named && !state.stale && vm.askForName()) onHatch() }
    LaunchedEffect(buddy?.id, buddy?.hatched, state.stale) { if (buddy?.hatched == true && !state.stale) vm.loadToday() }

    Box(Modifier.fillMaxSize()) {
        when {
            !state.loaded && state.problem != null -> ErrorState(state.problem!!.message ?: "Something went wrong.", offline = true, onRetry = vm::refresh, modifier = Modifier.statusBarsPadding())
            !state.loaded -> LoadingState(label = "Looking for your buddy")
            buddy == null -> EggChoice(vm)
            buddy.hatched -> BuddyHome(buddy, state.stale, today, vm, onChat, onJournal, onToday, onEvolve, onSettings, onStories)
            else -> Nest(buddy, state.stale, vm, onHatch, onStories)
        }
        if (buddy != null) MilestoneCard(celebrate.firstOrNull(), remember(buddy.egg.id) { buddy.egg.colors.palette() }, vm::celebrated)
    }
}
