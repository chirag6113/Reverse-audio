package com.kindred.app.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.kindred.app.ui.auth.SignInScreen
import com.kindred.app.ui.chat.ChatScreen
import com.kindred.app.ui.home.HomeScreen

object Routes {
    const val SIGN_IN = "sign_in"
    const val HOME = "home"
    const val CHAT = "chat/{characterId}"
    fun chat(characterId: String) = "chat/$characterId"
}

@Composable
fun KindredNavGraph(
    navController: NavHostController = rememberNavController(),
    rootViewModel: RootViewModel = hiltViewModel(),
) {
    val signedIn by rootViewModel.isSignedIn.collectAsState()
    val start = if (signedIn) Routes.HOME else Routes.SIGN_IN

    NavHost(navController = navController, startDestination = start) {
        composable(Routes.SIGN_IN) {
            SignInScreen(onSignedIn = {
                navController.navigate(Routes.HOME) {
                    popUpTo(Routes.SIGN_IN) { inclusive = true }
                }
            })
        }
        composable(Routes.HOME) {
            HomeScreen(
                onOpenCharacter = { id -> navController.navigate(Routes.chat(id)) },
            )
        }
        composable(Routes.CHAT) { backStackEntry ->
            val characterId = backStackEntry.arguments?.getString("characterId").orEmpty()
            ChatScreen(
                characterId = characterId,
                onBack = { navController.popBackStack() },
            )
        }
    }
}
