package com.app.blank.ui.search

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import com.app.blank.ui.components.gridColumns
import com.app.blank.ui.nav.ScrollToTopEffect
import com.app.blank.ui.nav.Tab as NavTab
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import kotlinx.coroutines.sync.withPermit
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.app.blank.R
import com.app.blank.catalog.Album
import com.app.blank.catalog.Artist
import com.app.blank.catalog.ArtistRef
import com.app.blank.catalog.Playlist
import com.app.blank.catalog.SearchResults
import com.app.blank.catalog.Track
import com.app.blank.library.Card
import com.app.blank.library.CardPlaceholder
import com.app.blank.library.Destination
import com.app.blank.library.Genre
import com.app.blank.library.HomeRepository
import com.app.blank.library.LibraryBrowser
import com.app.blank.library.LinkHint
import com.app.blank.library.SearchInput
import com.app.blank.library.SearchRepository
import com.app.blank.links.LinkService
import com.app.blank.links.LinkVerb
import com.app.blank.podcasts.DirectoryEntry
import com.app.blank.ui.components.Artwork
import com.app.blank.ui.components.ArtworkKind
import com.app.blank.ui.components.EmptyState
import com.app.blank.ui.components.ErrorState
import com.app.blank.ui.components.SearchField
import com.app.blank.ui.components.SectionHeader
import com.app.blank.ui.components.ShadeIcon
import com.app.blank.ui.components.ShadeIconButton
import com.app.blank.ui.components.ShadeTextButton
import com.app.blank.ui.components.ShadeTopBar
import com.app.blank.ui.components.SmallPillButton
import com.app.blank.ui.components.SourceBadge
import com.app.blank.ui.components.TrackListSkeleton
import com.app.blank.ui.components.TrackRow
import com.app.blank.ui.home.CardListRow
import com.app.blank.ui.home.CardStrip
import com.app.blank.ui.home.NowPlayingState
import com.app.blank.ui.home.stripKey
import com.app.blank.ui.nav.LocalNavigator
import com.app.blank.ui.nav.Screen
import com.app.blank.ui.nav.TrackMenuContext
import com.app.blank.ui.theme.ShadeMono
import com.app.blank.ui.theme.ShadeTheme
import com.app.blank.ui.theme.BlankThemeOf

@Composable
fun SearchScreen(contentPadding: PaddingValues) {
    val vm: SearchViewModel = viewModel()
    val nav = LocalNavigator.current
    LaunchedEffect(nav.pendingSearch) {
        val query = nav.pendingSearch ?: return@LaunchedEffect
        vm.closeGenre()
        vm.onTextChange(query)
        if (query.startsWith("https://open.spotify.com/")) vm.submit()
        vm.selectTab(SearchResultTab.All)
        nav.pendingSearch = null
    }
    val context = LocalContext.current
    val localRes = LocalResources.current
    val state by vm.state.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val now by vm.nowPlaying.collectAsStateWithLifecycle()

    LaunchedEffect(vm, nav) {
        vm.events.collect { e ->
            when (e) {
                is SearchEvent.Navigate -> nav.navigate(e.screen)
                SearchEvent.Login -> nav.startSpotifyLogin()
                is SearchEvent.Message -> nav.message(localRes.getString(e.text))
            }
        }
    }
    BackHandler(enabled = state.genre != null) { vm.closeGenre() }

    val actions = remember(vm, nav) {
        SearchActions(
            onText = vm::onTextChange,
            onSubmit = vm::submit,
            onFocus = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val text = runCatching { cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString() }.getOrNull()
                vm.onClipboard(text)
            },
            onRecent = vm::searchRecent,
            onRemoveRecent = vm::removeRecent,
            onClearRecent = vm::clearRecent,
            onGenre = vm::openGenre,
            more = vm::more, signedIn = com.app.blank.AppGraph.account.loggedIn,
            onCloseGenre = vm::closeGenre,
            onTab = vm::selectTab,
            onRetry = vm::retry,
            onActivateLink = vm::activate,
            onClipboardUse = { vm.onTextChange(it.text) },
            onDismissClipboard = vm::dismissClipboard,
            onPlayTrack = vm::playTrack,
            onTrackMore = { nav.showTrackMenu(listOf(it), TrackMenuContext()) },
            onOpen = { d ->
                vm.rememberQuery()
                nav.open(d)
            },
            onOpenGenreCard = { nav.open(it) },
            onPodcast = { p ->
                vm.rememberQuery()
                nav.navigate(Screen.PodcastShow(p.feedUrl.ifEmpty { p.appleId }))
            },
        )
    }
    SearchContent(state, recent, now, actions, contentPadding)
}

class SearchActions(
    val onText: (String) -> Unit = {},
    val onSubmit: () -> Unit = {},
    val onFocus: () -> Unit = {},
    val onRecent: (String) -> Unit = {},
    val onRemoveRecent: (String) -> Unit = {},
    val onClearRecent: () -> Unit = {},
    val more: (ResultsState.Ready, SearchResultTab) -> Unit = { _, _ -> },
    val signedIn: Boolean = false,
    val onGenre: (Genre) -> Unit = {},
    val onCloseGenre: () -> Unit = {},
    val onTab: (SearchResultTab) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onActivateLink: (LinkHint) -> Unit = {},
    val onClipboardUse: (ClipboardLink) -> Unit = {},
    val onDismissClipboard: () -> Unit = {},
    val onPlayTrack: (Int) -> Unit = {},
    val onTrackMore: (Track) -> Unit = {},
    val onOpen: (Destination) -> Unit = {},
    val onOpenGenreCard: (Destination) -> Unit = {},
    val onPodcast: (DirectoryEntry) -> Unit = {},
)

@Composable
fun SearchContent(
    state: SearchUiState,
    recent: List<String>,
    now: NowPlayingState,
    a: SearchActions,
    contentPadding: PaddingValues,
) {
    val x = ShadeTheme.extras
    val bottom = contentPadding.calculateBottomPadding() + 24.dp
    var category by androidx.compose.runtime.saveable.rememberSaveable(state.text) { mutableStateOf("") }
    if (category.isNotEmpty()) {
        BrowsePage(category, bottom, a) { category = "" }
        return
    }
    val genre = state.genre
    if (genre != null) {
        GenreContent(genre, a, bottom)
        return
    }
    val focus = LocalFocusManager.current
    var typing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { focus.clearFocus(force = true) }
    val searchTint = ShadeTheme.accent.accent.copy(alpha = if (state.text.isBlank()) 0f else .15f)
    Column(Modifier.fillMaxSize().background(x.surface0)
        .background(androidx.compose.ui.graphics.Brush.verticalGradient(
            0f to searchTint, .23f to searchTint, .83f to Color.Transparent))
        .statusBarsPadding()) {
        Text(
            stringResource(R.string.nav_search),
            Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 12.dp),
            style = MaterialTheme.typography.headlineLarge, color = x.text1, maxLines = 1,
        )
        // Sticky 52dp search field.
        SearchField(
            query = state.text,
            hint = "What do you want to listen to?", bright = !typing && state.text.isEmpty(),
            onQueryChange = a.onText,
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .onFocusChanged { typing = it.hasFocus; if (it.hasFocus && state.text.isEmpty()) a.onFocus() },
            onSearch = {
                a.onSubmit()
                focus.clearFocus()
            },
        )
        Spacer(Modifier.height(12.dp))
        if (typing && state.text.isNotBlank() && state.input !is SearchInput.LinkFound) {
            val plays by com.app.blank.AppGraph.library.history.collectAsStateWithLifecycle()
            val suggestions = remember(state.text, plays, recent, state.results) {
                com.app.blank.library.completions(state.text, recent, plays.take(40).map { it.track },
                    (state.results as? ResultsState.Ready)?.results)
            }
            if (suggestions.isNotEmpty()) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(suggestions, key = { it }) { term ->
                    Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(x.surface2)
                        .clickable { focus.clearFocus(); a.onRecent(term) }.padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center) {
                        Text(term, color = x.text1, style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        when (val input = state.input) {
            is SearchInput.LinkFound -> LazyColumn(state = rememberTopScrollingList(), contentPadding = PaddingValues(bottom = bottom)) {
                item { LinkCard(input.hint, state.linkBusy, a.onActivateLink, Modifier.padding(horizontal = 20.dp)) }
            }
            SearchInput.Browse -> BrowseContent(state, if (typing) recent else emptyList(), a, bottom) { category = it }
            else -> ResultsContent(state, now, a, bottom)
        }
    }
}

/** A list state of the Search tab root that scrolls to the top when the selected Search tab is tapped again. */
@Composable
private fun rememberTopScrollingList(): androidx.compose.foundation.lazy.LazyListState {
    val state = rememberLazyListState()
    ScrollToTopEffect(NavTab.Search, state)
    return state
}

// ------------------------------------------------------------------ browse (empty box)

@Composable
private fun BrowseContent(state: SearchUiState, recent: List<String>, a: SearchActions, bottom: androidx.compose.ui.unit.Dp, open: (String) -> Unit) {
    val x = ShadeTheme.extras
    val genres = SearchRepository.genres
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // 2 genre columns on phones, up to 4 on wide windows.
        val columns = gridColumns(maxWidth, minTile = 200.dp, max = 4)
        val tileW = (maxWidth - 40.dp - 12.dp * (columns - 1)) / columns
        LazyColumn(Modifier.fillMaxSize(), state = rememberTopScrollingList(), contentPadding = PaddingValues(bottom = bottom)) {
            state.clipboard?.let { clip ->
                item(key = "clipboard") {
                    LinkCard(
                        clip.hint, state.linkBusy, a.onActivateLink, Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        header = stringResource(R.string.search_clipboard_link), onDismiss = a.onDismissClipboard,
                    )
                }
            }
            if (recent.isNotEmpty()) {
                item(key = "recent-h") {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.search_recent), Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium, color = x.text1,
                        )
                        ShadeTextButton(stringResource(R.string.search_clear_recent), a.onClearRecent, color = x.text2)
                    }
                }
                items(recent, key = { "r:$it" }) { q ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Button) { a.onRecent(q) }
                            .padding(start = 20.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ShadeIcon(R.drawable.ic_history, null, tint = x.text2, size = 20.dp)
                        Spacer(Modifier.width(16.dp))
                        Text(q, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = x.text1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        ShadeIconButton(
                            R.drawable.ic_close, stringResource(R.string.search_remove_recent_cd, q), { a.onRemoveRecent(q) },
                            iconSize = 20.dp,
                        )
                    }
                }
            }
            if (a.signedIn) {
                browseGrid(open)
            } else {
            item(key = "genres-h") {
                SectionHeader(
                    stringResource(R.string.search_browse), Modifier.padding(top = 20.dp),
                    subtitle = stringResource(R.string.search_browse_sub),
                )
            }
            items(genres.chunked(columns), key = { "g:" + it.first().key.name }) { row ->
                Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { g -> GenreTile(g, { a.onGenre(g) }, Modifier.width(tileW)) }
                }
            }
            }
        }
    }
}

@Composable
fun genreTitle(key: Genre.Key): String = stringResource(
    when (key) {
        Genre.Key.TurkishPop -> R.string.search_genre_turkish_pop
        Genre.Key.AnatolianRock -> R.string.search_genre_anatolian_rock
        Genre.Key.Arabesque -> R.string.search_genre_arabesque
        Genre.Key.TurkishFolk -> R.string.search_genre_turkish_folk
        Genre.Key.Rock -> R.string.search_genre_rock
        Genre.Key.HipHop -> R.string.search_genre_hiphop
        Genre.Key.Electronic -> R.string.search_genre_electronic
        Genre.Key.Jazz -> R.string.search_genre_jazz
        Genre.Key.Classical -> R.string.search_genre_classical
        Genre.Key.Metal -> R.string.search_genre_metal
        Genre.Key.Indie -> R.string.search_genre_indie
        Genre.Key.RnB -> R.string.search_genre_rnb
        Genre.Key.LoFi -> R.string.search_genre_lofi
        Genre.Key.Ambient -> R.string.search_genre_ambient
        Genre.Key.Soul -> R.string.search_genre_soul
        Genre.Key.Blues -> R.string.search_genre_blues
    },
)

/** Genre tile (SCREENS 4): 96 high, title top-left, a cover placeholder turned 40° in the bottom-right corner. */
@Composable
private fun GenreTile(g: Genre, onClick: () -> Unit, modifier: Modifier) {
    val x = ShadeTheme.extras
    val tint = Color(0xFF000000 or g.color.toLong())
    val bg = if (x.isDark) tint else x.surface2
    Box(
        modifier
            .height(96.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(bg)
            .border(1.dp, x.surface3, RoundedCornerShape(2.dp))
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 14.dp, y = 10.dp)
                .rotate(40f)
                .size(64.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (x.isDark) x.surface3 else tint.copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center,
        ) { ShadeIcon(R.drawable.ic_music_note, null, tint = x.text3, size = 28.dp) }
        Text(
            genreTitle(g.key), Modifier.padding(12.dp).fillMaxWidth(0.8f),
            style = MaterialTheme.typography.titleMedium, color = x.text1, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun GenreContent(g: GenreState, a: SearchActions, bottom: androidx.compose.ui.unit.Dp) {
    val x = ShadeTheme.extras
    Column(Modifier.fillMaxSize().background(x.surface0).statusBarsPadding()) {
        ShadeTopBar(onNavigate = a.onCloseGenre, title = genreTitle(g.genre.key))
        when (val r = g.results) {
            GenreResults.Loading -> TrackListSkeleton(Modifier.padding(top = 8.dp))
            GenreResults.Error -> ErrorState(onRetry = { a.onGenre(g.genre) }, modifier = Modifier.padding(top = 48.dp))
            is GenreResults.Ready -> {
                val artists = remember(r) { r.results.artists.map { LibraryBrowser.browseArtistCard(it) } }
                val albums = remember(r) { r.results.albums.map { LibraryBrowser.browseAlbumCard(it) } }
                if (artists.isEmpty() && albums.isEmpty()) {
                    EmptyState(R.drawable.ic_search, stringResource(R.string.search_genre_empty), null, Modifier.padding(top = 48.dp))
                } else {
                    LazyColumn(Modifier.fillMaxSize(), state = rememberTopScrollingList(), contentPadding = PaddingValues(bottom = bottom)) {
                        if (artists.isNotEmpty()) {
                            item { SectionHeader(stringResource(R.string.search_tab_artists), Modifier.padding(top = 8.dp)) }
                            item { CardStrip(artists, 96.dp, { a.onOpenGenreCard(it.destination) }) }
                        }
                        if (albums.isNotEmpty()) {
                            item { SectionHeader(stringResource(R.string.search_tab_albums), Modifier.padding(top = 24.dp)) }
                            items(albums.size, key = { stripKey(albums[it], it) }) { i ->
                                CardListRow(albums[i], { a.onOpenGenreCard(albums[i].destination) })
                            }
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ link card

@Composable
private fun verbText(v: LinkVerb?): String = when (v) {
    LinkVerb.PlaySong -> stringResource(R.string.search_link_verb_play_song)
    LinkVerb.PlayVideoAsSong -> stringResource(R.string.search_link_verb_play_video)
    LinkVerb.ImportPlaylist -> stringResource(R.string.search_link_verb_import)
    LinkVerb.OpenAlbum -> stringResource(R.string.search_link_verb_open_album)
    LinkVerb.OpenPlaylist -> stringResource(R.string.search_link_verb_open_playlist)
    LinkVerb.OpenArtist -> stringResource(R.string.search_link_verb_open_artist)
    null -> stringResource(R.string.search_link_unsupported_title)
}

/** "Link algılandı" card (SCREENS 4): surface2, 12 corners; source badge + what opening does + "Aç" / "Çal" pill 36. */
@Composable
fun LinkCard(
    hint: LinkHint,
    busy: Boolean,
    onActivate: (LinkHint) -> Unit,
    modifier: Modifier = Modifier,
    header: String = stringResource(R.string.search_link_detected),
    onDismiss: (() -> Unit)? = null,
) {
    val x = ShadeTheme.extras
    val service = when (hint.link.service) {
        LinkService.Spotify -> "Spotify"
        LinkService.YouTube -> "YouTube"
        LinkService.MusicBrainz -> "MusicBrainz"
        LinkService.None -> stringResource(R.string.search_link_generic)
    }
    val (title, body) = when (hint.state) {
        LinkHint.State.Unsupported -> stringResource(R.string.search_link_unsupported_title) to stringResource(R.string.search_link_unsupported_body)
        LinkHint.State.Connect -> stringResource(R.string.search_link_connect_title) to stringResource(R.string.search_link_connect_body, verbText(hint.verb))
        LinkHint.State.Open -> verbText(hint.verb) to null
    }
    val button = when {
        hint.state == LinkHint.State.Connect -> stringResource(R.string.search_link_connect)
        hint.verb == LinkVerb.PlaySong || hint.verb == LinkVerb.PlayVideoAsSong -> stringResource(R.string.search_link_play)
        hint.verb == LinkVerb.ImportPlaylist -> stringResource(R.string.library_import)
        else -> stringResource(R.string.search_link_open)
    }
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(2.dp))
            .background(x.surface2)
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                header.uppercase(com.app.blank.ui.home.uiLocale()), Modifier.weight(1f),
                style = ShadeMono.overline, color = x.text3, maxLines = 1,
            )
            if (onDismiss != null) {
                ShadeIconButton(R.drawable.ic_close, stringResource(R.string.common_close_cd), onDismiss, iconSize = 18.dp, size = 32.dp)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SourceBadge(service)
                Spacer(Modifier.height(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, color = x.text1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (body != null) {
                    Text(body, style = MaterialTheme.typography.bodySmall, color = x.text2, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            if (hint.activatable) {
                Spacer(Modifier.width(12.dp))
                SmallPillButton(button, { onActivate(hint) }, Modifier.padding(end = 8.dp), primary = true, enabled = !busy)
            }
        }
    }
}

// ------------------------------------------------------------------ results

@Composable
private fun ResultsContent(state: SearchUiState, now: NowPlayingState, a: SearchActions, bottom: androidx.compose.ui.unit.Dp) {
    val x = ShadeTheme.extras
    when (val r = state.results) {
        ResultsState.Idle -> Unit
        is ResultsState.Loading -> TrackListSkeleton(Modifier.padding(top = 8.dp))
        is ResultsState.Error -> ErrorState(onRetry = a.onRetry, modifier = Modifier.padding(top = 48.dp))
        is ResultsState.Ready -> {
            var profiles by remember { mutableStateOf(false) }
            val profileNav = com.app.blank.ui.nav.LocalNavigator.current
            if (r.isEmpty && !a.signedIn) {
                EmptyState(
                    R.drawable.ic_search, stringResource(R.string.search_no_results, r.query),
                    stringResource(R.string.search_no_results_body), Modifier.padding(top = 32.dp),
                )
                return
            }
            val tabs = listOf(SearchResultTab.All, SearchResultTab.Artists, SearchResultTab.Songs,
                SearchResultTab.Playlists, SearchResultTab.Albums, SearchResultTab.Podcasts)
            val accent = ShadeTheme.accent
            Column(Modifier.fillMaxSize()) {
                val focus = LocalFocusManager.current
                val filters = rememberLazyListState()
                LaunchedEffect(state.tab) {
                    val index = tabs.indexOf(state.tab)
                    if (filters.layoutInfo.visibleItemsInfo.none { it.index == index && it.offset + it.size <= filters.layoutInfo.viewportEndOffset })
                        filters.animateScrollToItem(index)
                }
                LazyRow(state = filters, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(tabs) { t ->
                        val selected = !profiles && state.tab == t
                        val shape = RoundedCornerShape(24.dp)
                        Text(if (t == SearchResultTab.All) "Top" else tabTitle(t),
                            Modifier.clip(shape).background(if (selected) accent.accent else Color.Transparent)
                                .border(1.dp, if (selected) accent.accent else x.text2.copy(alpha = .55f), shape)
                                .clickable { focus.clearFocus(); profiles = false; a.onTab(t) }.padding(horizontal = 17.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.labelLarge, color = if (selected) accent.onAccent else x.text1)
                    }
                    if (a.signedIn) item {
                        val shape = RoundedCornerShape(24.dp)
                        Text("Profiles", Modifier.clip(shape).background(if(profiles) accent.accent else Color.Transparent)
                            .border(1.dp,x.text2.copy(alpha=.55f),shape)
                            .clickable { focus.clearFocus(); profiles=true }.padding(horizontal=17.dp,vertical=10.dp),
                            color=if(profiles) accent.onAccent else x.text1,style=MaterialTheme.typography.labelLarge)
                    }
                }
                if (profiles) {
                    val people = (r.results.profiles + r.results.playlists.filter { it.ownerId.isNotBlank() && it.ownerName.contains(r.query,true) }
                        .map { com.app.blank.catalog.ProfileHit(it.ownerId,it.ownerName) }).distinctBy { it.id }
                    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=bottom)) {
                        items(people) { person ->
                            com.app.blank.ui.profile.PersonRow(person) {
                                profileNav.navigate(com.app.blank.ui.nav.Screen.Listener(person.id))
                            }
                        }
                        if (!r.loading && !r.exhausted && people.isNotEmpty()) item {
                            if (r.pageError) androidx.compose.material3.TextButton({ a.more(r, SearchResultTab.All) }) { Text("Retry") }
                            else {
                                if (r.paging) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                                else androidx.compose.material3.TextButton({ a.more(r, SearchResultTab.All) }) { Text("More profiles") }
                            }
                        }
                        val user = r.query.substringBefore('?').substringAfter("open.spotify.com/user/").removePrefix("spotify:user:").trim('/')
                        if (people.none { it.id == user } && user.matches(Regex("[A-Za-z0-9._-]{1,128}"))) item {
                            Text("Open Spotify ID · $user",Modifier.fillMaxWidth().clickable { profileNav.navigate(com.app.blank.ui.nav.Screen.Listener(user)) }.padding(20.dp),color=x.text2)
                        } else if (people.isEmpty()) item { Text("Try an exact Spotify username",Modifier.padding(20.dp),color=x.text2) }
                    }
                    return@Column
                }
                LazyColumn(Modifier.fillMaxSize(), state = androidx.compose.runtime.key(r.query, state.tab, r.results.tracks.isNotEmpty()) {
                    rememberTopScrollingList()
                }, contentPadding = PaddingValues(top = 8.dp, bottom = bottom)) {
                    val waiting = r.loading && when (state.tab) {
                        SearchResultTab.All -> false
                        SearchResultTab.Songs -> r.results.tracks.isEmpty()
                        SearchResultTab.Albums -> r.results.albums.isEmpty()
                        SearchResultTab.Artists -> r.results.artists.isEmpty()
                        SearchResultTab.Playlists -> r.results.playlists.isEmpty()
                        SearchResultTab.Podcasts -> r.podcasts.isEmpty()
                    }
                    if (waiting) item {
                        androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else when (state.tab) {
                        SearchResultTab.All -> allTab(r, now, a)
                        SearchResultTab.Songs -> songs(r.results.tracks, Int.MAX_VALUE, now, a)
                        SearchResultTab.Albums -> cardRows(albumCards(r.results.albums), a)
                        SearchResultTab.Artists -> cardRows(artistCards(r.results.artists), a)
                        SearchResultTab.Playlists -> cardRows(playlistCards(r.results.playlists), a)
                        SearchResultTab.Podcasts -> podcasts(r.podcasts, a)
                    }
                    val podcastsTab = state.tab == SearchResultTab.Podcasts
                    val canPage = if (podcastsTab) r.podcastLimit < 200 && r.podcasts.size >= r.podcastLimit
                        else a.signedIn && !r.exhausted
                    if (!r.loading && canPage) item(key = "more-results") {
                        if (r.pageError) androidx.compose.material3.TextButton({ a.more(r, state.tab) }) { Text("Retry") }
                        else {
                            LaunchedEffect(r.offset, r.podcastLimit, state.tab) { a.more(r, state.tab) }
                            androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun tabTitle(t: SearchResultTab): String = stringResource(
    when (t) {
        SearchResultTab.All -> R.string.search_tab_all
        SearchResultTab.Songs -> R.string.search_tab_songs
        SearchResultTab.Albums -> R.string.search_tab_albums
        SearchResultTab.Artists -> R.string.search_tab_artists
        SearchResultTab.Playlists -> R.string.search_tab_playlists
        SearchResultTab.Podcasts -> R.string.search_tab_podcasts
    },
)

private fun albumCards(list: List<Album>) = list.map { LibraryBrowser.browseAlbumCard(it) }
private fun artistCards(list: List<Artist>) = list.map { LibraryBrowser.browseArtistCard(it) }
internal fun playlistCards(list: List<Playlist>) = list.map { p ->
    Card(
        p.name, HomeRepository.playlistSubtitle(p.countKnown, p.totalTracks, p.ownerName), p.images,
        Destination.playlist(p.id), playable = true, placeholder = CardPlaceholder.Playlist,
    )
}

private fun LazyListScope.allTab(r: ResultsState.Ready, now: NowPlayingState, a: SearchActions) {
    val res = r.results
    val best = topMatch(r.query, res)
    val skip = best?.takeIf { it.first == SearchResultTab.Songs }?.second ?: -1
    val entity = best?.let { (tab, i) ->
        when (tab) {
            SearchResultTab.Artists -> LibraryBrowser.browseArtistCard(res.artists[i])
            SearchResultTab.Albums -> LibraryBrowser.browseAlbumCard(res.albums[i])
            SearchResultTab.Playlists -> playlistCards(listOf(res.playlists[i])).first()
            else -> null
        }
    }
    if (skip >= 0) item(key = "top-track") {
        val t = res.tracks[skip]
        TrackRow(t, isCurrent = t.id == now.trackId, isPlaying = now.playing,
            onClick = { a.onPlayTrack(skip) }, onMore = { a.onTrackMore(t) }, onLongClick = { a.onTrackMore(t) })
    }
    if (entity != null) item(key = "top-entity") {
        CardListRow(entity, { a.onOpen(entity.destination) }, trailing = {
            Text("›", color = ShadeTheme.extras.text2, style = MaterialTheme.typography.headlineSmall)
        })
    }
    val lists = playlistCards(res.playlists).filterNot { it.destination == entity?.destination }
    val featured = if (best?.first == SearchResultTab.Artists && entity != null)
        lists.filter { it.title.contains(entity.title, true) }.take(6) else emptyList()
    if (featured.isNotEmpty()) item(key = "featuring") {
        SectionHeader("Featuring " + entity?.title.orEmpty())
        CardStrip(featured, 120.dp, { a.onOpen(it.destination) })
    }
    if (res.tracks.size > (if (skip >= 0) 1 else 0)) {
        item(key = "songs-h") {
            SectionHeader(
                stringResource(R.string.search_tab_songs),
                actionLabel = if (res.tracks.size > SearchRepository.ALL_TAB_TRACKS) stringResource(R.string.home_see_all) else null,
                onAction = { a.onTab(SearchResultTab.Songs) },
            )
        }
        songs(res.tracks, 5, now, a, skip)
    }
    strip("artists", artistCards(res.artists).filterNot { it.destination == entity?.destination }, 96, R.string.search_tab_artists, SearchResultTab.Artists, a)
    strip("albums", albumCards(res.albums).filterNot { it.destination == entity?.destination }, 132, R.string.search_tab_albums, SearchResultTab.Albums, a)
    strip("playlists", lists - featured.toSet(), 132, R.string.search_tab_playlists, SearchResultTab.Playlists, a)
    if (r.podcasts.isNotEmpty()) {
        item(key = "pods-h") {
            SectionHeader(
                stringResource(R.string.search_tab_podcasts), Modifier.padding(top = 24.dp),
                actionLabel = stringResource(R.string.home_see_all), onAction = { a.onTab(SearchResultTab.Podcasts) },
            )
        }
        item(key = "pods-s") {
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(r.podcasts.take(12), key = { it.appleId.ifEmpty { it.feedUrl } }) { p -> PodcastTile(p, { a.onPodcast(p) }) }
            }
        }
    }
    if (res.tracks.size > 5 + (if (skip >= 0) 1 else 0)) {
        item { SectionHeader("More songs") }
        songs(res.tracks, Int.MAX_VALUE, now, a, skip, start = 5)
    }
}

private fun LazyListScope.strip(key: String, cards: List<Card>, size: Int, title: Int, tab: SearchResultTab, a: SearchActions) {
    if (cards.isEmpty()) return
    item(key = "$key-h") {
        SectionHeader(
            stringResource(title), Modifier.padding(top = 24.dp),
            actionLabel = stringResource(R.string.home_see_all), onAction = { a.onTab(tab) },
        )
    }
    item(key = "$key-s") { CardStrip(cards, size.dp, { a.onOpen(it.destination) }) }
}

private fun LazyListScope.songs(tracks: List<Track>, max: Int, now: NowPlayingState, a: SearchActions, skip: Int = -1, start: Int = 0) {
    if (tracks.isEmpty()) {
        item { EmptyState(R.drawable.ic_music_note, stringResource(R.string.search_tab_empty), null) }
        return
    }
    items(tracks.indices.filterNot { it == skip }.drop(start).take(max), key = { "t$it:" + tracks[it].id }) { i ->
        val t = tracks[i]
        TrackRow(
            t,
            isCurrent = t.id.isNotEmpty() && t.id == now.trackId,
            isPlaying = now.playing,
            onClick = { a.onPlayTrack(i) },
            onMore = { a.onTrackMore(t) },
            onLongClick = { a.onTrackMore(t) },
        )
    }
}

private fun LazyListScope.cardRows(cards: List<Card>, a: SearchActions) {
    if (cards.isEmpty()) {
        item { EmptyState(R.drawable.ic_search, stringResource(R.string.search_tab_empty), null) }
        return
    }
    items(cards.size, key = { stripKey(cards[it], it) }) { i -> CardListRow(cards[i], { a.onOpen(cards[i].destination) }) }
}

private fun LazyListScope.podcasts(list: List<DirectoryEntry>, a: SearchActions) {
    if (list.isEmpty()) {
        item { EmptyState(R.drawable.ic_podcast, stringResource(R.string.search_tab_empty), null) }
        return
    }
    items(list, key = { it.appleId.ifEmpty { it.feedUrl } }) { p ->
        val x = ShadeTheme.extras
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp)
                .clickable(role = Role.Button) { a.onPodcast(p) }
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(p.image.ifEmpty { null }, kind = ArtworkKind.Podcast, size = 56.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(p.title, style = MaterialTheme.typography.titleSmall, color = x.text1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf(p.author, p.genre).filter { it.isNotEmpty() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = x.text2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PodcastTile(p: DirectoryEntry, onClick: () -> Unit) {
    val x = ShadeTheme.extras
    Column(Modifier.width(116.dp).clip(RoundedCornerShape(2.dp)).clickable(role = Role.Button, onClick = onClick)) {
        Artwork(p.image.ifEmpty { null }, kind = ArtworkKind.Podcast, size = 116.dp)
        Spacer(Modifier.height(8.dp))
        Text(p.title, style = com.app.blank.ui.theme.ShadeTextStyles.tileTitle, color = x.text1, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (p.author.isNotEmpty()) {
            Text(p.author, style = com.app.blank.ui.theme.ShadeTextStyles.tileSubtitle, color = x.text3, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ------------------------------------------------------------------ previews

@Preview(showBackground = true, widthDp = 412, heightDp = 915)
@Composable
private fun SearchBrowsePreview() {
    BlankThemeOf {
        SearchContent(SearchUiState(), listOf("Kül & Neon", "gece sürüşü"), NowPlayingState(), SearchActions(), PaddingValues())
    }
}

@Preview(showBackground = true, widthDp = 412, heightDp = 915)
@Composable
private fun SearchResultsPreview() {
    val tracks = List(7) { i ->
        Track(id = "t$i", name = "Şarkı ${i + 1}", artists = listOf(ArtistRef("a", "Mira Tan")), durationMs = 200_000 + i * 7_000)
    }
    val results = SearchResults(
        artists = List(4) { Artist(id = "a$it", name = "Sanatçı $it", type = "Group") },
        albums = List(4) { Album(id = "al$it", name = "Albüm $it", firstReleaseDate = "2024") },
        tracks = tracks,
    )
    BlankThemeOf {
        SearchContent(
            SearchUiState(text = "mira", input = SearchInput.Query("mira"), results = ResultsState.Ready("mira", results, emptyList())),
            emptyList(), NowPlayingState(trackId = "t1", playing = true), SearchActions(), PaddingValues(),
        )
    }
}

private val groups = linkedMapOf(
    "" to listOf("Music","Podcasts","Audiobooks","Live sessions","I-Pop","Made for you"),
    "More for you" to listOf("New releases","Charts","New Year’s","Trending","Fresh finds","Discover Weekly"),
    "Genres" to listOf("Hip-Hop","Rock","Hindi","R&B","Jazz","Soul","Indie","Electronic","Punjabi","Classical","Metal","Pop"),
    "Podcasts" to listOf("Podcast charts","Arts","Comedy","Technology","News","Sports","History","Science"),
    "Moods" to listOf("Workout","Party","Study","Chill","Focus","Sleep","Romance","Travel"),
    "Explore" to listOf("Discover","Radio","Soundtracks","Disney","Netflix","Gaming","Throwback","Acoustic")
)
private val colors = listOf(0xffc60c77,0xff006451,0xff2c40a2,0xff7910ce,0xff203660,0xff855ba5,
    0xff617a08,0xffbf174d,0xff256889,0xffa45008).map { Color(it) }

private fun LazyListScope.browseGrid(open: (String) -> Unit) {
    groups.entries.forEachIndexed { index, (heading, names) ->
        if (heading.isNotEmpty()) item {
            SectionHeader(heading, Modifier.padding(top = 12.dp),
                actionLabel = if (names.size > 6) "See all" else null, onAction = { open("All $heading") })
        }
        itemsIndexed(names.take(6).chunked(2)) { row, pair ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                pair.forEachIndexed { col, title ->
                    val n = index * 6 + row * 2 + col
                    val podcast = heading == "Podcasts" || title == "Podcasts"
                    val key = if (podcast) "podcast/$title" else title
                    val cover by androidx.compose.runtime.produceState(emptyList<com.app.blank.catalog.Image>(), key) {
                        kotlinx.coroutines.delay(240)
                        value = BrowseCovers.load(key, title, podcast)
                    }
                    val size = if (index == 0) 52.dp else 74.dp
                    Box(Modifier.weight(1f).height(if (index == 0) 70.dp else 102.dp)
                        .clip(RoundedCornerShape(6.dp)).background(colors[n % colors.size]).clickable { open(title) }) {
                        Artwork(cover, size, Modifier.align(Alignment.BottomEnd)
                            .offset(x = 4.dp, y = 6.dp).rotate(25f).size(size), shape = RoundedCornerShape(3.dp))
                        Text(title, Modifier.padding(start = 9.dp, top = 8.dp, end = if (index == 0) 48.dp else 56.dp),
                            style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = if (index == 0) 2 else 3,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowsePage(title: String, bottom: androidx.compose.ui.unit.Dp, a: SearchActions, back: () -> Unit) {
    BackHandler { back() }
    val all = groups[title.removePrefix("All ")].takeIf { title.startsWith("All ") }
    val queries = when (title) {
        "Charts" -> listOf("Featured charts" to "Viral 50", "Weekly song charts" to "Top Songs", "Daily song charts" to "Top 50")
        "New Year’s" -> listOf("Countdown" to "New Year's Eve", "Party playlists" to "New Year party")
        "Made for you" -> listOf("Weekly picks" to "Discover Weekly", "Mixes" to "Daily Mix")
        "Music", "New releases" -> listOf("New releases" to "New Music Friday", "Popular now" to "Today's Top Hits")
        else -> listOf(title to title)
    }
    val sections = all ?: queries.map { it.first }
    val podcast = title == "Podcasts" || title in groups.getValue("Podcasts")
    val tint = colors[groups.values.flatten().indexOf(title).coerceAtLeast(0) % colors.size]
    Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(
        listOf(tint.copy(alpha = .65f), ShadeTheme.extras.surface0), endY = 420f)).statusBarsPadding()) {
        ShadeTopBar(onNavigate = back, title = title)
        LazyColumn(contentPadding = PaddingValues(bottom = bottom)) {
            items(sections) { label ->
                val query = queries.firstOrNull { it.first == label }?.second ?: label
                var page by remember(query) { mutableStateOf<SearchResults?>(null) }
                var pods by remember(query) { mutableStateOf<List<DirectoryEntry>>(emptyList()) }
                var failed by remember(query) { mutableStateOf(false) }
                var attempt by remember(query) { mutableStateOf(0) }
                LaunchedEffect(query, attempt) {
                    failed = false
                    try {
                        if (podcast) {
                            pods = com.app.blank.AppGraph.podcasts.search(query)
                            page = SearchResults()
                        } else page = com.app.blank.AppGraph.session.api.search(query)
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { failed = true }
                }
                Column {
                    SectionHeader(label, Modifier.padding(top = 16.dp))
                    val data = page
                    if (failed) androidx.compose.material3.TextButton({ attempt++ }) { Text("Retry") }
                    else if (data == null) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                    else if (podcast) {
                        pods.take(12).forEach { p ->
                            Text(p.title, Modifier.fillMaxWidth().clickable { a.onPodcast(p) }.padding(18.dp), color = ShadeTheme.extras.text1)
                        }
                        if (pods.isEmpty()) Text("No podcasts found", Modifier.padding(18.dp), color = ShadeTheme.extras.text2)
                    } else {
                        val cards = playlistCards(data.playlists).distinctBy { it.destination }
                        if (cards.isNotEmpty()) CardStrip(cards, 144.dp, { a.onOpen(it.destination) })
                        if (sections.size == 1 || cards.isEmpty()) {
                            if (data.albums.isNotEmpty()) {
                                SectionHeader("Releases", Modifier.padding(top = 16.dp))
                                CardStrip(albumCards(data.albums).distinctBy { it.destination }, 144.dp, { a.onOpen(it.destination) })
                            }
                            if (data.artists.isNotEmpty()) {
                                SectionHeader("Artists", Modifier.padding(top = 16.dp))
                                CardStrip(artistCards(data.artists).distinctBy { it.destination }, 110.dp, { a.onOpen(it.destination) })
                            }
                            if (cards.isEmpty() && data.albums.isEmpty() && data.artists.isEmpty())
                                Text("No results", Modifier.padding(18.dp), color = ShadeTheme.extras.text2)
                        }
                    }
                }
            }
        }
    }
}

private object BrowseCovers {
    private val slots = kotlinx.coroutines.sync.Semaphore(2)
    // Only public catalog thumbnails, keyed by the fixed set of browse tiles.
    private val cache = java.util.concurrent.ConcurrentHashMap<String, List<com.app.blank.catalog.Image>>()
    private val terms = mapOf(
        "Charts" to "Top 50 Global", "Music" to "Today's Top Hits", "Made for you" to "Daily Mix",
        "Discover" to "Discover Weekly", "New releases" to "New Music Friday", "Trending" to "Viral 50",
        "I-Pop" to "Indie India", "Radio" to "Radio Hits", "Live sessions" to "Live Sessions",
        "New Year’s" to "New Year party", "Hip-Hop" to "Hip Hop", "Study" to "Study Beats"
    )

    suspend fun load(key: String, title: String, podcast: Boolean): List<com.app.blank.catalog.Image> {
        cache[key]?.let { return it }
        return slots.withPermit {
            cache[key]?.let { return@withPermit it }
            val term = terms[title] ?: title
            try {
                val images = if (podcast) {
                    com.app.blank.AppGraph.podcasts.search(if (title == "Podcast charts") "popular podcasts" else title, limit = 5)
                        .firstOrNull { it.image.isNotBlank() }?.let { listOf(com.app.blank.catalog.Image(it.image)) }.orEmpty()
                } else {
                    val candidates = com.app.blank.AppGraph.account.search(term, 8).playlists
                    val words = term.lowercase().split(" ")
                    candidates.firstOrNull { p -> p.images.isNotEmpty() && words.all { p.name.replace('-', ' ').contains(it, true) } }?.images.orEmpty()
                }
                cache[key] = images
                images
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
        }
    }
}
