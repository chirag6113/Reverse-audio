package com.kindred.app.data.repo

import com.kindred.app.data.local.SeedData
import com.kindred.app.data.model.Character
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CharacterRepository @Inject constructor() {
    fun feed(): List<Character> = SeedData.characters
    fun character(id: String): Character? = SeedData.byId(id)
}
