package com.kindred.app.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Cake
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kindred.app.data.ApiException
import com.kindred.app.data.KindredApi
import com.kindred.app.data.OnboardingRequest
import com.kindred.app.data.SessionStore
import com.kindred.app.ui.components.Art
import com.kindred.app.ui.components.softBottom
import com.kindred.app.ui.foli.FoliLook
import com.kindred.app.ui.foli.FoliSprite
import com.kindred.app.ui.foli.rememberMotionAllowed
import com.kindred.app.ui.foli.rememberPhoneTilt
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch

/** Genre ids match the backend's category ids (backend/lib/seed.mjs). */
val GENRES = listOf(
    "royal-romance" to "Royal Romance", "college-romance" to "College Romance", "workplace-romance" to "Workplace Romance",
    "friendship" to "Friendship", "fantasy" to "Fantasy", "mystery" to "Mystery", "drama" to "Drama",
    "lgbtq-romance" to "LGBTQ+ Romance", "mature-romance" to "Mature Romance",
)
val CHARACTER_TYPES = listOf("Royalty", "Rivals", "Detectives", "Best friends", "Mysterious strangers", "AI companions", "Coworkers", "Adventurers")
val GENDERS = listOf("Woman", "Man", "Non-binary", "Prefer not to say")

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val api: KindredApi,
    private val session: SessionStore,
) : ViewModel() {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun submit(req: OnboardingRequest, onDone: () -> Unit) {
        if (busy) return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                val (token, _) = api.onboard(req)
                session.save(token)
                onDone()
            } catch (e: ApiException) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }

    fun portrait(name: String) = api.imageUrl("/media/characters/$name.jpg")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(onFinished: () -> Unit, vm: OnboardingViewModel = hiltViewModel()) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var firstName by rememberSaveable { mutableStateOf("") }
    var lastName by rememberSaveable { mutableStateOf("") }
    var gender by rememberSaveable { mutableStateOf("") }
    var birthMillis by rememberSaveable { mutableStateOf<Long?>(null) }
    var genres by rememberSaveable { mutableStateOf(listOf<String>()) }
    var characters by rememberSaveable { mutableStateOf(listOf<String>()) }
    var showPicker by remember { mutableStateOf(false) }

    BackHandler(enabled = step > 0) { step-- }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        if (step > 0) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { step-- }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                val along by animateFloatAsState(step / 3f, tween(360, easing = FastOutSlowInEasing), label = "onboarding-progress")
                LinearProgressIndicator(
                    progress = { along },
                    modifier = Modifier.weight(1f).padding(end = 20.dp).height(6.dp).clip(CircleShape),
                    drawStopIndicator = {},
                )
            }
        }
        AnimatedContent(
            targetState = step,
            transitionSpec = { fadeIn(tween(220, delayMillis = 100)) togetherWith fadeOut(tween(100)) }, // one after the other: two pages of text never overlap
            label = "onboarding-step",
            modifier = Modifier.weight(1f),
        ) { s ->
            when (s) {
                0 -> Welcome(vm, onStart = { step = 1 })
                1 -> StepPage(
                    title = "What should characters call you?",
                    body = "Stories use your first name. You can pick a different name for each story later.",
                    next = "Continue", nextEnabled = firstName.isNotBlank(), onNext = { step = 2 },
                    foli = if (firstName.isBlank()) FoliLook.Curious to "I'm Foli. What's your name?" else FoliLook.Laugh to "Nice to meet you, ${firstName.trim()}!",
                ) {
                    OutlinedTextField(
                        value = firstName, onValueChange = { firstName = it.take(40) }, label = { Text("First name") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = lastName, onValueChange = { lastName = it.take(40) }, label = { Text("Last name (optional)") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    )
                    Spacer(Modifier.height(20.dp))
                    Text("Gender (optional)", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { // the chips bring their own room above and below
                        GENDERS.forEach { g ->
                            FilterChip(selected = gender == g, onClick = { gender = if (gender == g) "" else g }, label = { Text(g) })
                        }
                    }
                }
                2 -> StepPage(
                    title = "When's your birthday?",
                    body = "We use it to show stories that are right for your age. It's never shown to anyone.",
                    next = "Continue", nextEnabled = birthMillis != null, onNext = { step = 3 },
                    foli = if (birthMillis == null) FoliLook.Happy to "It stays between us, I promise." else FoliLook.Love to "Thank you! I'll remember it.",
                ) {
                    OutlinedButton(onClick = { showPicker = true }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                        Icon(Icons.Outlined.Cake, null)
                        Spacer(Modifier.size(8.dp))
                        Text(birthMillis?.let { formatDate(it) } ?: "Choose your date of birth")
                    }
                }
                else -> StepPage(
                    title = "What do you love to read?",
                    body = "Pick a few. We'll put these first on your home screen — you can still explore everything.",
                    next = if (vm.busy) null else "Start reading", nextEnabled = !vm.busy,
                    onNext = {
                        vm.submit(
                            OnboardingRequest(firstName.trim(), lastName.trim(), gender, birthMillis!!.let(::isoDate), genres, characters),
                            onFinished,
                        )
                    },
                    error = vm.error, busy = vm.busy,
                    foli = when {
                        vm.error != null -> FoliLook.Worried to "Hmm, that didn't work. Try again?"
                        vm.busy -> FoliLook.Cheer to "Opening the first page…"
                        genres.size + characters.size >= 3 -> FoliLook.Cheer to "Oh, I know just the story for you!"
                        genres.isNotEmpty() || characters.isNotEmpty() -> FoliLook.Love to "Ooh, I love those too."
                        else -> FoliLook.Read to "Tell me what you like and I'll find it."
                    },
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { // the chips bring their own room above and below
                        GENRES.forEach { (id, name) ->
                            FilterChip(selected = id in genres, onClick = { genres = if (id in genres) genres - id else genres + id }, label = { Text(name) })
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    Text("Favourite kinds of characters", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { // the chips bring their own room above and below
                        CHARACTER_TYPES.forEach { c ->
                            FilterChip(selected = c in characters, onClick = { characters = if (c in characters) characters - c else characters + c }, label = { Text(c) })
                        }
                    }
                }
            }
        }
    }

    if (showPicker) {
        // Typing a birthday is much faster than paging back through years on a calendar.
        val state = rememberDatePickerState(
            initialSelectedDateMillis = birthMillis,
            initialDisplayMode = androidx.compose.material3.DisplayMode.Input,
            selectableDates = object : androidx.compose.material3.SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= System.currentTimeMillis()
            },
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = { birthMillis = state.selectedDateMillis; showPicker = false }, enabled = state.selectedDateMillis != null) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }) { Text("Cancel") } },
        ) {
            DatePicker(
                state = state, showModeToggle = true,
                title = { Text("Your birthday", Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp), style = MaterialTheme.typography.labelLarge) },
                headline = { Text(state.selectedDateMillis?.let(::formatDate) ?: "Type the date", Modifier.padding(start = 24.dp, end = 12.dp, bottom = 12.dp), style = MaterialTheme.typography.headlineMedium, maxLines = 1) },
            )
        }
    }
}

@Composable
private fun Welcome(vm: OnboardingViewModel, onStart: () -> Unit) {
    // The button stands where every next step has it.
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 16.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        // A loose stack of portraits: the cast you'll meet.
        Box(Modifier.widthIn(max = 380.dp).fillMaxWidth().height(300.dp)) {
            val tile = Modifier.padding(top = 56.dp).size(width = 132.dp, height = 176.dp).clip(RoundedCornerShape(24.dp))
            Art(vm.portrait("aria"), null, Modifier.align(Alignment.TopStart).then(tile))
            Art(vm.portrait("mira"), null, Modifier.align(Alignment.TopEnd).then(tile))
            Art(vm.portrait("adrian"), null, Modifier.align(Alignment.TopCenter).size(width = 150.dp, height = 232.dp).clip(RoundedCornerShape(24.dp)))
            // …and Foli, who'll be there in every one of them.
            FoliSprite(FoliLook.Wave, 156.dp, Modifier.align(Alignment.BottomCenter).offset(y = 22.dp), turn = rememberPhoneTilt(active = rememberMotionAllowed()))
        }
        Spacer(Modifier.height(28.dp))
        Text("Become the main character", style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(
            "Step into a story, talk to its characters, and decide what happens next. I'm Foli, and I'll guide you.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 420.dp),
        )
    }
        Button(onClick = onStart, modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp).height(56.dp)) { Text("Get started") }
    }
}

@Composable
private fun StepPage(
    title: String,
    body: String,
    next: String?,
    nextEnabled: Boolean,
    onNext: () -> Unit,
    foli: Pair<FoliLook, String>,
    error: String? = null,
    busy: Boolean = false,
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        val scroll = rememberScrollState()
        Column(Modifier.weight(1f).softBottom(24.dp) { scroll.canScrollForward }.verticalScroll(scroll)) {
            Spacer(Modifier.height(16.dp))
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(28.dp))
            content()
            if (error != null) {
                Spacer(Modifier.height(16.dp))
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        }
        // Foli keeps you company and reacts to your answers.
        Row(verticalAlignment = Alignment.CenterVertically) {
            val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0 // leave room for the fields
            FoliSprite(foli.first, if (typing) 60.dp else 88.dp)
            Surface(shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 6.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.padding(start = 4.dp).animateContentSize()) {
                Text(foli.second, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
        Button(onClick = onNext, enabled = nextEnabled, modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp).height(56.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else Text(next ?: "")
        }
    }
}

// The date picker returns UTC midnight; format in UTC (java.time needs API 26, minSdk is 24).
private fun utc(pattern: String) = java.text.SimpleDateFormat(pattern, java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
private fun isoDate(millis: Long): String = utc("yyyy-MM-dd").format(java.util.Date(millis))
private fun formatDate(millis: Long): String = utc("d MMMM yyyy").format(java.util.Date(millis))
