package com.kindred.app.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kindred.app.data.KindredApi
import com.kindred.app.data.Playthrough
import com.kindred.app.data.Story
import com.kindred.app.ui.components.ErrorState
import com.kindred.app.ui.components.Load
import com.kindred.app.ui.components.Loaded
import com.kindred.app.ui.components.LoadingState
import com.kindred.app.ui.components.MessageState
import com.kindred.app.ui.components.ProgressRow
import com.kindred.app.ui.components.StoryRow
import com.kindred.app.ui.components.TextUpTo
import com.kindred.app.ui.components.load
import com.kindred.app.ui.components.then
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltViewModel
class LibraryViewModel @Inject constructor(val api: KindredApi) : ViewModel() {
    var ongoing by mutableStateOf<Load<List<Playthrough>>>(Load.Loading)
        private set
    var finished by mutableStateOf<Load<List<Playthrough>>>(Load.Loading)
        private set
    var favorites by mutableStateOf<Load<List<Story>>>(Load.Loading)
        private set

    fun load(tab: Int) {
        viewModelScope.launch {
            when (tab) {
                0 -> ongoing = ongoing.then(load { api.myStories("ongoing") })
                1 -> finished = finished.then(load { api.myStories("completed") })
                else -> favorites = favorites.then(load { api.favorites() })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(onContinue: (String) -> Unit, onOpenStory: (String) -> Unit, onExplore: () -> Unit, vm: LibraryViewModel = hiltViewModel()) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(tab) { vm.load(tab) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text("My stories", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 8.dp))
        PrimaryTabRow(selectedTabIndex = tab) {
            listOf("In progress", "Finished", "Favourites").forEachIndexed { i, label ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { TextUpTo(1.1f) { Text(label, maxLines = 1, softWrap = false) } })
            }
        }
        when (tab) {
            0 -> Progress(vm.ongoing, vm, onContinue, empty = { MessageState("No stories in progress", "Pick a story and make your first choice — it'll wait for you here.", icon = Icons.Outlined.AutoStories, action = "Explore stories", onAction = onExplore) }, retry = { vm.load(0) })
            1 -> Progress(vm.finished, vm, onContinue, empty = { MessageState("Nothing finished yet", "Stories you reach the end of are kept here.", icon = Icons.Outlined.TaskAlt) }, retry = { vm.load(1) })
            else -> Loaded(vm.favorites) { f -> when (f) {
                Load.Loading -> LoadingState()
                is Load.Failed -> ErrorState(f.message, f.offline, onRetry = { vm.load(2) })
                is Load.Ready -> if (f.data.isEmpty()) {
                    MessageState("No favourites yet", "Tap the heart on a story to save it here.", icon = Icons.Outlined.FavoriteBorder, action = "Explore stories", onAction = onExplore)
                } else LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 96.dp)) {
                    items(f.data, key = { it.id }) { s -> StoryRow(s, vm.api.imageUrl(s.cover), onClick = { onOpenStory(s.id) }) }
                }
            } }
        }
    }
}

@Composable
private fun Progress(
    state: Load<List<Playthrough>>,
    vm: LibraryViewModel,
    onOpen: (String) -> Unit,
    empty: @Composable () -> Unit,
    retry: () -> Unit,
) {
    Loaded(state) { s -> when (s) {
        Load.Loading -> LoadingState()
        is Load.Failed -> ErrorState(s.message, s.offline, onRetry = retry)
        is Load.Ready -> if (s.data.isEmpty()) empty() else LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(s.data, key = { it.id }) { p -> ProgressRow(p, vm.api.imageUrl(p.characterImage), onClick = { onOpen(p.id) }) }
        }
    } }
}
