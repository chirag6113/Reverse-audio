package com.kindred.app.ui.explore

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kindred.app.data.Category
import com.kindred.app.data.KindredApi
import com.kindred.app.data.Story
import com.kindred.app.ui.components.ErrorState
import com.kindred.app.ui.components.Load
import com.kindred.app.ui.components.Loaded
import com.kindred.app.ui.components.LoadingState
import com.kindred.app.ui.components.MessageState
import com.kindred.app.ui.components.StoryRow
import com.kindred.app.ui.components.load
import com.kindred.app.ui.foli.FoliEvent
import com.kindred.app.ui.foli.FoliGuide
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@HiltViewModel
class ExploreViewModel @Inject constructor(val api: KindredApi, private val foli: FoliGuide) : ViewModel() {
    var categories by mutableStateOf<List<Category>>(emptyList())
        private set
    var selected by mutableStateOf<String?>(null)
        private set
    var query by mutableStateOf("")
        private set
    var results by mutableStateOf<Load<List<Story>>>(Load.Loading)
        private set
    private var job: Job? = null

    fun start() {
        if (categories.isEmpty()) viewModelScope.launch { (load { api.categories() } as? Load.Ready)?.let { categories = it.data } }
        search(debounce = false)
    }

    fun select(id: String?) {
        selected = id
        search(debounce = false)
    }

    fun type(q: String) {
        query = q.take(60)
        search(debounce = true)
    }

    fun search(debounce: Boolean) {
        job?.cancel()
        job = viewModelScope.launch {
            if (debounce) delay(300)
            if (results !is Load.Ready) results = Load.Loading
            results = load { api.stories(selected, query.trim()) }
            if (query.isNotBlank() && (results as? Load.Ready)?.data?.isEmpty() == true) {
                delay(700) // only once they've stopped typing
                foli.tell(FoliEvent.NothingFound)
            }
        }
    }
}

@Composable
fun ExploreScreen(onOpenStory: (String) -> Unit, vm: ExploreViewModel = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.start() }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text("Explore", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 12.dp))
        OutlinedTextField(
            value = vm.query,
            onValueChange = vm::type,
            placeholder = { Text("Search stories") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = { if (vm.query.isNotEmpty()) IconButton(onClick = { vm.type("") }) { Icon(Icons.Rounded.Close, "Clear search") } },
            singleLine = true,
            shape = CircleShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { FilterChip(selected = vm.selected == null, onClick = { vm.select(null) }, label = { Text("All") }) }
            items(vm.categories, key = { it.id }) { c ->
                FilterChip(selected = vm.selected == c.id, onClick = { vm.select(if (vm.selected == c.id) null else c.id) }, label = { Text(c.name) })
            }
        }
        Loaded(vm.results) { r -> when (r) {
            Load.Loading -> LoadingState()
            is Load.Failed -> ErrorState(r.message, r.offline, onRetry = { vm.search(false) })
            is Load.Ready -> if (r.data.isEmpty()) {
                MessageState("No stories found", "Try a different word or category.", icon = Icons.Outlined.SearchOff)
            } else {
                LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 96.dp)) {
                    items(r.data, key = { it.id }) { s -> StoryRow(s, vm.api.imageUrl(s.cover), onClick = { onOpenStory(s.id) }) }
                }
            }
        } }
    }
}
