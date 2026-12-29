package com.app.shadetube.ui.sheets

import com.app.shadetube.ui.theme.ShadeTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.app.shadetube.AppGraph
import com.app.shadetube.R
import com.app.shadetube.catalog.Playlist
import com.app.shadetube.catalog.Track
import com.app.shadetube.library.AddToPlaylistResult
import com.app.shadetube.library.RemoveTracksResult
import com.app.shadetube.ui.components.Artwork
import com.app.shadetube.ui.components.ArtworkKind
import com.app.shadetube.ui.components.ShadeIcon
import com.app.shadetube.ui.nav.LocalNavigator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val LIKES = "blank:likes"

private suspend fun membership(id: String, t: Track): List<Track> {
    if (id == LIKES) return if (AppGraph.library.isLiked(t.id)) listOf(t) else emptyList()
    if (!id.startsWith("spotify:playlist:")) return AppGraph.library.playlistTracks(id).orEmpty().filter { it.id == t.id }
    var offset = 0
    while (true) {
        val page = AppGraph.session.api.playlistTracks(id, offset, 100).page
        val found = page.items.filter { it.id == t.id }
        if (found.isNotEmpty() || !page.hasMore) return found
        check(page.next > offset)
        offset = page.next
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SavedInSheet(track: Track, dismiss: () -> Unit) {
    val nav = LocalNavigator.current
    val green = ShadeTheme.accent.accent
    val targets = remember(track.id) {
        listOf(Playlist(id = LIKES, name = "Liked Songs", countKnown = false)) + AppGraph.playlistActions.addTargets().distinctBy { it.id }
    }
    // Keep membership state local to each row so responses cannot move the list during a fling.
    val known = remember(targets) { targets.associate { it.id to mutableStateOf<List<Track>?>(null) } }
    val changes = remember(track.id) { mutableStateMapOf<String, Boolean>() }
    var query by remember { mutableStateOf("") }
    var sorted by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(track.id) {
        for (p in targets) {
            try { known.getValue(p.id).value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                membership(p.id, track)
            } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Some playlists could not be checked." }
        }
    }
    fun save() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                for ((id, add) in changes.toMap()) {
                    if (id == LIKES) {
                        AppGraph.library.setLiked(track, add)
                        check(AppGraph.library.isLiked(track.id) == add)
                    } else if (add) {
                        val result = AppGraph.playlistActions.addToPlaylist(id, listOf(track))
                        check(result is AddToPlaylistResult.Added || result is AddToPlaylistResult.AlreadyInList)
                    } else {
                        check(AppGraph.playlistActions.removeFromPlaylist(id, requireNotNull(known.getValue(id).value).take(1)) == RemoveTracksResult.Removed)
                    }
                    changes.remove(id)
                    known.getValue(id).value = if (add) null else emptyList()
                }
                dismiss()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Save incomplete. Reopen to check changes." }
            finally { busy = false }
        }
    }
    ModalBottomSheet(sheetGesturesEnabled = false, dragHandle = null, onDismissRequest = { if (!busy) dismiss() }, containerColor = ShadeTheme.extras.surface1,
        contentColor = ShadeTheme.extras.text1, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true,
            confirmValueChange = { !busy || it != SheetValue.Hidden })) {
        Column(Modifier.fillMaxHeight(.94f).padding(horizontal = 16.dp).imePadding()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = dismiss, enabled = !busy) { Text("Cancel", color = ShadeTheme.extras.text1) }
                TextButton(onClick = ::save, enabled = !busy) { Text("Done", color = ShadeTheme.extras.text1) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Saved in", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 20.sp)
                TextButton(enabled = !busy && changes.isEmpty(), onClick = { dismiss(); nav.showNewPlaylist(listOf(track)) }) {
                    Text("New playlist", color = green)
                }
            }
            if (error.isNotEmpty()) Text(error, color = ShadeTheme.extras.text2)
            @Composable fun target(p: Playlist) {
                val entries = known.getValue(p.id).value
                val saved = !entries.isNullOrEmpty()
                val checked = changes[p.id] ?: saved
                Row(Modifier.fillMaxWidth().height(66.dp).clickable(enabled = !busy && entries != null) {
                    if (checked != saved) changes.remove(p.id) else changes[p.id] = !checked
                }, verticalAlignment = Alignment.CenterVertically) {
                    if (p.id == LIKES) Box(Modifier.size(48.dp).background(Color(0xff6441ef), RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
                        ShadeIcon(R.drawable.ic_heart_filled, null, tint = Color.White)
                    } else Artwork(p.images, 48.dp, kind = ArtworkKind.Playlist)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 16.sp)
                        if (p.countKnown) Text("${p.totalTracks} songs", color = ShadeTheme.extras.text2, fontSize = 13.sp)
                    }
                    if (entries == null) Text("…") else Box(Modifier.size(24.dp).background(if (checked) green else Color.DarkGray, CircleShape), contentAlignment = Alignment.Center) {
                        ShadeIcon(if (checked) R.drawable.ic_check else R.drawable.ic_plus, if (checked) "Selected" else "Select",
                            tint = if (checked) ShadeTheme.accent.onAccent else Color.White, size = 18.dp)
                    }
                }
            }
            val results = remember(targets, query, sorted) {
                val matches = targets.filter { it.name.contains(query, true) }
                if (sorted) matches.sortedBy { it.name.lowercase() } else matches
            }
            LazyColumn(Modifier.weight(1f)) {
                item("filter") {
                    Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextField(query, { query = it }, Modifier.weight(1f), placeholder = { Text("Find playlist") }, singleLine = true)
                        TextButton(onClick = { sorted = !sorted }) { Text(if (sorted) "A–Z" else "Sort") }
                    }
                }
                items(results, key = { "playlist:" + it.id }, contentType = { "playlist" }) { target(it) }
            }
            Button(onClick = ::save, enabled = !busy, modifier = Modifier.align(Alignment.CenterHorizontally).padding(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = green, contentColor = ShadeTheme.accent.onAccent)) {
                Text(if (busy) "Saving…" else "Done", fontWeight = FontWeight.Bold)
            }
        }
    }
}
