package com.app.shadetube.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.app.shadetube.playback.AddonSync

@Composable
internal fun SyncControls() {
    val connected by AddonSync.connected.collectAsState()
    val status by AddonSync.status.collectAsState()
    var open by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    fun close() { open = false; key = ""; creating = false; deleting = false }
    SettingsCard(padding = androidx.compose.ui.unit.Dp(0f)) {
        SettingsRow("Blank add-on sync", subtitle = status, chevron = true, onClick = { open = true })
    }
    if (open) AlertDialog(onDismissRequest = { close() }, title = { Text("Blank add-on sync") },
        text = {
            Column {
                Text(status)
                if (connected) {
                    Text("Changes are backed up automatically. Keep your key to restore after reinstalling.")
                    if (deleting) Text("Permanently delete the encrypted cloud backup? Local settings will stay.")
                    else {
                        TextButton(onClick = { AddonSync.sync() }) { Text("Retry sync") }
                        TextButton(onClick = { AddonSync.disconnect(false); close() }) { Text("Disconnect") }
                        TextButton(onClick = { deleting = true }) { Text("Delete backup") }
                    }
                } else if (creating) {
                    Text("Save this private sign-in key in your password manager. Anyone with it can access your add-ons. Lost keys cannot be recovered.")
                    SelectionContainer { Text(key) }
                } else {
                    Text("Back up encrypted add-on links, order and switches to Blank on Cloudflare. Restoring replaces local add-ons. Spotify is separate.")
                    OutlinedTextField(value = key, onValueChange = { key = it.trim() }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), label = { Text("Blank sign-in key") })
                    TextButton(onClick = { creating = true; key = AddonSync.generate() }) { Text("Create Blank account") }
                }
            }
        },
        confirmButton = {
            if (deleting) TextButton(onClick = { AddonSync.disconnect(true); close() }) { Text("Confirm deletion") }
            else if (!connected) TextButton(enabled = key.length == 43 && status != "Connecting…",
                onClick = { AddonSync.connect(key, creating) }) { Text(if (creating) "Key saved · Enable" else "Sign in and restore") }
        }, dismissButton = { TextButton(onClick = { close() }) { Text("Close") } })
}
