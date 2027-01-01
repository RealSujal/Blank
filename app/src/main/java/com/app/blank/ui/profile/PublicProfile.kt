package com.app.blank.ui.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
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
    val display = if (own) displayProfile(me) else null
    val name = display?.name?.ifBlank { "Spotify" } ?: str(info,"name").ifBlank { "Spotify profile" }
    val url = display?.imageUrl ?: photo(info)
    var editing by remember(id) { mutableStateOf(false) }
    if (editing && own) ProfileEditor(me) { editing = false }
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
                if (overview && own) {
                    Spacer(Modifier.weight(1f))
                    ShadeIconButton(R.drawable.ic_edit,"Edit profile",{ editing=true },tint=x.text1,size=48.dp)
                }
                if (!overview) Text(screen.section.replaceFirstChar { it.uppercase() },color=x.text1,style=MaterialTheme.typography.titleLarge)
            }
        }
        if (overview) item {
            Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.fillMaxWidth().clickable(enabled=own) { editing=true }.padding(vertical=12.dp)) {
                ProfileAvatar(url,name,size=84.dp)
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
            if (!own) OutlinedButton(onClick={ openUrl(context,spotifyUserUrl(id)) }) {
                Text("Open in Spotify",color=x.text1)
            }
        }
        if (own && overview) stats?.let { summary ->
            if (summary.topArtists.isNotEmpty()) item { Heading("Top artists") }
            items(summary.topArtists) { entry ->
                val a = entry.artist
                RankingRow(a.name, com.app.blank.ui.settings.durationText(entry.listenedMs), entry.streams,
                    { Artwork(remember(a,artVersion) { AppGraph.statsArtwork.artistImages(a) },44.dp,kind=ArtworkKind.Artist) }) {
                    if (a.id.isNotBlank()) nav.open(Destination.Artist(a.id))
                }
            }
            if(summary.topTracks.isNotEmpty()) item { Heading("Top tracks") }
            items(summary.topTracks) { entry ->
                val t = entry.track
                RankingRow(t.name,t.artistLine,entry.streams,{ Artwork(t.album.images,44.dp) }) {
                    nav.showTrackMenu(listOf(t))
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
    Text(title,Modifier.padding(top=22.dp),fontSize=18.sp,fontWeight=FontWeight.Bold,color=ShadeTheme.extras.text1)
    Text("Last 30 days · Only visible to you",Modifier.padding(bottom=12.dp),fontSize=12.sp,color=ShadeTheme.extras.text2)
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

@Composable
private fun RankingRow(title:String, subtitle:String, plays:Int, art:@Composable () -> Unit, click:()->Unit) {
    val x = ShadeTheme.extras
    Row(Modifier.fillMaxWidth().clickable(onClick=click).padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
        art()
        Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
            Text(title,color=x.text1,fontWeight=FontWeight.Bold,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(subtitle,color=x.text2,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        Text(if (plays==1) "1 play" else "$plays plays",color=x.text2,fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace,fontSize=11.sp)
    }
}

@Composable
internal fun displayProfile(profile:com.app.blank.spotify.UserProfile):com.app.blank.spotify.UserProfile {
    if (profile.username.isBlank()) return profile
    val prefs = LocalContext.current.getSharedPreferences("blank_profile",0)
    val id = profile.username
    var revision by remember(id) { mutableIntStateOf(0) }
    DisposableEffect(id,prefs) {
        val observer = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,_ -> revision++ }
        prefs.registerOnSharedPreferenceChangeListener(observer)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(observer) }
    }
    return remember(profile,revision) {
        profile.copy(name=prefs.getString("name:$id",null) ?: profile.name,
            imageUrl=prefs.getString("photo:$id",null) ?: profile.imageUrl)
    }
}

@Composable
private fun ProfileEditor(original:com.app.blank.spotify.UserProfile, close:()->Unit) {
    val current = displayProfile(original)
    val context = LocalContext.current
    val id = original.username
    var name by remember { mutableStateOf(current.name) }
    var photo by remember { mutableStateOf(current.imageUrl) }
    var error by remember { mutableStateOf(false) }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            photo = uri.toString()
            error = false
        }
    }
    AlertDialog(onDismissRequest=close,title={ Text("Edit profile") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally) {
            ProfileAvatar(photo,name,size=88.dp)
            Row {
                TextButton(onClick={ picker.launch(arrayOf("image/*")) }) { Text("Choose photo") }
                TextButton(onClick={ photo="" }) { Text("Remove") }
            }
            OutlinedTextField(name,{ name=it.take(64) },label={ Text("Display name") },singleLine=true)
            Text("Changes appear only in Blank on this device.",Modifier.padding(top=12.dp),style=MaterialTheme.typography.bodySmall)
            if (error) Text("Choose a different image.",color=MaterialTheme.colorScheme.error)
            TextButton(onClick={ openUrl(context,spotifyUserUrl(id)) }) { Text("Open Spotify profile") }
            TextButton(onClick={ name=original.name; photo=original.imageUrl }) { Text("Use Spotify details") }
        }
    },dismissButton={ TextButton(onClick=close) { Text("Cancel") } },confirmButton={
        TextButton(enabled=name.isNotBlank(),onClick={
            if (photo.startsWith("content:") && photo!=current.imageUrl) {
                try { context.contentResolver.takePersistableUriPermission(android.net.Uri.parse(photo),android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                catch (_: SecurityException) { error=true; return@TextButton }
            }
            context.getSharedPreferences("blank_profile",0).edit()
                .putString("name:$id",name.trim().takeUnless { it==original.name })
                .putString("photo:$id",photo.takeUnless { it==original.imageUrl }).apply()
            close()
        }) { Text("Save") }
    })
}
