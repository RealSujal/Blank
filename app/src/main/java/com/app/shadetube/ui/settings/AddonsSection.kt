package com.app.shadetube.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.shadetube.AppGraph
import com.app.shadetube.R
import com.app.shadetube.core.AudioQuality
import com.app.shadetube.core.AudioSource
import com.app.shadetube.core.Settings
import com.app.shadetube.core.SettingsStore
import com.app.shadetube.playback.AudioAddon
import com.app.shadetube.playback.CurrentSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val green: Color @androidx.compose.runtime.Composable get() = com.app.shadetube.ui.theme.ShadeTheme.accent.accent
private val card get() = Color(0xFF121110)
private val tiers = listOf("auto", "lossless", "high")
private val labels = listOf("Use network setting", "Lossless", "High")

@Composable
private fun Choices(title: String, values: List<String>, selected: Int, dismiss: () -> Unit, choose: (Int) -> Unit) {
    Dialog(onDismissRequest = dismiss) {
        Column(Modifier.clip(RoundedCornerShape(22.dp)).background(card).verticalScroll(rememberScrollState())) {
            Text(title, Modifier.align(Alignment.CenterHorizontally).padding(22.dp), Color.White,
                fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            (values + "Cancel").forEachIndexed { i, label ->
                HorizontalDivider(color = Color.White.copy(alpha = .12f))
                Row(Modifier.fillMaxWidth().clickable {
                    dismiss()
                    if (i < values.size) choose(i)
                }.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f), Color.White, fontSize = 16.sp)
                    if (i == selected) Text("✓", color = green, fontSize = 19.sp)
                }
            }
        }
    }
}

@Composable
internal fun NetworkChoices(s: Settings) {
    var mobile by remember { mutableStateOf<Boolean?>(null) }
    SettingsRow("On Wi-Fi", icon = R.drawable.ic_wifi, value = qualityLabel(s.quality), onClick = { mobile = false })
    SettingsRow("On mobile data", icon = R.drawable.ic_speed, value = qualityLabel(s.meteredQuality), onClick = { mobile = true })
    mobile?.let { cell ->
        val options = listOf(AudioQuality.Lossless, AudioQuality.High, AudioQuality.Normal)
        Choices(if (cell) "Mobile data" else "Wi-Fi", listOf("Lossless", "High", "Normal"),
            options.indexOf(if (cell) s.meteredQuality else s.quality), { mobile = null }) { i ->
            SettingsStore.update { if (cell) it.copy(meteredQuality = options[i]) else it.copy(quality = options[i]) }
            AppGraph.player.sourcesChanged()
        }
    }
}

@Composable
internal fun PlaybackSourceButton(source: CurrentSource, badge: String?) {
    var menu by remember { mutableStateOf(false) }
    com.app.shadetube.ui.components.SheetMenuRow(com.app.shadetube.R.drawable.ic_equalizer, "Change quality", { menu = true })
    if (menu) {
        val qualities = listOf(AudioQuality.Lossless, AudioQuality.High, AudioQuality.Normal)
        Choices(badge ?: "Change quality", listOf("Lossless", "High", "Normal"),
            qualities.indexOfFirst { it.name.equals(source.requestedTier, true) }, { menu = false }) { i ->
            AppGraph.player.switchSource(qualities[i])
        }
    }
}

@Composable
internal fun AddonsSection(vm: SettingsViewModel, contentPadding: PaddingValues) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val sources = AudioAddon.configured(settings)
    val scope = rememberCoroutineScope()
    var edit by remember { mutableStateOf<Int?>(null) }
    var menu by remember { mutableStateOf<Int?>(null) }
    var builtIn by remember { mutableStateOf<String?>(null) }
    val tidal = sources.indexOfFirst { it.tidalRelay }
    val nav = com.app.shadetube.ui.nav.LocalNavigator.current
    var quality by remember { mutableStateOf<Int?>(null) }
    var remove by remember { mutableStateOf<Int?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val health = remember { mutableStateMapOf<String, String>() }

    fun save(list: List<AudioSource>) {
        SettingsStore.update { it.copy(audioSources = list) }
        AppGraph.player.sourcesChanged()
    }
    fun replace(i: Int, source: AudioSource) = save(sources.toMutableList().apply { set(i, source) })
    fun move(i: Int, to: Int) {
        if (to in sources.indices && i != to) save(sources.toMutableList().apply { add(to, removeAt(i)) })
    }
    fun test(source: AudioSource) {
        if (health[source.secret] == "Checking…") return
        scope.launch {
            val start = android.os.SystemClock.elapsedRealtime()
            health[source.secret] = "Checking…"
            try {
                AudioAddon.test(source.secret)
                health[source.secret] = "Search OK · ${android.os.SystemClock.elapsedRealtime() - start} ms"
            } catch (e: CancellationException) { throw e }
            catch (_: AudioAddon.AccessRequired) { health[source.secret] = "Access pass required" }
            catch (e: AudioAddon.SourceFailure) { health[source.secret] = e.summary }
            catch (_: Exception) { health[source.secret] = "Check link or manifest" }
        }
    }

    val selected = menu?.let { sources.getOrNull(it) }
    val detail = builtIn ?: selected?.let { if (it.tidalRelay) "Tidal" else it.name }
    if (detail != null) {
        val close = { builtIn = null; menu = null }
        androidx.activity.compose.BackHandler { close() }
        SettingsScaffold(detail, contentPadding, back = close) {
            item {
                SettingsGroupHeader("Playback")
                SettingsCard(padding = 0.dp) {
                    when {
                        selected != null -> {
                            val i = sources.indexOf(selected)
                            SettingsSwitchRow("Enabled", selected.enabled, { replace(i, selected.copy(enabled = it)) })
                            SettingsDivider()
                            SettingsRow("Audio quality", value = labels.getOrNull(tiers.indexOf(selected.tier)).orEmpty(),
                                chevron = true, onClick = { quality = i })
                            SettingsDivider()
                            SettingsRow("Test search", subtitle = health[selected.secret] ?: "Check source availability",
                                enabled = !busy, onClick = { test(selected) })
                        }
                        detail == "Tidal" -> {
                            SettingsRow("Connect your relay", subtitle = "Requires an authorized HTTPS add-on manifest with search and stream support",
                                chevron = true, enabled = !busy, onClick = { edit = -2 })
                        }
                        detail == "JioSaavn" -> {
                            SettingsSwitchRow("Enabled", settings.jioSaavn, {
                                SettingsStore.update { s -> s.copy(jioSaavn = it) }
                                AppGraph.player.sourcesChanged()
                            })
                            SettingsDivider()
                            SettingsRow("High · AAC", subtitle = "320 kbps preferred, then 160 kbps when available")
                        }
                        else -> SettingsRow("Final fallback", subtitle = "Always available when earlier sources cannot play a track")
                    }
                    SettingsDivider()
                    SettingsRow("Playback quality", subtitle = "Wi-Fi and mobile data", chevron = true,
                        onClick = { nav.navigate(com.app.shadetube.ui.nav.Screen.Settings(com.app.shadetube.ui.nav.SettingsSection.Playback)) })
                }
                SettingsGroupHeader("How it works")
                SettingsCard {
                    Text(when {
                        selected?.tidalRelay == true || builtIn == "Tidal" -> "Use your own compatible Tidal relay. It receives song and artist searches and returns direct stream links. Lossless depends on the relay and recording. Blank does not include a Tidal account."
                        selected != null -> "This add-on receives song and artist searches. Blank checks the version and duration before requesting a stream."
                        detail == "JioSaavn" -> "Spotify tracks are matched through saavn.sumit.co. Audio comes from aac.saavncdn.com. Normal skips this source."
                        else -> "YouTube is tried last. High prefers AAC and Normal prefers Opus. Neither is lossless."
                    }, color = com.app.shadetube.ui.theme.ShadeTheme.extras.text2)
                }
                if (message.isNotEmpty()) SettingsNote(message)
                if (selected != null) {
                    val i = sources.indexOf(selected)
                    SettingsGroupHeader("Manage")
                    SettingsCard(padding = 0.dp) {
                        SettingsRow("Edit URL", enabled = !busy, onClick = { edit = i })
                        SettingsRow("Move up", enabled = i > 0, onClick = { move(i, i - 1); close() })
                        SettingsRow("Move down", enabled = i < sources.lastIndex, onClick = { move(i, i + 1); close() })
                        SettingsRow("Remove", destructive = true, onClick = { remove = i })
                    }
                }
            }
        }
    } else SettingsScaffold("Add-ons", contentPadding) {
        item {
            SettingsGroupHeader("Play order")
            if (message.isNotEmpty()) Text(message, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            SettingsCard(padding = 0.dp) {
                if (tidal < 0) {
                    SettingsRow("Tidal", chevron = true, onClick = { builtIn = "Tidal" })
                    SettingsDivider()
                }
                sources.forEachIndexed { i, source ->
                    SettingsRow(if (source.tidalRelay) "Tidal" else source.name, chevron = true, onClick = { menu = i })
                    SettingsDivider()
                }
                SettingsRow("JioSaavn", chevron = true, onClick = { builtIn = "JioSaavn" })
                SettingsDivider()
                SettingsRow("YouTube", chevron = true, onClick = { builtIn = "YouTube" })
            }
            SettingsGroupHeader("Get add-ons")
            SettingsCard(padding = 0.dp) {
                SettingsRow("Add from a link", icon = R.drawable.ic_link, subtitle = "Paste a manifest URL",
                    chevron = true, enabled = !busy, onClick = { edit = -1 })
            }
            Text("Enabled add-ons are tried first. YouTube is the final fallback.",
                Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        }
    }
    remove?.let { i ->
        Choices("Remove ${sources[i].name}?", listOf("Remove"), -1, { remove = null }) {
            save(sources.filterIndexed { index, _ -> index != i })
            menu = null
        }
    }
    quality?.let { i ->
        Choices("Audio quality", labels, tiers.indexOf(sources[i].tier), { quality = null }) {
            replace(i, sources[i].copy(tier = tiers[it]))
        }
    }
    edit?.let { index ->
        var input by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { edit = null }, title = { Text(if (index == -2) "Connect Tidal relay" else if (index < 0) "Add an addon" else "Replace source URL") },
            text = {
                Column {
                    Text("Use a trusted HTTPS source. It receives song titles and artist names.")
                    OutlinedTextField(input, { if (it.length <= 4096) input = it }, singleLine = true,
                        label = { Text("Manifest URL") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = PasswordVisualTransformation())
                }
            },
            dismissButton = { TextButton(onClick = { edit = null }) { Text("Cancel") } },
            confirmButton = {
                TextButton(enabled = input.isNotBlank(), onClick = {
                    val value = input.trim()
                    edit = null
                    busy = true
                    message = "Checking manifest…"
                    scope.launch {
                        try {
                        val result = AudioAddon.add(value)
                        val relay = index == -2 || sources.getOrNull(index)?.tidalRelay == true
                        val source = if (relay) result.copy(name = "Tidal", tidalRelay = true) else result
                        if (index < 0) save(if (source.isMuzo || relay) listOf(source) + sources else sources + source)
                        else replace(index, source.copy(enabled = sources[index].enabled, tier = sources[index].tier))
                        builtIn = null
                        menu = null
                            message = ""
                            test(source)
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { message = "Could not validate this source. Check the URL and try again." }
                        finally { busy = false }
                    }
                }) { Text("Save") }
            })
    }
}
