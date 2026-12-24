package com.kindred.app.ui.buddy

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kindred.app.data.ApiException
import com.kindred.app.data.BuddyMemory
import com.kindred.app.data.BuddyRepository
import com.kindred.app.data.isoMillis
import com.kindred.app.ui.components.ErrorState
import com.kindred.app.ui.components.Load
import com.kindred.app.ui.components.Loaded
import com.kindred.app.ui.components.LoadingState
import com.kindred.app.ui.components.MessageState
import com.kindred.app.ui.components.TypingDots
import com.kindred.app.ui.components.edgeToEdge
import com.kindred.app.ui.components.load
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltViewModel
class JournalViewModel @Inject constructor(private val repo: BuddyRepository, val sounds: BuddySounds) : ViewModel() {
    val state = repo.state
    var memories by mutableStateOf<Load<List<BuddyMemory>>>(Load.Loading)
        private set
    /** What it says about the memory you showed it. Empty while it's thinking. */
    var showing by mutableStateOf<BuddyMemory?>(null)
    var line by mutableStateOf("")
        private set
    var problem by mutableStateOf<String?>(null)

    init { repo.event("journal_opened") }

    fun load() { viewModelScope.launch { if (!state.value.loaded) repo.refresh(); memories = load { repo.memories() } } }

    private fun edit(block: (List<BuddyMemory>) -> List<BuddyMemory>) { (memories as? Load.Ready)?.let { memories = Load.Ready(block(it.data)) } }

    fun favorite(m: BuddyMemory) {
        edit { l -> l.map { if (it.id == m.id) it.copy(favorite = !m.favorite) else it } }
        viewModelScope.launch {
            try { repo.favorite(m.id, !m.favorite) } catch (e: ApiException) { problem = e.message; edit { l -> l.map { if (it.id == m.id) m else it } } }
        }
    }

    fun forget(m: BuddyMemory) = viewModelScope.launch {
        try { repo.forget(m.id); edit { l -> l.filter { it.id != m.id } } } catch (e: ApiException) { problem = e.message }
    }

    fun show(m: BuddyMemory) {
        if (showing != null && line.isEmpty()) return
        showing = m; line = ""
        viewModelScope.launch { try { line = repo.revisit(m.id).line } catch (e: ApiException) { showing = null; problem = e.message } }
    }
}

private fun iconFor(kind: String): ImageVector = when (kind) {
    "hatched", "named" -> Icons.Rounded.Cake
    "wish" -> Icons.Rounded.Spa
    "evolution" -> Icons.AutoMirrored.Rounded.TrendingUp
    "bond" -> Icons.Rounded.Favorite
    "milestone" -> Icons.Rounded.EmojiEvents
    "story" -> Icons.Rounded.AutoStories
    "fact" -> Icons.Rounded.Lightbulb
    else -> Icons.Rounded.Today
}

private val FILTERS = listOf("all" to "All", "favorite" to "Favourites", "story" to "Stories", "fact" to "About you")

@Composable
fun JournalScreen(onBack: () -> Unit, onOpenStory: (String) -> Unit, vm: JournalViewModel = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.load() }
    val state by vm.state.collectAsState()
    val buddy = state.buddy?.takeIf { it.hatched }
    var filter by rememberSaveable { mutableStateOf("all") }
    var forgetting by remember { mutableStateOf<BuddyMemory?>(null) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()

    Box(Modifier.fillMaxSize()) {
        if (buddy != null) BuddyBackdrop(remember(buddy.egg.id) { buddy.egg.colors.palette() }, light = { 0.2f }, horizon = 0.25f)
        Column(Modifier.fillMaxSize()) {
            BackBar("Our journal", onBack)
            Loaded(vm.memories) { s -> when (s) {
                Load.Loading -> LoadingState(label = "Opening the journal")
                is Load.Failed -> ErrorState(s.message, s.offline, onRetry = vm::load)
                is Load.Ready -> if (buddy == null) MessageState("Nothing here yet", "Your journal starts on the day your egg hatches.") else {
                    val colors = remember(buddy.egg.id) { buddy.egg.colors.palette() }
                    val shown = s.data.filter { filter == "all" || (filter == "favorite" && it.favorite) || it.kind == filter }
                    LazyColumn(state = list, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item(key = "buddy") {
                            val puppet = rememberBuddyPuppet()
                            LaunchedEffect(vm.line) { if (vm.line.isNotEmpty()) { puppet.speak(vm.line); puppet.smile(4f); vm.sounds.call(buddy.egg.id, Call.Chirp, buddy.stage.number) } }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                BuddySprite(buddy.egg.id, buddy.stage.number, 132.dp, puppet = puppet, glow = colors.glow)
                                Surface(Modifier.weight(1f).padding(start = 6.dp), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                    Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                        if (vm.showing != null && vm.line.isEmpty()) TypingDots("${buddy.name} is looking at it")
                                        else Text(vm.line.ifEmpty { if (s.data.size == 1) "Our first page! There will be more." else "${s.data.size} pages, all ours. Show me one?" }, style = MaterialTheme.typography.bodyLarge)
                                    }
                                }
                            }
                        }
                        item(key = "filters") {
                            Row(Modifier.edgeToEdge(20.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FILTERS.forEach { (id, name) -> FilterChip(selected = filter == id, onClick = { filter = id }, label = { Text(name, maxLines = 1) }) }
                            }
                        }
                        vm.problem?.let { p -> item(key = "problem") { Text(p, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) } }
                        if (shown.isEmpty()) item(key = "none") {
                            Text(
                                when (filter) { "favorite" -> "Tap the heart on a page to keep it here."; "story" -> "Read a story together and its best moments land here."; else -> "Tell ${buddy.name} about yourself when you talk. What it remembers shows up here." },
                                Modifier.padding(vertical = 24.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        items(shown, key = { it.id }) { m ->
                            Page(
                                m, colors, buddy.name, Modifier.animateItem(), selected = vm.showing?.id == m.id,
                                onFavorite = { vm.favorite(m) }, onForget = { forgetting = m }, onStory = m.storyId?.let { id -> { onOpenStory(id) } },
                                onShow = { vm.show(m); scope.launch { list.animateScrollToItem(0) } },
                            )
                        }
                    }
                }
            } }
        }
    }
    forgetting?.let { m ->
        AlertDialog(
            onDismissRequest = { forgetting = null }, title = { Text("Forget this?") },
            text = { Text("“${m.title}” will be gone from the journal, and ${buddy?.name ?: "your buddy"} won't remember it any more. This can't be undone.") },
            confirmButton = { TextButton(onClick = { vm.forget(m); forgetting = null }) { Text("Forget it") } }, dismissButton = { TextButton(onClick = { forgetting = null }) { Text("Keep it") } },
        )
    }
}

@Composable
private fun Page(m: BuddyMemory, colors: BuddyColors, name: String, modifier: Modifier, selected: Boolean, onFavorite: () -> Unit, onForget: () -> Unit, onStory: (() -> Unit)?, onShow: () -> Unit) {
    Surface(
        modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
        border = if (selected) androidx.compose.foundation.BorderStroke(1.5.dp, colors.main) else null,
    ) {
        Column(Modifier.padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(iconFor(m.kind), null, Modifier.size(22.dp), tint = colors.ink())
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(m.title, style = MaterialTheme.typography.titleMedium)
                    isoMillis(m.createdAt)?.let { Text(DateFormat.getDateInstance(DateFormat.LONG).format(Date(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                IconButton(onClick = onFavorite) { Icon(if (m.favorite) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder, if (m.favorite) "Remove from favourites" else "Add to favourites", tint = if (m.favorite) colors.main else MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (m.text.isNotBlank()) Text(m.text, Modifier.padding(end = 10.dp, top = 6.dp), style = MaterialTheme.typography.bodyLarge)
            Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onShow, contentPadding = PaddingValues(end = 12.dp)) { Text("Show $name", color = colors.ink()) }
                if (onStory != null) TextButton(onClick = onStory) { Text("Open the story") }
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                if (m.canForget) IconButton(onClick = onForget) { Icon(Icons.Outlined.DeleteOutline, "Forget this memory", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}
