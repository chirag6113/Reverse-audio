package com.kindred.app.ui.story

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kindred.app.data.ApiException
import com.kindred.app.data.KindredApi
import com.kindred.app.data.Role as StoryRole
import com.kindred.app.data.StoryDetails
import com.kindred.app.ui.components.Art
import com.kindred.app.ui.components.ErrorState
import com.kindred.app.ui.components.Load
import com.kindred.app.ui.components.Loaded
import com.kindred.app.ui.components.LoadingState
import com.kindred.app.ui.components.Tag
import com.kindred.app.ui.components.WhiteStatusIcons
import com.kindred.app.ui.components.load
import com.kindred.app.ui.components.scrim
import com.kindred.app.ui.components.softTop
import com.kindred.app.ui.components.then
import com.kindred.app.ui.components.underClock
import com.kindred.app.ui.foli.FoliEvent
import com.kindred.app.ui.foli.FoliGuide
import com.kindred.app.ui.foli.foliSeat
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltViewModel
class StoryViewModel @Inject constructor(val api: KindredApi, private val foli: FoliGuide, saved: SavedStateHandle) : ViewModel() {
    val storyId: String = checkNotNull(saved["storyId"])
    var state by mutableStateOf<Load<StoryDetails>>(api.seenStory(storyId)?.let { Load.Ready(StoryDetails(it)) } ?: Load.Loading)
        private set
    /** False while only the card from the list is known: the page is there, but not yet what you can do with it. */
    var complete by mutableStateOf(false)
        private set
    var profileName by mutableStateOf("")
        private set
    var starting by mutableStateOf(false)
        private set
    var startError by mutableStateOf<String?>(null)
        private set

    fun load() {
        viewModelScope.launch {
            val r = load { api.story(storyId) }
            state = if (complete) state.then(r) else r
            if (r is Load.Ready) complete = true
            if (profileName.isEmpty()) runCatching { profileName = api.me().firstName }
        }
    }

    fun toggleFavorite() {
        val s = (state as? Load.Ready)?.data?.takeIf { complete } ?: return
        val on = !s.story.favorite
        state = Load.Ready(s.copy(story = s.story.copy(favorite = on)))
        viewModelScope.launch {
            try {
                api.setFavorite(storyId, on)
                foli.tell(if (on) FoliEvent.Hearted(s.story.title) else FoliEvent.Unhearted)
            } catch (e: ApiException) {
                state = Load.Ready(s) // put it back if the server refused
            }
        }
    }

    fun start(roleId: String, playerName: String, restart: Boolean, onStarted: (String) -> Unit) {
        if (starting) return
        starting = true
        startError = null
        viewModelScope.launch {
            try {
                val session = api.startStory(storyId, roleId, playerName.trim(), restart)
                onStarted(session.playthrough.id)
                foli.tell(FoliEvent.StoryStarted(session.playthrough.characterName))
            } catch (e: ApiException) {
                startError = e.message
            } finally {
                starting = false
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoryScreen(
    onBack: () -> Unit,
    onPlay: (String) -> Unit,
    onPremium: () -> Unit,
    vm: StoryViewModel = hiltViewModel(),
) {
    LaunchedEffect(Unit) { vm.load() }
    var showRoles by rememberSaveable { mutableStateOf(false) }
    var restart by rememberSaveable { mutableStateOf(false) }
    var confirmRestart by remember { mutableStateOf(false) }

    Loaded(vm.state) { s -> when (s) {
        Load.Loading -> LoadingState()
        is Load.Failed -> Column(Modifier.statusBarsPadding()) {
            TopBack(onBack)
            ErrorState(s.message, s.offline, onRetry = vm::load)
        }
        is Load.Ready -> {
            val d = s.data
            val story = d.story
            val ongoing = d.progress?.takeIf { !it.completed }
            val scroll = rememberScrollState()
            var cover by remember { mutableIntStateOf(Int.MAX_VALUE) }
            val clock = with(LocalDensity.current) { underClock().roundToPx() }
            val underPicture by remember(clock) { derivedStateOf { scroll.value < cover - clock } }
            WhiteStatusIcons(underPicture)
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().softTop(underClock()) { !underPicture }.verticalScroll(scroll)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(0.9f).onSizeChanged { cover = it.height }) {
                        Art(vm.api.imageUrl(story.cover), null, Modifier.fillMaxSize())
                        Box(Modifier.fillMaxSize().background(scrim()))
                        Box(Modifier.fillMaxWidth().height(96.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent))))
                        Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Tag(story.category.name)
                                if (story.mature) Tag("18+")
                                if (story.premium) Tag("Premium")
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(story.title, style = MaterialTheme.typography.headlineLarge, color = Color.White)
                            Text(story.tagline, style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.85f))
                        }
                    }
                    Column(Modifier.padding(20.dp).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        Text(story.intro, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${story.chapters} chapters" + (if (story.roles.size > 1) " · ${story.roles.size} ways to play" else if (story.roles.size == 1) " · 1 role" else "") +
                                if (story.plays > 0) " · ${story.plays} reader${if (story.plays == 1) "" else "s"}" else "",
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (story.roles.isNotEmpty()) Text("Characters", style = MaterialTheme.typography.titleLarge)
                        story.roles.distinctBy { it.characterName }.forEach { r ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Art(vm.api.imageUrl(r.characterImage), null, Modifier.size(64.dp).clip(CircleShape))
                                Column(Modifier.padding(start = 14.dp)) {
                                    Text(r.characterName, style = MaterialTheme.typography.titleMedium)
                                    Text(r.characterBio, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        Spacer(Modifier.height(190.dp)) // room for the bottom buttons, with Foli sitting on them
                    }
                }
                Row(Modifier.statusBarsPadding().fillMaxWidth().padding(8.dp)) {
                    FilledTonalIconButton(onClick = onBack, colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Color.Black.copy(alpha = 0.4f), contentColor = Color.White)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                    }
                    Spacer(Modifier.weight(1f))
                    FilledTonalIconButton(onClick = vm::toggleFavorite, colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Color.Black.copy(alpha = 0.4f), contentColor = Color.White)) {
                        Icon(if (story.favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (story.favorite) "Remove from favourites" else "Add to favourites")
                    }
                }
                AnimatedVisibility(
                    vm.complete, Modifier.align(Alignment.BottomCenter), exit = ExitTransition.None,
                    enter = slideInVertically(tween(260, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(200)),
                ) { Column(
                    Modifier.foliSeat().fillMaxWidth().background(MaterialTheme.colorScheme.background)
                        .navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when {
                        d.locked -> Button(onClick = onPremium, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                            Icon(Icons.Rounded.Lock, null); Spacer(Modifier.width(8.dp)); Text("Unlock with Premium")
                        }
                        ongoing != null -> {
                            Button(onClick = { onPlay(ongoing.id) }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                                Text("Continue · Chapter ${ongoing.stage} of ${ongoing.chapters}")
                            }
                            TextButton(onClick = { confirmRestart = true }, modifier = Modifier.fillMaxWidth()) { Text("Start over") }
                        }
                        else -> Button(onClick = { restart = false; showRoles = true }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                            Text(if (d.progress?.completed == true) "Read again" else "Start story")
                        }
                    }
                } }
            }

            if (confirmRestart) {
                AlertDialog(
                    onDismissRequest = { confirmRestart = false },
                    title = { Text("Start over?") },
                    text = { Text("Your current progress in this story will be deleted. This can't be undone.") },
                    confirmButton = { TextButton(onClick = { confirmRestart = false; restart = true; showRoles = true }) { Text("Start over") } },
                    dismissButton = { TextButton(onClick = { confirmRestart = false }) { Text("Keep my progress") } },
                )
            }

            if (showRoles) {
                RoleSheet(
                    roles = story.roles,
                    defaultName = vm.profileName,
                    imageUrl = vm.api::imageUrl,
                    starting = vm.starting,
                    error = vm.startError,
                    onDismiss = { showRoles = false },
                    onStart = { role, name -> vm.start(role.id, name, restart) { id -> showRoles = false; onPlay(id) } },
                )
            }
        }
    } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoleSheet(
    roles: List<StoryRole>,
    defaultName: String,
    imageUrl: (String) -> String?,
    starting: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onStart: (StoryRole, String) -> Unit,
) {
    var chosen by rememberSaveable { mutableStateOf(roles.firstOrNull()?.id) }
    var name by rememberSaveable(defaultName) { mutableStateOf(defaultName) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).imePadding().verticalScroll(rememberScrollState())) {
            Text("Who are you in this story?", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(16.dp))
            roles.forEach { r ->
                val selected = chosen == r.id
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .border(2.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
                        .clickable(role = Role.RadioButton, onClick = { chosen = r.id })
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Art(imageUrl(r.characterImage), null, Modifier.size(52.dp).clip(CircleShape))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(r.label, style = MaterialTheme.typography.titleMedium)
                        Text("You: ${r.playerRole}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    RadioButton(selected = selected, onClick = null)
                }
            }
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(30) },
                label = { Text("Your name in this story") },
                supportingText = { Text("Characters will call you this. Your profile name stays the same.") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            )
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(16.dp))
            val role = roles.firstOrNull { it.id == chosen }
            Button(
                onClick = { if (role != null) onStart(role, name) },
                enabled = role != null && name.isNotBlank() && !starting,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                if (starting) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else Text("Begin · free")
            }
        }
    }
}

@Composable
private fun TopBack(onBack: () -> Unit) {
    OutlinedButton(onClick = onBack, modifier = Modifier.padding(12.dp)) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null); Spacer(Modifier.width(6.dp)); Text("Back")
    }
}
