package com.kindred.app.ui.nav

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kindred.app.data.local.SessionStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class RootViewModel @Inject constructor(
    sessionStore: SessionStore,
) : ViewModel() {
    val isSignedIn: StateFlow<Boolean> = sessionStore.isSignedIn
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
}
