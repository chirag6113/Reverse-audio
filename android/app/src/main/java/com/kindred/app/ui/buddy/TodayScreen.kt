package com.kindred.app.ui.buddy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kindred.app.data.ApiException
import com.kindred.app.data.Buddy
import com.kindred.app.data.BuddyRepository
import com.kindred.app.data.Gained
import com.kindred.app.data.TodayItem
import com.kindred.app.ui.components.ErrorState
import com.kindred.app.ui.components.Load
import com.kindred.app.ui.components.LoadingState
import com.kindred.app.ui.components.TypingDots
import com.kindred.app.ui.components.load
import com.kindred.app.ui.components.softTop
import com.kindred.app.ui.foli.rememberMotionAllowed
import com.kindred.app.ui.theme.SceneStyle
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch

@HiltViewModel
class TodayViewModel @Inject constructor(private val repo: BuddyRepository, val sounds: BuddySounds, saved: SavedStateHandle) : ViewModel() {
    private val id: String = checkNotNull(saved["id"])
    val state = repo.state
    var item by mutableStateOf<Load<TodayItem>>(Load.Loading)
        private set
    var sending by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    /** Just finished, with what it brought. */
    var gained by mutableStateOf<Gained?>(null)
        private set

    /** What the list called it, so the page has its name from the start. */
    val title = repo.today.value?.items?.find { it.id == id }?.title ?: "Today"

    fun load() { item = Load.Loading; viewModelScope.launch { if (!state.value.loaded) repo.refresh(); item = load { repo.open(id) } } }

    fun finish(answer: String?) {
        if (sending) return
        sending = true; problem = null
        // Leaving the page right away must not lose what was just finished.
        viewModelScope.launch(NonCancellable) {
            try { val r = repo.finish(id, answer); item = Load.Ready(r.item); if (!r.already) gained = r.gained } catch (e: ApiException) { problem = e.message } finally { sending = false }
        }
    }
}

@Composable
fun TodayScreen(onBack: () -> Unit, vm: TodayViewModel = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.load() }
    val state by vm.state.collectAsState()
    val buddy = state.buddy?.takeIf { it.hatched }
    val colors = remember(buddy?.egg?.id) { buddy?.egg?.colors?.palette() }
    val waitingFor = remember(state.buddy?.id) { "${buddy?.name ?: "Your buddy"} is getting it ready" }
    Box(Modifier.fillMaxSize()) {
        // A game that is played now also ends on its own page; one that was over already only gets a look back.
        val game = (vm.item as? Load.Ready)?.data?.takeIf { it.kind == "game" }
        var playedHere by rememberSaveable { mutableStateOf(false) }
        if (game?.done == false) playedHere = true
        val playing = game != null && playedHere
        var floor by remember { mutableFloatStateOf(0.85f) }
        if (colors != null) BuddyBackdrop(colors, horizon = if (playing) floor else 0.34f)
        Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
            val s = vm.item
            BackBar((s as? Load.Ready)?.data?.title ?: vm.title, onBack)
            when {
                s is Load.Failed -> ErrorState(s.message, s.offline, onRetry = vm::load)
                s is Load.Ready && buddy != null && colors != null -> when {
                    playing -> Game(s.data, buddy, colors, vm, onBack) { floor = it }
                    else -> Moment(s.data, buddy, colors, vm, onBack)
                }
                // The first look at a moment can take a few seconds while it is written, so it keeps you company.
                buddy != null && colors != null -> Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    BuddySprite(buddy.egg.id, buddy.stage.number, 200.dp, glow = colors.glow)
                    Text("$waitingFor…", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    TypingDots(waitingFor)
                }
                else -> LoadingState(label = waitingFor)
            }
        }
    }
}

@Composable
private fun Moment(item: TodayItem, buddy: Buddy, colors: BuddyColors, vm: TodayViewModel, onBack: () -> Unit) {
    val puppet = rememberBuddyPuppet()
    val sparks = remember { Sparks() }
    val motion = rememberMotionAllowed()
    LaunchedEffect(item.done, item.id) {
        if (item.done) {
            puppet.speak(item.result.orEmpty()); puppet.smile(4f); puppet.hop(1.1f)
            if (vm.gained != null) { vm.sounds.play(Sound.Twinkle, 0.5f); vm.sounds.call(buddy.egg.id, Call.Giggle, buddy.stage.number); sparks.burst(Offset(0.5f, 0.4f), 26, 1.2f) }
        } else { puppet.speak(item.text); vm.sounds.call(buddy.egg.id, Call.Chirp, buddy.stage.number) }
    }
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().softTop(20.dp) { scroll.value > 0 }.verticalScroll(scroll).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(contentAlignment = Alignment.Center) {
            BuddySprite(buddy.egg.id, buddy.stage.number, 200.dp, puppet = puppet, glow = colors.glow, motion = motion)
            BuddyParticles(colors, sparks, Modifier.heightIn(min = 200.dp).fillMaxWidth().matchParentSize(), drifting = 3)
        }
        when (item.kind) {
            "story" -> {
                Text(item.text, style = SceneStyle.balanced(), textAlign = TextAlign.Center)
                if (item.done) { item.answer?.let { Chosen(it, colors) }; Text(item.result.orEmpty(), style = SceneStyle.balanced(), textAlign = TextAlign.Center) } else {
                    item.question?.let { Text(it, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center) }
                    item.options.forEach { Option(it, enabled = !vm.sending) { vm.finish(it) } }
                }
            }
            "memory" -> {
                item.memory?.let { m ->
                    Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Text(m.title, style = MaterialTheme.typography.titleMedium); Text(m.text, style = MaterialTheme.typography.bodyLarge) }
                    }
                }
                if (item.done) SpeechBubble(item.result.orEmpty(), tail = false) else {
                    Text(item.text, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                    if (!vm.sending) BuddyButton("Remember it together", colors, { vm.finish(null) }, Modifier.fillMaxWidth())
                }
            }
            "game" -> Text("That was fun. Same time tomorrow?", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            else -> {
                Text(item.text, style = MaterialTheme.typography.headlineSmall.balanced(), textAlign = TextAlign.Center)
                if (item.done) { item.answer?.let { Chosen(it, colors) }; SpeechBubble(item.result.orEmpty(), tail = false) } else {
                    item.options.forEach { Option(it, enabled = !vm.sending) { vm.finish(it) } }
                    var own by rememberSaveable { mutableStateOf("") }
                    fun tell() { if (own.isNotBlank() && !vm.sending) vm.finish(own.trim()) }
                    OutlinedTextField(
                        own, { own = it.take(200) }, Modifier.fillMaxWidth(), label = { Text("Or say it your way") }, enabled = !vm.sending, maxLines = 4,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { tell() }),
                    )
                    // The button comes up above the keyboard with the first letter; otherwise nobody knows how to send it.
                    LaunchedEffect(own.isNotBlank(), scroll.maxValue) { if (own.isNotBlank()) scroll.animateScrollTo(scroll.maxValue) }
                    if (own.isNotBlank() && !vm.sending) BuddyButton("Tell ${buddy.name}", colors, ::tell, Modifier.fillMaxWidth())
                }
            }
        }
        if (vm.sending) TypingDots("${buddy.name} is thinking")
        vm.problem?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
        if (item.done) {
            Reward(vm.gained, buddy)
            BuddyButton("Back to ${buddy.name}", colors, onBack, Modifier.fillMaxWidth())
        }
        Box(Modifier.padding(bottom = 16.dp))
    }
}

/** What it brought, in words rather than points on a scoreboard. */
@Composable
internal fun Reward(gained: Gained?, buddy: Buddy) {
    if (gained == null) return
    val text = when {
        gained.xp > 0 && gained.bond > 0 -> "${buddy.name} grew a little, and you two got closer."
        gained.xp > 0 -> "${buddy.name} grew a little."
        gained.bond > 0 -> "You two got a little closer."
        else -> "${buddy.name} has grown as much as it can for today. This one was just for fun."
    }
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}

@Composable
private fun Chosen(text: String, colors: BuddyColors) = Text("“$text”", style = MaterialTheme.typography.titleMedium, color = colors.ink(), textAlign = TextAlign.Center)

@Composable
private fun Option(text: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (enabled) 1f else 0.6f), modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
        Box(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), contentAlignment = Alignment.Center) { Text(text, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center) }
    }
}
