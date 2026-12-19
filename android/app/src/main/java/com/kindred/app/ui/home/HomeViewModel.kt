package com.kindred.app.ui.home

import androidx.lifecycle.ViewModel
import com.kindred.app.data.model.Character
import com.kindred.app.data.repo.CharacterRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    characterRepository: CharacterRepository,
) : ViewModel() {
    val characters: List<Character> = characterRepository.feed()
}
