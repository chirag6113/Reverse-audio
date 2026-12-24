package com.kindred.app.ui.buddy

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.kindred.app.data.Buddy

@Composable
fun BuddySettings(buddy: Buddy, vm: BuddyViewModel, onBack: () -> Unit) {
    val colors = remember(buddy.egg.id) { buddy.egg.colors.palette() }
    val sound by vm.sound.collectAsState()
    val reminders by vm.remindersOn.collectAsState()
    var name by rememberSaveable(buddy.name) { mutableStateOf(if (buddy.named) buddy.name else "") }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> refused = !ok; if (ok) vm.setReminders(true) }
    val c = MaterialTheme.colorScheme

    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        BackBar("${buddy.name}'s settings", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                name, { name = it.take(20); renaming = true }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, isError = renaming && vm.problem != null,
                supportingText = { Text(if (renaming && vm.problem != null) vm.problem!! else "It will answer to the new name right away.") }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank() && name.trim() != buddy.name) vm.rename(name.trim()) { renaming = false }; defaultKeyboardAction(ImeAction.Done) }),
            )
            if (name.isNotBlank() && name.trim() != buddy.name) BuddyButton("Save name", colors, { vm.rename(name.trim()) { renaming = false } }, Modifier.fillMaxWidth(), busy = vm.busy)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Toggle("Sounds", "Chirps, giggles and little effects. Always quiet when your phone is on silent.", sound, vm::setSound)
            Toggle(
                "Hello from ${buddy.name}", if (refused) "Your phone is blocking notifications from Kindred. You can allow them in the phone's settings." else "A friendly note in the evening when you've been away. Three at most, then it waits quietly.",
                reminders,
            ) { on -> if (on && Build.VERSION.SDK_INT >= 33 && !vm.mayNotify()) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.setReminders(on) }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("What it remembers", style = MaterialTheme.typography.titleMedium)
            Text("Your talks and the journal are kept on Kindred's server so ${buddy.name} can remember them. You can remove things it learned about you from the journal. Deleting your account removes everything.", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            TextButton(onClick = { vm.problem = null; leaving = true }, contentPadding = PaddingValues(vertical = 8.dp)) { Text("Say goodbye and start over", color = c.error) }
        }
    }

    if (leaving) {
        var typed by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text("Say goodbye to ${buddy.name}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Everything you two did together will be gone, and it can't be undone. ${buddy.name} doesn't need anything from you: if you just want a break, it will be right here when you come back.")
                    OutlinedTextField(typed, { typed = it.take(20) }, label = { Text("Type “${buddy.name}” to confirm") }, singleLine = true, isError = vm.problem != null, supportingText = vm.problem?.let { p -> { Text(p) } })
                }
            },
            confirmButton = { TextButton(onClick = { vm.goodbye(typed.trim()) { leaving = false; onBack() } }, enabled = typed.trim().equals(buddy.name, ignoreCase = true) && !vm.busy) { Text("Goodbye", color = if (typed.trim().equals(buddy.name, ignoreCase = true)) c.error else c.onSurfaceVariant) } },
            dismissButton = { TextButton(onClick = { leaving = false }) { Text("Stay together") } },
        )
    }
}

@Composable
private fun Toggle(title: String, body: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).toggleable(on, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(on, onCheckedChange = null)
    }
}
