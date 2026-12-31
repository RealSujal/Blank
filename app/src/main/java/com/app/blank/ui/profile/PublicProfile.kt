package com.app.blank.ui.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.app.blank.AppGraph
import com.app.blank.library.Destination
import com.app.blank.spotify.SpJson.at
import com.app.blank.spotify.SpJson.arr
import com.app.blank.spotify.SpJson.str
import com.app.blank.ui.components.*
import com.app.blank.ui.nav.Screen
import com.app.blank.catalog.ProfileHit
import com.app.blank.R
import com.app.blank.spotify.SpJson.integer
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import com.app.blank.ui.nav.LocalNavigator
import com.app.blank.ui.settings.openUrl
import com.app.blank.ui.theme.ShadeTheme
import kotlinx.serialization.json.JsonElement

internal fun spotifyUserUrl(id: String) = "https://open.spotify.com/user/" + android.net.Uri.encode(id)


private fun photo(row: JsonElement?): String {
    val raw = str(row,"image_url").ifEmpty { str(row,"imageUrl") }
    return when {
        raw.startsWith("https://") -> raw
        raw.startsWith("spotify:image:") -> "https://i.scdn.co/image/" + raw.substringAfterLast(':')
        raw.startsWith("spotify:mosaic:") -> "https://mosaic.scdn.co/300/" + raw.removePrefix("spotify:mosaic:").replace(":","")
        else -> ""
    }
}

@Composable
internal fun PersonRow(person: ProfileHit, click: () -> Unit) {
    val x = ShadeTheme.extras
    var url by remember(person) { mutableStateOf(person.photo) }
    LaunchedEffect(person) {
        if (url.isEmpty()) {
            delay(350)
            try { url = photo(AppGraph.session.api.publicProfile(person.id,"playlists")) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* initials */ }
        }
    }
    Row(Modifier.fillMaxWidth().clickable(onClick=click).padding(18.dp,9.dp),
        verticalAlignment=Alignment.CenterVertically) {
        ProfileAvatar(url,person.name,size=58.dp)
        Column(Modifier.padding(start=14.dp)) {
            Text(person.name,color=x.text1,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text("Profile",color=x.text2,fontSize=13.sp)
        }
    }
}

@Composable
internal fun PublicProfile(screen: Screen.Listener, padding: PaddingValues) {
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val x = ShadeTheme.extras
    val id = screen.id
    val me by AppGraph.session.profile.collectAsState()
    val own = me.username == id && id.isNotBlank()
    val overview = screen.section == "overview"
    val sections = listOf("playlists","followers","following")
    val pages = remember(screen) { mutableStateMapOf<String,JsonElement>() }
    val errors = remember(screen) { mutableStateMapOf<String,Boolean>() }
    LaunchedEffect(screen) {
        sections.filter { overview || it == screen.section }.forEach { key ->
            launch {
                try { pages[key] = AppGraph.session.api.publicProfile(id,key) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { errors[key] = true }
            }
        }
    }
    val info = pages["playlists"]
    val name = str(info,"name").ifBlank { if (own) me.name else id }
    val url = photo(info).ifEmpty { if (own) me.imageUrl else "" }
    val tint by com.app.blank.ui.theme.rememberArtworkAccent(url)
    val accent = tint ?: ShadeTheme.accent.accent
    val stats by produceState<com.app.blank.stats.StatsSummary?>(null,screen,own) {
        if (own && overview) value = withContext(Dispatchers.Default) {
            AppGraph.stats.summarize(com.app.blank.stats.StatsPeriod.Month,5,0)
        }
    }
    LaunchedEffect(stats) { stats?.let { AppGraph.statsArtwork.fetchArtistImages(it.topArtists.map { a -> a.artist.id }) } }
    val artVersion by AppGraph.statsArtwork.version.collectAsState()
    LazyColumn(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(accent.copy(alpha=.34f),Color.Transparent),endY=1100f))
        .statusBarsPadding(),contentPadding=PaddingValues(start=18.dp,end=18.dp,bottom=padding.calculateBottomPadding()+32.dp)) {
        item {
            Row(verticalAlignment=Alignment.CenterVertically) {
                ShadeIconButton(R.drawable.ic_arrow_back,"Back",nav::back,tint=x.text1,size=48.dp)
                if (!overview) Text(screen.section.replaceFirstChar { it.uppercase() },color=x.text1,style=MaterialTheme.typography.titleLarge)
            }
        }
        if (overview) item {
            Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.padding(vertical=14.dp)) {
                ProfileAvatar(url,name,size=104.dp)
                Column(Modifier.padding(start=16.dp)) {
                    Text("Profile",color=x.text2,fontSize=13.sp)
                    Text(name,fontSize=30.sp,lineHeight=34.sp,fontWeight=FontWeight.Black,color=x.text1,maxLines=2,overflow=TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceAround) {
                sections.forEach { key ->
                    val count = integer(info,if(key=="playlists") "public_playlists_count" else key+"_count",-1)
                    Column(Modifier.clickable { nav.navigate(Screen.Listener(id,key)) }.padding(vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        val total = when {
                            count >= 0 -> "%,d".format(count)
                            key == "playlists" && info != null -> {
                                val n = arr(at(info,"public_playlists")).size
                                if (n >= 50) "50+" else n.toString()
                            }
                            else -> "—"
                        }
                        Text(total,fontWeight=FontWeight.Bold,color=x.text1)
                        Text(key.replaceFirstChar { it.uppercase() },color=x.text2,fontSize=12.sp)
                    }
                }
            }
            OutlinedButton(onClick={ openUrl(context,spotifyUserUrl(id)) }) {
                Text(if(own) "Edit profile in Spotify" else "Open in Spotify",color=x.text1)
            }
        }
        if (own && overview) stats?.let { summary ->
            if (summary.topArtists.isNotEmpty()) item {
                Heading("Top artists")
                LazyRow(horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                    items(summary.topArtists) { entry ->
                        val a = entry.artist
                        Column(Modifier.width(112.dp).clickable(enabled=a.id.isNotBlank()) { nav.open(Destination.Artist(a.id)) }) {
                            Artwork(remember(a,artVersion) { AppGraph.statsArtwork.artistImages(a) },112.dp,kind=ArtworkKind.Artist)
                            Text(a.name,color=x.text1,maxLines=2,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if(summary.topTracks.isNotEmpty()) item { Heading("Top tracks") }
            items(summary.topTracks) { entry ->
                val t = entry.track
                Row(Modifier.fillMaxWidth().clickable { nav.showTrackMenu(listOf(t)) }.padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                    Artwork(t.album.images,48.dp)
                    Column(Modifier.padding(start=12.dp)) {
                        Text(t.name,color=x.text1,maxLines=1,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Bold)
                        Text(t.artistLine,color=x.text2,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
            }
        }
        sections.filter { overview || it==screen.section }.forEach { key ->
            val playlist = key=="playlists"
            val rows = arr(at(pages[key],if(playlist) "public_playlists" else "profiles")).filter {
                str(it,"uri").substringBeforeLast(':') in setOf("spotify:user","spotify:artist","spotify:playlist")
            }
            if (overview) item {
                Row(Modifier.fillMaxWidth().clickable { nav.navigate(Screen.Listener(id,key)) }.padding(top=24.dp,bottom=12.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                    Text(if(playlist) "Public playlists" else key.replaceFirstChar { it.uppercase() },color=x.text1,fontWeight=FontWeight.Bold,fontSize=20.sp)
                    Text("See all",color=x.text2,fontSize=13.sp)
                }
            }
            when {
                errors[key]==true -> item { Text("Couldn’t load "+key,color=x.text2) }
                pages[key]==null -> item { LinearProgressIndicator() }
                rows.isEmpty() -> item { Text("No public entries available",color=x.text2) }
                overview -> item {
                    LazyRow(horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                        items(rows.take(8)) { ProfileEntry(it,true) }
                    }
                }
                else -> items(rows) { ProfileEntry(it,false) }
            }
        }
    }
}

@Composable
private fun Heading(title:String) {
    Text(title,Modifier.padding(top=22.dp),fontSize=21.sp,fontWeight=FontWeight.Bold,color=ShadeTheme.extras.text1)
    Text("Last 30 days · Only visible to you",Modifier.padding(bottom=12.dp),fontSize=13.sp,color=ShadeTheme.extras.text2)
}

@Composable
private fun ProfileEntry(row:JsonElement, tile:Boolean) {
    val nav = LocalNavigator.current
    val uri = str(row,"uri")
    val playlist = uri.startsWith("spotify:playlist:")
    val name = str(row,"name").ifBlank { uri.substringAfterLast(':') }
    val size = if(!tile) 56.dp else if(playlist) 140.dp else 112.dp
    val mod = (if(tile) Modifier.width(size) else Modifier.fillMaxWidth()).clickable {
        when {
            playlist -> nav.open(Destination.Playlist(uri))
            uri.startsWith("spotify:artist:") -> nav.open(Destination.Artist(uri))
            else -> nav.navigate(Screen.Listener(uri.substringAfterLast(':')))
        }
    }
    val cover: @Composable () -> Unit = {
        if(playlist) Artwork(photo(row),size=size,kind=ArtworkKind.Playlist)
        else ProfileAvatar(photo(row),name,size=size)
    }
    val label: @Composable () -> Unit = {
        Column {
            Text(name,color=ShadeTheme.extras.text1,maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.SemiBold)
            val count = integer(row,"followers_count",-1)
            if(count>=0) Text("%,d followers".format(count),color=ShadeTheme.extras.text2,fontSize=12.sp)
        }
    }
    if(tile) Column(mod,verticalArrangement=Arrangement.spacedBy(8.dp)) { cover(); label() }
    else Row(mod.padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) { cover(); Spacer(Modifier.width(14.dp)); label() }
}
