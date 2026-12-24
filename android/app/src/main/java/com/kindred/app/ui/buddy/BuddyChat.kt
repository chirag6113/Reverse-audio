package com.kindred.app.ui.buddy

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewModelScope
import com.kindred.app.data.ApiException
import com.kindred.app.data.Buddy
import com.kindred.app.data.BuddyMessage
import com.kindred.app.data.BuddyRepository
import com.kindred.app.data.LiveStatus
import com.kindred.app.ui.components.ChatColumn
import com.kindred.app.ui.components.ErrorState
import com.kindred.app.ui.components.Load
import com.kindred.app.ui.components.Loaded
import com.kindred.app.ui.components.LoadingState
import com.kindred.app.ui.components.TypingDots
import com.kindred.app.ui.components.appear
import com.kindred.app.ui.components.load
import com.kindred.app.ui.components.shrinksSoftly
import com.kindred.app.ui.foli.rememberMotionAllowed
import com.kindred.app.ui.foli.rememberPhoneTilt
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltViewModel
class BuddyChatViewModel @Inject constructor(private val repo: BuddyRepository, val sounds: BuddySounds) : ViewModel() {
    val state = repo.state
    val connection = repo.connection
    var messages by mutableStateOf<Load<List<BuddyMessage>>>(Load.Loading)
        private set
    /** What was just said, until the server has it. */
    var pending by mutableStateOf<String?>(null)
        private set
    /** The answer as it's being spoken. */
    var partial by mutableStateOf<String?>(null)
        private set
    /** It couldn't answer: why, and what to send again. */
    var problem by mutableStateOf<String?>(null)
        private set
    var failed by mutableStateOf<String?>(null)
        private set
    var crisis by mutableStateOf<String?>(null)
    /** Talked itself tired for today. */
    var asleep by mutableStateOf(false)
        private set
    var mood by mutableStateOf<Pair<String, Long>?>(null)
        private set

    fun connect() = repo.openChat()
    fun disconnect() = repo.closeChat()

    fun load() { viewModelScope.launch { if (!state.value.loaded) repo.refresh(); val r = load { repo.messages() }; if (pending == null && !(r is Load.Failed && messages is Load.Ready)) messages = r } }

    fun send(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || pending != null) return
        pending = clean; partial = null; problem = null; failed = null
        viewModelScope.launch {
            try {
                val r = repo.talk(clean) { partial = it }
                val before = (messages as? Load.Ready)?.data.orEmpty()
                val id = (before.lastOrNull()?.id ?: 0L)
                messages = Load.Ready(before + BuddyMessage(id + 1, true, clean) + BuddyMessage(id + 2, false, r.reply, r.mood))
                mood = r.mood to id + 2
                asleep = false
            } catch (e: ApiException) {
                when (e.error) {
                    "crisis" -> { crisis = e.message; failed = null }
                    "buddy_sleepy" -> { asleep = true; problem = e.message }
                    "content" -> problem = e.message
                    else -> { problem = e.message; failed = clean }
                }
            } finally { pending = null; partial = null }
        }
    }
}

/** One line of the talk. [text] is null while the buddy is still thinking of it. The numbers are known before the server answers, so a line keeps its place. */
internal data class TalkRow(val key: Long, val mine: Boolean, val text: String?, val problem: Boolean = false)

internal fun talkRows(hello: String?, messages: List<BuddyMessage>, pending: String?, problem: String?, unsent: String? = null): List<TalkRow> = buildList {
    hello?.let { add(TalkRow(HELLO, false, it)) }
    messages.forEach { add(TalkRow(it.id, it.mine, it.text)) }
    val last = messages.lastOrNull()?.id ?: 0L
    if (pending != null) { add(TalkRow(last + 1, true, pending)); add(TalkRow(last + 2, false, null)) }
    else if (unsent != null) add(TalkRow(last + 1, true, unsent)) // what you said stays where it was, above "Try again"
    problem?.let { add(TalkRow(PROBLEM, false, it, problem = true)) }
}

private const val HELLO = -1L
private const val PROBLEM = -2L

private val OPENERS = listOf("What are you thinking about?", "Tell me something funny", "What do you remember about me?", "I had a long day")

@Composable
fun BuddyChatScreen(onBack: () -> Unit, vm: BuddyChatViewModel = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.load() }
    LifecycleStartEffect(Unit) { vm.connect(); onStopOrDispose { vm.disconnect() } }
    val state by vm.state.collectAsState()
    val buddy = state.buddy?.takeIf { it.hatched }
    Loaded(vm.messages) { s -> when (s) {
        Load.Loading -> LoadingState()
        is Load.Failed -> Column { BackBar(buddy?.name ?: "Your buddy", onBack); ErrorState(s.message, s.offline, onRetry = vm::load) }
        is Load.Ready -> if (buddy == null) LaunchedEffect(Unit) { onBack() } else Chat(buddy, s.data, vm, onBack)
    } }
    vm.crisis?.let { msg ->
        AlertDialog(onDismissRequest = { vm.crisis = null }, title = { Text("You're not alone") }, text = { Text(msg) }, confirmButton = { TextButton(onClick = { vm.crisis = null }) { Text("OK") } })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chat(buddy: Buddy, messages: List<BuddyMessage>, vm: BuddyChatViewModel, onBack: () -> Unit) {
    val colors = remember(buddy.egg.id) { buddy.egg.colors.palette() }
    val connection by vm.connection.collectAsState()
    val puppet = rememberBuddyPuppet()
    val sparks = remember { Sparks() }
    val motion = rememberMotionAllowed()
    val tilt = rememberPhoneTilt(motion)
    val c = MaterialTheme.colorScheme
    var draft by rememberSaveable { mutableStateOf("") }
    fun send() { if (draft.isNotBlank() && vm.pending == null) { vm.send(draft); draft = "" } }

    LaunchedEffect(vm.asleep) { puppet.asleep = vm.asleep }
    LaunchedEffect(vm.pending) { if (vm.pending != null) puppet.wiggle(0.4f) } // it perks up when you talk
    LaunchedEffect(Unit) { snapshotFlow { vm.partial }.collect { if (!it.isNullOrEmpty()) puppet.speak(it.takeLast(18)) } }
    LaunchedEffect(vm.mood) {
        val (mood, _) = vm.mood ?: return@LaunchedEffect
        when (mood) {
            "excited" -> { puppet.hop(1.3f); puppet.smile(3f); vm.sounds.call(buddy.egg.id, Call.Giggle, buddy.stage.number) }
            "love" -> { puppet.smile(4f); puppet.wiggle(0.6f); sparks.burst(Offset(0.5f, 0.45f), 16); vm.sounds.call(buddy.egg.id, Call.Giggle, buddy.stage.number, 0.45f) }
            "happy" -> { puppet.smile(2.4f); puppet.hop(0.8f); vm.sounds.call(buddy.egg.id, Call.Chirp, buddy.stage.number) }
            "worried" -> puppet.startle()
            else -> { puppet.wiggle(0.5f); vm.sounds.call(buddy.egg.id, Call.Chirp, buddy.stage.number, 0.4f) }
        }
    }
    // The very first time, it starts: with what it was just saying at home.
    val hello = remember { if (messages.isEmpty()) buddy.statusLine.ifBlank { "Hi!" } else null }
    val rows = remember(messages, vm.pending, vm.problem, vm.failed) { talkRows(hello, messages, vm.pending, vm.problem, vm.failed) }
    val typing = WindowInsets.isImeVisible
    Box(Modifier.fillMaxSize()) {
        BuddyBackdrop(colors, horizon = if (typing) 0.2f else 0.33f)
        Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
            BackBar(buddy.name, onBack) { Presence(vm.asleep, connection) }
            val size by animateDpAsState(if (typing) 92.dp else 200.dp, spring(0.7f, 300f), label = "size")
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                BuddySprite(buddy.egg.id, buddy.stage.number, size, puppet = puppet, tilt = tilt, glow = colors.glow)
                BuddyParticles(colors, sparks, Modifier.size(size * 1.8f, size), drifting = 3)
            }
            ChatColumn(rows, key = { it.key }, follow = vm.pending != null, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) { row ->
                if (row.problem) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(row.text.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
                    vm.failed?.let { again -> TextButton(onClick = { vm.send(again) }) { Text("Try again") } }
                } else Bubble(row.text ?: vm.partial.orEmpty(), row.mine, colors, waiting = "${buddy.name} is thinking")
            }
            if (messages.isEmpty() && vm.pending == null) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(OPENERS) { o -> SuggestionChip(onClick = { vm.send(o) }, label = { Text(o) }) }
            }
            Row(Modifier.shrinksSoftly().padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = if (typing) 10.dp else 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft, onValueChange = { draft = it.take(400) }, placeholder = { Text("Say something…", maxLines = 1, overflow = TextOverflow.Ellipsis) }, maxLines = 4, shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = c.surfaceContainer, focusedContainerColor = c.surfaceContainer, unfocusedBorderColor = c.outlineVariant, focusedBorderColor = colors.main, cursorColor = colors.main),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }), modifier = Modifier.weight(1f),
                )
                FilledIconButton(onClick = ::send, enabled = draft.isNotBlank() && vm.pending == null, modifier = Modifier.size(48.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = colors.main, contentColor = Color(0xFF241019))) {
                    Icon(Icons.AutoMirrored.Rounded.Send, "Send to ${buddy.name}")
                }
            }
            if (!typing) Text("${buddy.name} is an AI and can get things wrong. Chatting is free.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
        }
    }
}

@Composable
private fun Presence(asleep: Boolean, connection: LiveStatus) {
    val text = if (asleep) "Napping" else if (connection == LiveStatus.Reconnecting) "Reconnecting…" else return
    Text(text, Modifier.padding(end = 16.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Bubble(text: String, mine: Boolean, colors: BuddyColors, waiting: String) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Surface(
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = if (mine) 6.dp else 20.dp, bottomStart = if (mine) 20.dp else 6.dp),
            color = if (mine) colors.main else c.surfaceContainerHigh, contentColor = if (mine) Color(0xFF241019) else c.onSurface, modifier = Modifier.widthIn(max = 300.dp),
        ) {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 11.dp)) {
                if (text.isEmpty()) TypingDots(waiting) else Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.appear(!mine))
            }
        }
    }
}
