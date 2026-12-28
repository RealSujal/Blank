package com.app.shadetube.ui.home

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.app.shadetube.AppGraph
import com.app.shadetube.R
import com.app.shadetube.library.*
import com.app.shadetube.library.Card
import com.app.shadetube.ui.components.*
import com.app.shadetube.ui.library.OfflineCandidate
import com.app.shadetube.ui.nav.LocalNavigator
import com.app.shadetube.ui.nav.Screen

internal val LocalCardMenu = staticCompositionLocalOf<((Card) -> Unit)?> { null }

@Composable
internal fun HomeMenus(content: @Composable () -> Unit) {
    val nav = LocalNavigator.current
    var selected by remember { mutableStateOf<Card?>(null) }
    val show: (Card) -> Unit = remember(nav) {
        { c -> c.track?.let { nav.showTrackMenu(listOf(it)) } ?: run { selected = c } }
    }
    CompositionLocalProvider(LocalCardMenu provides show, content = content)
    selected?.let { key(it) { CardActions(it) { selected = null } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CardActions(card: Card, close: () -> Unit) {
    val nav = LocalNavigator.current
    val ctx = LocalContext.current
    val title = cardTitle(card)
    val scope = rememberCoroutineScope()
    val d = card.destination
    val controller = remember(d) {
        when (d) {
            is Destination.Album -> CollectionController(CollectionKind.Album, d.id, AppGraph.collections, scope)
            is Destination.Playlist -> CollectionController(CollectionKind.Playlist, d.id, AppGraph.collections, scope)
            Destination.Liked -> CollectionController(CollectionKind.Liked, "", AppGraph.collections, scope)
            else -> null
        }
    }
    LaunchedEffect(controller) { controller?.start() }
    val state = controller?.state?.collectAsState()?.value
    val menu = controller?.menu()
    val link = if (d is Destination.Artist) WebLinks.artist(d.id) else menu?.copyLink.orEmpty()
    fun action(block: () -> Unit): () -> Unit = { close(); block() }
    ShadeBottomSheet(onDismissRequest = close) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            CardCover(card, 48.dp)
            Column(Modifier.padding(start = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                cardSubtitle(card.subtitle)?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        SheetDivider()
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (link.isNotEmpty()) SheetMenuRow(R.drawable.ic_share, "Share", action {
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, link), title))
            })
            if (controller != null && state?.header != null && menu != null) {
                if (d is Destination.Album) SheetMenuRow(
                    if (state.savedAlbum) R.drawable.ic_heart_filled else R.drawable.ic_heart,
                    if (state.savedAlbum) "Remove from Your Library" else "Add to Your Library",
                    action {
                        if (controller.toggleSavedAlbum() == SaveAlbumResult.OnlySpotifyAlbums)
                            nav.message("Only Spotify albums can be saved")
                    })
                val off = menu.offline
                val candidate = OfflineCandidate(off.kind, off.id, off.name, off.images)
                if (!AppGraph.sync.isSynced(candidate.ruleId))
                    SheetMenuRow(R.drawable.ic_download, "Download", action { AppGraph.sync.enable(candidate.target()) })
                if (menu.artistId.isNotEmpty()) SheetMenuRow(R.drawable.ic_artist, "Go to artist",
                    action { nav.navigate(Screen.Artist(menu.artistId)) })
                val tracks = state.rows.filterNot { it.recommended }
                if (tracks.isNotEmpty() && state.loadingRows == 0) {
                    SheetMenuRow(R.drawable.ic_add_to_queue, "Add to Queue", action {
                        AppGraph.playerControls.enqueue(tracks)
                        nav.message(ctx.getString(R.string.snackbar_added_to_queue))
                    })
                    if (menu.radioSeed.isNotEmpty()) SheetMenuRow(R.drawable.ic_radio,
                        if (d is Destination.Album) "Go to album radio" else "Start radio",
                        action { AppGraph.radio.startRadio(menu.radioSeed, title) })
                    SheetMenuRow(R.drawable.ic_playlist, "Add to playlist", action { nav.showAddToPlaylist(tracks) })
                }
            }
            if (state?.status == CollectionStatus.Loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            SheetMenuRow(if (d is Destination.Artist) R.drawable.ic_artist else R.drawable.ic_playlist,
                when (d) {
                    is Destination.Artist -> "Go to artist"
                    is Destination.Album -> "Go to album"
                    else -> "Open playlist"
                }, action { nav.open(d) })
            Spacer(Modifier.height(16.dp))
        }
    }
}
