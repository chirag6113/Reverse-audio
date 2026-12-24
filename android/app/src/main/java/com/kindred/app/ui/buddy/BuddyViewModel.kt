package com.kindred.app.ui.buddy

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kindred.app.data.ApiException
import com.kindred.app.data.Buddy
import com.kindred.app.data.BuddyMilestone
import com.kindred.app.data.BuddyReminders
import com.kindred.app.data.BuddyRepository
import com.kindred.app.data.Egg
import com.kindred.app.data.KindredApi
import com.kindred.app.data.isoMillis
import com.kindred.app.ui.components.Load
import com.kindred.app.ui.components.load
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Eggs, the nest, hatching, home, evolving and settings. (Chat, daily moments and the journal have their own.) */
@HiltViewModel
class BuddyViewModel @Inject constructor(
    private val repo: BuddyRepository,
    private val reminders: BuddyReminders,
    private val api: KindredApi,
    val sounds: BuddySounds,
) : ViewModel() {
    val state = repo.state
    val celebrate = repo.celebrate
    val sound = repo.sound.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val remindersOn = repo.remindersOn.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    var eggs by mutableStateOf<Load<List<Egg>>>(Load.Loading)
        private set
    /** Something is being sent; buttons wait for it. */
    var busy by mutableStateOf(false)
        private set
    /** One line about what just went wrong. */
    var problem by mutableStateOf<String?>(null)

    /** The first word a newborn says. */
    var playerName by mutableStateOf("")
        private set
    fun loadName() { if (playerName.isEmpty()) viewModelScope.launch { try { playerName = api.me().firstName } catch (_: ApiException) { } } }

    private var touches = 0
    private var touchJob: Job? = null
    private var lastCare = 0L

    val today = repo.today
    private var loadingToday = false
    /** New moments appear at midnight (the player's own), so an old list is asked for again. */
    fun loadToday() {
        val t = today.value
        if (loadingToday || (t != null && (isoMillis(t.resetsAt) ?: 0L) > System.currentTimeMillis())) return
        loadingToday = true
        viewModelScope.launch { try { repo.refreshToday() } catch (_: ApiException) { } finally { loadingToday = false } }
    }

    private var askedForName = false
    /** Hatched but closed before it got a name: ask once, then leave it to the settings. */
    fun askForName(): Boolean = !askedForName.also { askedForName = true }

    fun refresh() { viewModelScope.launch { repo.refresh() } }

    fun loadEggs() {
        if (eggs is Load.Ready) return
        eggs = Load.Loading
        viewModelScope.launch {
            eggs = load { repo.eggs() }
            if (eggs is Load.Ready) repo.event("eggs_viewed")
        }
    }

    fun previewed(egg: Egg) = repo.event("egg_previewed", egg.id)
    fun celebrated(m: BuddyMilestone) = repo.celebrated(m)

    /** Runs one request at a time and explains a failure in one line. [then] only runs if it worked. */
    private fun send(then: () -> Unit = {}, block: suspend () -> Unit) {
        if (busy) return
        busy = true; problem = null
        viewModelScope.launch {
            try { block(); busy = false; then() } catch (e: ApiException) { problem = e.message } finally { busy = false }
        }
    }

    fun choose(egg: Egg, then: () -> Unit) = send(then) { repo.choose(egg.id) }
    fun putBack(then: () -> Unit) = send(then) { repo.putBack() }
    fun wish(text: String, then: () -> Unit) = send(then) { repo.wish(text) }
    fun rename(name: String, then: () -> Unit) = send(then) { repo.name(name) }
    fun goodbye(name: String, then: () -> Unit) = send(then) { repo.goodbye(name) }

    /** Touches are felt at once and reported in small batches. The server decides how much they warm. */
    fun touched() {
        touches++
        if (touchJob?.isActive == true) return
        touchJob = viewModelScope.launch {
            delay(1_400)
            val n = touches.coerceAtMost(60); touches = 0
            try { repo.touch(n) } catch (_: ApiException) { } // a lost touch isn't worth a message
        }
    }

    /** Hatching and growing are saved before the show starts, so closing the app halfway loses nothing. */
    fun hatch(ready: (Buddy) -> Unit) = send { repo.event("hatch_opened"); repo.hatch().buddy?.let(ready) }
    fun evolve(to: Int, ready: (Buddy) -> Unit) = send { repo.event("evolution_opened"); repo.evolve(to).buddy?.let(ready) }

    /** Petting. The server has its own pause between two rewards; the app just doesn't ask more than it needs to. */
    fun petted() {
        val now = System.currentTimeMillis()
        if (now - lastCare < 20_000) return
        lastCare = now
        viewModelScope.launch { try { repo.care() } catch (_: ApiException) { } }
    }

    fun setSound(on: Boolean) { viewModelScope.launch { repo.setSound(on) } }
    fun mayNotify() = reminders.allowed()
    fun setReminders(on: Boolean) { viewModelScope.launch { repo.setReminders(on) } }
}
