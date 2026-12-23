package com.kindred.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.kindred.app.data.BuddyReminders
import com.kindred.app.ui.nav.KindredApp
import com.kindred.app.ui.theme.KindredTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private var openBuddy by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openBuddy = intent.getBooleanExtra(BuddyReminders.OPEN_BUDDY, false)
        enableEdgeToEdge()
        setContent {
            KindredTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { KindredApp(openBuddy, onOpened = { openBuddy = false }) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(BuddyReminders.OPEN_BUDDY, false)) openBuddy = true
    }
}
