package com.app.shadetube.ui.nowplaying

import androidx.compose.runtime.*
import androidx.compose.animation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.shadetube.AppGraph
import com.app.shadetube.R
import com.app.shadetube.catalog.Track
import com.app.shadetube.ui.theme.ShadeTheme
import com.app.shadetube.ui.components.*
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.*
import com.app.shadetube.lyrics.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.lazy.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.app.shadetube.playback.Status
import com.app.shadetube.core.SettingsStore

@Composable
internal fun LyricsStage(track: Track, url: String?, state: LyricsUi, offset: Int, vm: LyricsViewModel, close: () -> Unit, background:Color?) {
    val player = AppGraph.player
    val audio by player.facts.collectAsStateWithLifecycle()
    val source by player.source.collectAsStateWithLifecycle()
    val status by player.status.collectAsStateWithLifecycle()
    val lyrics = (state as? LyricsUi.Loaded)?.takeIf { it.trackId == track.id }?.lyrics
    val ctx = LocalContext.current
    val lastwave = lyrics?.source == Lastwave.NAME
    fun credit() {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://clashgram.org/"))) }
    }
    val ink=ShadeTheme.extras.text1
    var picking by remember(track.id) { mutableStateOf(false) }
    var selected by remember(lyrics) { mutableStateOf(setOf<Int>()) }
    var preview by remember(track.id) { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf(false) }
    val text = lyrics?.lines?.filterIndexed { i,_ -> i in selected }?.joinToString("\n") { it.text }.orEmpty()
    val controller: NowPlayingViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    var timer by remember { mutableStateOf(false) }
    val sleep by controller.sleepMinutes.collectAsStateWithLifecycle()
    if(timer) SleepSheet(sleep) {timer=false}
    val liked by controller.liked.collectAsStateWithLifecycle()
    androidx.activity.compose.BackHandler(expanded) { expanded=false }
    androidx.activity.compose.BackHandler(picking) { picking = false }
    val nav = com.app.shadetube.ui.nav.LocalNavigator.current
    val route = rememberOutputLabel()
    var devices by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val gold = ink.copy(alpha=.84f)
    if(devices) OutputPanel(route.first,track.name+" · "+track.artistLine,route.second,{devices=false},{OutputSwitcher.open(ctx)})
    fun share() { if(lyrics==null) preview="" else picking=!picking }
    Box(Modifier.fillMaxSize().pointerInput(Unit){ detectTapGestures { } }) {
    if(background==null) PlayerGradient() else Box(Modifier.fillMaxSize().background(background))
    CompositionLocalProvider(LocalContentColor provides ink) {
        Column(Modifier.fillMaxSize()
            .statusBarsPadding().navigationBarsPadding().padding(horizontal=28.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically, modifier=Modifier.padding(top=34.dp,bottom=12.dp)) {
                Artwork(url, Modifier.size(54.dp).shadow(9.dp,RoundedCornerShape(8.dp)).clickable { close() },shape=RoundedCornerShape(8.dp))
                Column(Modifier.weight(1f).padding(start=12.dp,end=4.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        if(track.explicitContent) ShadeIcon(R.drawable.ic_explicit,"Explicit",tint=gold,size=14.dp)
                        Text(track.name,Modifier.basicMarquee(),fontSize=16.sp,maxLines=1,fontWeight=FontWeight.Bold,color=ink)
                    }
                    Text(track.artistLine, maxLines=1,fontSize=15.sp, color=gold, overflow=TextOverflow.Ellipsis)
                }
                ShadeIconButton(if(liked) R.drawable.ic_favorite_star_filled else R.drawable.ic_favorite_star,"Favorite",{controller.toggleLike()},tint=ink,size=40.dp)
                Box {
                    if(expanded && track.id.startsWith("spotify:track:")) ShadeIconButton(R.drawable.ic_share,"Share lyrics",{share()},tint=ink)
                    else ShadeIconButton(R.drawable.ic_more_vertical,"More",{menu=true},modifier=Modifier.rotate(90f),tint=ink)
                    DropdownMenu(menu,{menu=false}) {
                        if(track.id.startsWith("spotify:track:")) {
                            DropdownMenuItem({Text("Share lyrics")},{menu=false;share()})
                            DropdownMenuItem({Text("Share song")},{menu=false;preview=""})
                        }
                        if(lyrics?.synced==true) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                ShadeIconButton(R.drawable.ic_minus,"Earlier",{vm.shift(-1)})
                                Text("${offset/1000f}s",Modifier.clickable { vm.resetOffset() })
                                ShadeIconButton(R.drawable.ic_plus,"Later",{vm.shift(1)})
                            }
                        }
                        DropdownMenuItem({Text("Close lyrics")},{menu=false;close()})
                    }
                }
            }
            if(lastwave && (expanded || picking)) Text("Lastwave Lyrics ↗",Modifier.clickable { credit() },color=gold,fontSize=13.sp)
            Box(Modifier.weight(1f).fillMaxWidth().pointerInput(picking) {
                if(!picking) awaitEachGesture {
                    val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
                    var anchor=down.position.y
                    val threshold=22.dp.toPx()
                    while(true) {
                        val point=awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id==down.id } ?: break
                        if(!point.pressed) break
                        val dy=point.position.y-anchor
                        if(kotlin.math.abs(dy)>threshold) {
                            expanded=dy<0
                            anchor=point.position.y
                        }
                    }
                }
            },contentAlignment=Alignment.Center) {
                when {
                    lyrics == null -> LyricsStateView(state, vm::reload)
                    !picking -> LyricsLines(lyrics,offset,remember { object: androidx.compose.ui.input.nestedscroll.NestedScrollConnection {} },Modifier.fillMaxSize())
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        itemsIndexed(lyrics.lines) { i,line ->
                            if(line.text.isNotBlank()) Text(line.text, Modifier.fillMaxWidth().clickable(enabled=picking) {
                                if(i in selected) selected -= i
                                else if(selected.size < 4 && text.length + line.text.length < 220) selected += i
                            }.padding(vertical=10.dp),fontSize=28.sp,lineHeight=34.sp,fontWeight=FontWeight.Bold,
                                color=ink.copy(if(!picking || i in selected) 1f else .5f))
                        }
                    }
                }
            }
            if(picking) {
                Text("Pick up to 4 lines · 220 characters",fontSize=13.sp)
                Row {
                    TextButton({ picking=false }) { Text("Cancel",color=ink) }
                    Button({ preview=text }) { Text(if(text.isBlank()) "Share song" else "Preview lyrics") }
                }
            } else {
                androidx.compose.animation.AnimatedVisibility(!expanded,
                    enter=fadeIn()+expandVertically(expandFrom=Alignment.Bottom)+slideInVertically { it/3 },
                    exit=fadeOut()+shrinkVertically(shrinkTowards=Alignment.Bottom)+slideOutVertically { it/3 }) {
                    Column {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(lyrics?.let { "Lyrics by "+lyricsSourceName(it.source) }.orEmpty(),
                                Modifier.weight(1f).clickable { if(lastwave) credit() else menu=true },fontSize=15.sp,color=gold,
                                textDecoration=androidx.compose.ui.text.style.TextDecoration.Underline)
                        }
                        Box(Modifier.requiredWidth(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp).align(Alignment.CenterHorizontally)) {
                            SeekSection()
                            AudioInfoButton(audio,source,Modifier.align(Alignment.TopCenter).padding(top=22.dp).width(146.dp).height(20.dp))
                        }
                        val loading=status==Status.Buffering || status==Status.Resolving
                        TransportRow(status==Status.Playing || loading,loading,player::previous,player::togglePause,player::next,
                            timer={timer=true},modifier=Modifier.requiredWidth(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp).align(Alignment.CenterHorizontally))
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceAround) {
                            ShadeIconButton(R.drawable.ic_blank_lyrics,"Now Playing",close,tint=gold,size=48.dp)
                            ShadeIconButton(if(route.second) R.drawable.ic_headphones else R.drawable.ic_speaker,"Devices",{devices=true},tint=gold)
                            ShadeIconButton(R.drawable.ic_blank_queue,"Queue",{close();nav.openNowPlaying(com.app.shadetube.ui.nav.NowPlayingPanel.Queue)},tint=gold)
                        }
                        Text(route.first,Modifier.align(Alignment.CenterHorizontally).clickable {devices=true}.padding(vertical=8.dp),color=gold.copy(.75f),fontSize=12.sp,maxLines=1)
                    }
                }
            }
        }
    }
    }
    preview?.let { StorySheet(track,url,it,lastwave && it.isNotEmpty()) { preview=null } }
}
