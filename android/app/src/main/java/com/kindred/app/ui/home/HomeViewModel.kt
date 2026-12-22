package com.kindred.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kindred.app.data.model.Character
import com.kindred.app.data.repo.CharacterRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val characters: List<Character> = emptyList(),
    val loading: Boolean = true,
    /** True when the list shown is built-in or stale because the backend couldn't be reached. */
    val offline: Boolean = false,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val characterRepository: CharacterRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    /** Called whenever Discover is shown, so edits made in the admin panel appear. */
    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = it.characters.isEmpty()) }
            val feed = characterRepository.refresh()
            _state.value = HomeUiState(feed.characters, loading = false, offline = !feed.fromBackend)
        }
    }
}
