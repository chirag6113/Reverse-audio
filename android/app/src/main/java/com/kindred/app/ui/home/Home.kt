package com.kindred.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kindred.app.data.BuddyRepository
import com.kindred.app.data.Home
import com.kindred.app.data.KindredApi
import com.kindred.app.data.Story
import com.kindred.app.ui.buddy.BuddyCard
import com.kindred.app.ui.components.Art
import com.kindred.app.ui.components.CreditPill
import com.kindred.app.ui.components.ErrorState
import com.kindred.app.ui.components.Load
import com.kindred.app.ui.components.Loaded
import com.kindred.app.ui.components.LoadingState
import com.kindred.app.ui.components.ProgressRow
import com.kindred.app.ui.components.SectionHeader
import com.kindred.app.ui.components.StoryCover
import com.kindred.app.ui.components.load
import com.kindred.app.ui.components.scrim
import com.kindred.app.ui.components.softTop
import com.kindred.app.ui.components.then
import com.kindred.app.ui.components.underClock
import com.kindred.app.ui.foli.FoliEvent
import com.kindred.app.ui.foli.FoliGuide
import com.kindred.app.ui.foli.foliKeepsClear
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Calendar
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltViewModel
class HomeViewModel @Inject constructor(val api: KindredApi, private val foli: FoliGuide, private val buddies: BuddyRepository) : ViewModel() {
    var state by mutableStateOf<Load<Home>>(Load.Loading)
        private set
    var refreshing by mutableStateOf(false)
        private set

    val buddy = buddies.state

    fun load(pull: Boolean = false) {
        viewModelScope.launch { buddies.refresh() }
        if (pull) refreshing = true else if (state !is Load.Ready) state = Load.Loading
        viewModelScope.launch {
            val r = load { api.home() }
            state = state.then(r)
            refreshing = false
            if (pull && r is Load.Ready) foli.tell(FoliEvent.Refreshed)
        }
    }
}

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    else -> "Good evening"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onBuddy: () -> Unit,
    onOpenStory: (String) -> Unit,
    onContinue: (String) -> Unit,
    onCredits: () -> Unit,
    onSignedOut: () -> Unit,
    vm: HomeViewModel = hiltViewModel(),
) {
    LaunchedEffect(Unit) { vm.load() }
    Loaded(vm.state) { s -> when (s) {
        Load.Loading -> LoadingState()
        is Load.Failed -> {
            if (s.signedOut) LaunchedEffect(Unit) { onSignedOut() }
            ErrorState(s.message, s.offline, onRetry = { vm.load() })
        }
        is Load.Ready -> PullToRefreshBox(isRefreshing = vm.refreshing, onRefresh = { vm.load(pull = true) }, modifier = Modifier.fillMaxSize()) {
            val home = s.data
            val img = vm.api::imageUrl
            val list = rememberLazyListState()
            LazyColumn(Modifier.fillMaxSize().softTop(underClock()) { list.canScrollBackward }, list, contentPadding = PaddingValues(bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
                item {
                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 16.dp, top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(greeting(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(home.firstName, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        CreditPill(home.credits, onCredits)
                    }
                }
                home.forYou.firstOrNull()?.let { hero -> item { Hero(hero, img(hero.cover), onClick = { onOpenStory(hero.id) }) } }
                item(key = "buddy") {
                    val b by vm.buddy.collectAsState()
                    if (b.loaded) BuddyCard(b, onBuddy, Modifier.padding(horizontal = 20.dp).foliKeepsClear())
                }
                if (home.continueStories.isNotEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            SectionHeader("Continue your stories")
                            home.continueStories.take(3).forEach { p ->
                                ProgressRow(p, img(p.characterImage), onClick = { onContinue(p.id) }, modifier = Modifier.padding(horizontal = 20.dp))
                            }
                        }
                    }
                }
                item { Shelf("For you", "Picked from what you like", home.forYou.drop(1), img, onOpenStory) }
                item { Shelf("Trending this week", null, home.trending, img, onOpenStory) }
                item { Shelf("New stories", null, home.newStories, img, onOpenStory) }
            }
        }
    } }
}

@Composable
private fun Hero(story: Story, imageUrl: String?, onClick: () -> Unit) {
    Box(
        Modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .widthIn(max = 640.dp)
            .aspectRatio(1.05f)
            .clip(RoundedCornerShape(28.dp))
            .clickable(onClickLabel = "Open ${story.title}", onClick = onClick),
    ) {
        Art(imageUrl, null, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(scrim()))
        Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
            Text(story.category.name.uppercase(), style = MaterialTheme.typography.labelMedium, color = Color(0xFFF0C46E))
            Spacer(Modifier.height(4.dp))
            Text(story.title, style = MaterialTheme.typography.headlineSmall, color = Color.White)
            Spacer(Modifier.height(6.dp))
            Text(story.tagline, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))
            Button(onClick = onClick, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF2A1420))) {
                Text("Read the story")
            }
        }
    }
}

@Composable
private fun Shelf(title: String, subtitle: String?, stories: List<Story>, img: (String) -> String?, onOpen: (String) -> Unit) {
    if (stories.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(title, subtitle = subtitle)
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(stories, key = { it.id }) { s -> StoryCover(s, img(s.cover), onClick = { onOpen(s.id) }) }
        }
    }
}
