package com.kindred.app.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kindred.app.data.local.SessionStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SignInViewModel @Inject constructor(
    private val sessionStore: SessionStore,
) : ViewModel() {
    fun signIn(name: String, onDone: () -> Unit) {
        viewModelScope.launch {
            sessionStore.signIn(name)
            onDone()
        }
    }
}
