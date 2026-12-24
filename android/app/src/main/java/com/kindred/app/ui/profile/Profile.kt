package com.kindred.app.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kindred.app.BuildConfig
import com.kindred.app.data.ApiException
import com.kindred.app.data.BuddyRepository
import com.kindred.app.data.CreditsInfo
import com.kindred.app.data.FoliStore
import com.kindred.app.data.KindredApi
import com.kindred.app.data.SessionStore
import com.kindred.app.data.User
import com.kindred.app.ui.components.ErrorState
import com.kindred.app.ui.components.GlowCard
import com.kindred.app.ui.components.InitialAvatar
import com.kindred.app.ui.components.Load
import com.kindred.app.ui.components.Loaded
import com.kindred.app.ui.components.LoadingState
import com.kindred.app.ui.components.load
import com.kindred.app.ui.components.softTop
import com.kindred.app.ui.components.then
import com.kindred.app.ui.components.underClock
import com.kindred.app.ui.foli.FoliEvent
import com.kindred.app.ui.foli.FoliGuide
import com.kindred.app.ui.foli.FoliLook
import com.kindred.app.ui.foli.FoliSprite
import com.kindred.app.ui.onboarding.CHARACTER_TYPES
import com.kindred.app.ui.onboarding.GENRES
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class ProfileViewModel @Inject constructor(
    val api: KindredApi,
    private val session: SessionStore,
    private val foliStore: FoliStore,
    private val foli: FoliGuide,
    private val buddies: BuddyRepository,
) : ViewModel() {
    val foliShown = foliStore.shown.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    fun showFoli(on: Boolean) { viewModelScope.launch { foliStore.setShown(on) } }

    var user by mutableStateOf<Load<User>>(Load.Loading)
        private set
    var working by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)

    fun load() {
        viewModelScope.launch { user = user.then(load { api.me() }) }
    }

    fun savePreferences(genres: List<String>, characters: List<String>) {
        val u = (user as? Load.Ready)?.data ?: return
        working = true
        viewModelScope.launch {
            try {
                user = Load.Ready(api.updateProfile(u.firstName, u.lastName, u.gender, genres, characters))
                message = "Preferences saved"
                foli.tell(FoliEvent.TasteSaved)
            } catch (e: ApiException) {
                message = e.message
            } finally {
                working = false
            }
        }
    }

    fun deleteAccount(onDone: () -> Unit) {
        working = true
        viewModelScope.launch {
            try {
                api.deleteAccount()
                foliStore.clear()
                buddies.clear()
                session.clear()
                onDone()
            } catch (e: ApiException) {
                message = e.message
            } finally {
                working = false
            }
        }
    }
}

private fun counted(n: Int, what: String) = if (n == 0) null else "$n $what${if (n == 1) "" else "s"}"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(onCredits: () -> Unit, onSignedOut: () -> Unit, onTour: () -> Unit, vm: ProfileViewModel = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.load() }
    var editing by remember { mutableStateOf(false) }
    var showPrivacy by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Loaded(vm.user) { s -> when (s) {
        Load.Loading -> LoadingState()
        is Load.Failed -> {
            if (s.signedOut) LaunchedEffect(Unit) { onSignedOut() }
            ErrorState(s.message, s.offline, onRetry = vm::load)
        }
        is Load.Ready -> {
            val u = s.data
            val scroll = rememberScrollState()
            Column(Modifier.fillMaxSize().softTop(underClock()) { scroll.value > 0 }.verticalScroll(scroll).statusBarsPadding().padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    InitialAvatar(u.firstName)
                    Column(Modifier.padding(start = 16.dp)) {
                        Text("${u.firstName} ${u.lastName}".trim(), style = MaterialTheme.typography.headlineSmall)
                        Text(if (u.adult) "Adult account" else "Teen account · mature stories hidden", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(20.dp))
                GlowCard(Modifier.fillMaxWidth(), onClick = onCredits) {
                    Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Bolt, null, tint = MaterialTheme.colorScheme.tertiary)
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text("${u.credits.total} credits", style = MaterialTheme.typography.titleLarge)
                            Text("${u.credits.free} free today · ${u.credits.paid} saved", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(24.dp))
                Text("Settings", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                SettingRow(Icons.Outlined.Tune, "Story preferences", listOfNotNull(counted(u.genres.size, "genre"), counted(u.preferredCharacters.size, "character type")).joinToString(" · ").ifEmpty { "Pick what you like to read" }) { editing = true }
                SettingRow(Icons.Outlined.Language, "Language", "English", onClick = null)
                SettingRow(Icons.Outlined.Lock, "Privacy", "What Kindred stores and why") { showPrivacy = true }
                SettingRow(Icons.Outlined.Info, "About", "Kindred ${BuildConfig.VERSION_NAME}", onClick = null)
                Spacer(Modifier.height(20.dp))
                val foliShown by vm.foliShown.collectAsState()
                FoliCard(foliShown, onShow = vm::showFoli, onTour = onTour)
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                SettingRow(Icons.Outlined.DeleteForever, "Delete account", "Removes your profile, stories and buddy", danger = true) { confirmDelete = true }
                vm.message?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(96.dp)) // so the last row can scroll clear of Foli
            }

            if (editing) {
                var genres by remember { mutableStateOf(u.genres) }
                var characters by remember { mutableStateOf(u.preferredCharacters) }
                ModalBottomSheet(onDismissRequest = { editing = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding().verticalScroll(rememberScrollState())) {
                        Text("Story preferences", style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.height(16.dp))
                        Text("Genres", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GENRES.forEach { (id, name) -> FilterChip(selected = id in genres, onClick = { genres = if (id in genres) genres - id else genres + id }, label = { Text(name) }) }
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("Characters", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CHARACTER_TYPES.forEach { c -> FilterChip(selected = c in characters, onClick = { characters = if (c in characters) characters - c else characters + c }, label = { Text(c) }) }
                        }
                        Spacer(Modifier.height(20.dp))
                        Button(onClick = { vm.savePreferences(genres, characters); editing = false }, enabled = !vm.working, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Save") }
                    }
                }
            }

            if (showPrivacy) {
                AlertDialog(
                    onDismissRequest = { showPrivacy = false },
                    title = { Text("Your privacy") },
                    text = {
                        Text(
                            "Kindred stores your profile (name, optional gender, date of birth, preferences) and your story progress on our server so you can continue on any phone.\n\n" +
                                "Your date of birth is used only to choose age-appropriate stories and is never shown to anyone.\n\n" +
                                "To write each reply, your story is sent to our AI model. If our own model is unavailable it may be sent to OpenAI as a backup.\n\n" +
                                "What you say to Foli is answered by the same AI. We count your messages for the daily limit but don't store them.\n\n" +
                                "Your buddy is different: it can only remember you because we keep your talks with it and its journal on our server. You can remove what it learned about you from the journal.\n\n" +
                                "This test build has no ads and no tracking SDKs. You can delete your account and everything in it from Settings at any time.",
                        )
                    },
                    confirmButton = { TextButton(onClick = { showPrivacy = false }) { Text("OK") } },
                )
            }

            if (confirmDelete) {
                AlertDialog(
                    onDismissRequest = { confirmDelete = false },
                    title = { Text("Delete your account?") },
                    text = { Text("This permanently deletes your profile, your stories in progress, your favourites, your buddy with all its memories, and your credits. This can't be undone.") },
                    confirmButton = {
                        TextButton(onClick = { confirmDelete = false; vm.deleteAccount(onSignedOut) }, enabled = !vm.working) {
                            Text("Delete everything", color = MaterialTheme.colorScheme.error)
                        }
                    },
                    dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
                )
            }
        }
    } }
}

/** Foli's own corner in Profile: hide or show it, or take the tour again. */
@Composable
private fun FoliCard(shown: Boolean, onShow: (Boolean) -> Unit, onTour: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(c.surfaceContainer, RoundedCornerShape(24.dp)).padding(start = if (shown) 20.dp else 8.dp, end = 16.dp, top = 12.dp, bottom = if (shown) 4.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!shown) FoliSprite(FoliLook.Sleep, 84.dp) // when it's shown, it's already floating nearby
        Column(Modifier.weight(1f).padding(start = if (shown) 0.dp else 8.dp, end = 8.dp)) {
            Text("Foli, your guide", style = MaterialTheme.typography.titleMedium)
            Text(if (shown) "Floats along, gives tips and chats" else "Asleep. Switch on to wake it up", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            if (shown) TextButton(onClick = onTour, contentPadding = PaddingValues(0.dp)) { Text("Take the tour again") }
        }
        Switch(checked = shown, onCheckedChange = onShow, modifier = Modifier.semantics { contentDescription = "Show Foli" })
    }
}

@Composable
private fun SettingRow(icon: ImageVector, title: String, subtitle: String, danger: Boolean = false, onClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onClick != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StatChip(value: String, label: String) {
    Row(
        Modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(value, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.size(6.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------------- Credits ----------------

@HiltViewModel
class CreditsViewModel @Inject constructor(private val api: KindredApi) : ViewModel() {
    var state by mutableStateOf<Load<CreditsInfo>>(Load.Loading)
        private set

    fun load() {
        viewModelScope.launch { state = state.then(load { api.credits() }) }
    }
}

private fun localTime(iso: String): String = runCatching {
    val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    DateFormat.getTimeInstance(DateFormat.SHORT).format(parser.parse(iso.take(19))!!)
}.getOrDefault("midnight UTC")

@Composable
fun CreditsScreen(onBack: () -> Unit, vm: CreditsViewModel = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.load() }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Credits", style = MaterialTheme.typography.titleLarge)
        }
        Loaded(vm.state) { s -> when (s) {
            Load.Loading -> LoadingState()
            is Load.Failed -> ErrorState(s.message, s.offline, onRetry = vm::load)
            is Load.Ready -> {
                val c = s.data.credits
                Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp).widthIn(max = 640.dp)) {
                    GlowCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Rounded.Bolt, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.tertiary)
                            Text("${c.total}", style = MaterialTheme.typography.displayMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
                            Text("credits available", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                StatChip("${c.free}", "free today")
                                StatChip("${c.paid}", "saved")
                            }
                            Spacer(Modifier.height(12.dp))
                            Text("Free credits top back up to ${c.dailyFree} at ${localTime(c.resetsAt)}", textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    Text("How credits work", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                    listOf(
                        "Starting a story is free.",
                        "Each reply — a suggestion or your own words — uses 1 credit.",
                        "Getting a different reply uses 1 credit.",
                        "If a reply fails, nothing is charged.",
                        "Free credits are used first, then saved ones.",
                    ).forEach { line ->
                        Row(Modifier.padding(vertical = 3.dp)) {
                            Text("•", Modifier.width(18.dp).clearAndSetSemantics {}, style = MaterialTheme.typography.bodyLarge)
                            Text(line, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    Text("Getting more credits", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (s.data.purchasesEnabled) "Credit packs and Premium are available from Google Play."
                        else "Buying credits and Premium isn't available in this test build yet — it opens once Kindred is published on Google Play. Until then, your free credits top up every day.",
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.navigationBarsPadding().height(120.dp)) // so the last lines can scroll clear of Foli
                }
            }
        } }
    }
}
