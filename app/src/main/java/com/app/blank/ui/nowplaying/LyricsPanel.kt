package com.app.blank.ui.nowplaying

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.blank.AppGraph
import com.app.blank.R
import com.app.blank.lyrics.LyricLine
import com.app.blank.lyrics.Lyrics
import com.app.blank.lyrics.LyricsTimeline
import com.app.blank.lyrics.SOURCE_FILE
import com.app.blank.lyrics.SOURCE_LRCLIB
import com.app.blank.lyrics.SOURCE_SPOTIFY
import com.app.blank.lyrics.SOURCE_TAG
import com.app.blank.lyrics.activeLine
import com.app.blank.playback.Status
import com.app.blank.ui.components.EmptyState
import com.app.blank.ui.components.ShadeIconButton
import com.app.blank.ui.components.SkeletonLine
import com.app.blank.ui.theme.ShadeMono
import com.app.blank.ui.theme.ShadeMotion
import com.app.blank.ui.theme.ShadeTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The player position interpolated every frame between the player's 4 Hz ticks (karaoke fill, active line), capped to
 * one second past the last tick.
 */
@Composable
internal fun rememberSmoothPositionMs(): State<Long> {
    val player = AppGraph.player
    val pos by player.position.collectAsStateWithLifecycle()
    val status by player.status.collectAsStateWithLifecycle()
    val speed by player.speed.collectAsStateWithLifecycle()
    val out = remember { mutableLongStateOf(pos.positionMs) }
    LaunchedEffect(pos, status, speed) {
        val base = pos.positionMs
        out.longValue = base
        if (status != Status.Playing) return@LaunchedEffect
        var t0 = -1L
        while (isActive) {
            withFrameNanos { now ->
                if (t0 < 0) t0 = now
                val dt = ((now - t0) / 1_000_000.0 * speed).toLong().coerceAtMost(1000)
                out.longValue = base + dt
            }
        }
    }
    return out
}

/** Human name of a lyrics source. */
@Composable
internal fun lyricsSourceName(source: String): String = when (source) {
    SOURCE_SPOTIFY -> stringResource(R.string.np_lyrics_src_spotify)
    SOURCE_FILE -> stringResource(R.string.np_lyrics_src_file)
    SOURCE_TAG -> stringResource(R.string.np_lyrics_src_tag)
    SOURCE_LRCLIB, "" -> stringResource(R.string.np_lyrics_src_lrclib)
    else -> source
}

/** Lyric states other than loaded lyrics (loading skeleton, not found, instrumental, off, station). */
@Composable
internal fun LyricsStateView(state: LyricsUi, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    when (state) {
        LyricsUi.Loading -> Column(modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf(220, 180, 250, 140, 200, 160).forEach { SkeletonLine(it.dp, height = 18.dp) }
        }
        LyricsUi.Disabled -> EmptyState(R.drawable.ic_lyrics, stringResource(R.string.np_lyrics_disabled_title), stringResource(R.string.np_lyrics_disabled_body), modifier)
        LyricsUi.Station -> EmptyState(R.drawable.ic_radio, stringResource(R.string.np_lyrics_station_title), null, modifier)
        LyricsUi.NotFound -> EmptyState(
            R.drawable.ic_lyrics, stringResource(R.string.lyrics_not_found_title), stringResource(R.string.lyrics_not_found_body), modifier,
            actionLabel = stringResource(R.string.action_retry), onAction = onRetry,
        )
        LyricsUi.Instrumental -> EmptyState(R.drawable.ic_music_note, stringResource(R.string.lyrics_instrumental), stringResource(R.string.np_lyrics_instrumental_body), modifier)
        is LyricsUi.Loaded -> {}
    }
}

@Composable
internal fun LyricsLines(lyrics: Lyrics, offset: Int, nestedScroll: NestedScrollConnection, modifier: Modifier) {
    val player = AppGraph.player
    val x = ShadeTheme.extras
    val accent = ShadeTheme.accent
    val extra by AppGraph.sponsorBlock.extra.collectAsStateWithLifecycle()
    val smooth = rememberSmoothPositionMs()
    val active by remember(lyrics, offset, extra) {
        derivedStateOf { activeLine(lyrics, LyricsTimeline.clockMs(smooth.value, extra, offset)) }
    }
    val list = rememberLazyListState()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    var pausedUntil by remember { mutableLongStateOf(0L) }
    LaunchedEffect(dragged) { if (dragged) pausedUntil = Long.MAX_VALUE else if (pausedUntil == Long.MAX_VALUE) pausedUntil = System.currentTimeMillis() + 3000 }
    val reduce = ShadeTheme.reduceMotion
    LaunchedEffect(active, pausedUntil) {
        if (!lyrics.synced || active < 0) return@LaunchedEffect
        val wait = pausedUntil - System.currentTimeMillis()
        if (wait > 0) {
            if (pausedUntil == Long.MAX_VALUE) return@LaunchedEffect
            delay(wait)
        }
        val viewport = list.layoutInfo.viewportSize.height
        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == active }?.size ?: 120
        val off = -(viewport / 2 - item / 2)
        if (reduce) list.scrollToItem(active, off) else list.animateScrollToItem(active, off)
    }
    val scope = rememberCoroutineScope()
    var flash by remember { mutableIntStateOf(-1) }
    val flashAnim = remember { Animatable(0f) }
    LazyColumn(
        modifier.fillMaxWidth().nestedScroll(nestedScroll),
        state = list,
        contentPadding = PaddingValues(vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        itemsIndexed(lyrics.lines, key = { i, _ -> i }) { i, line ->
            val isActive = lyrics.synced && i == active
            val base = when {
                !lyrics.synced -> x.text2
                isActive -> androidx.compose.ui.graphics.Color.White
                else -> androidx.compose.ui.graphics.Color.White.copy(alpha = .34f)
            }
            val color = if (!isActive && i == flash) lerp(base, accent.accent, flashAnim.value) else base
            val text = line.text.ifBlank { "♪" }
            Text(
                text,
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (lyrics.synced && line.timeMs >= 0) Modifier.clickable {
                            player.seek(LyricsTimeline.seekTarget(line.timeMs, extra, offset))
                            flash = i
                            scope.launch {
                                flashAnim.snapTo(1f)
                                flashAnim.animateTo(0f, tween(ShadeMotion.SHORT))
                                flash = -1
                            }
                        } else Modifier,
                    )
                    .padding(vertical = 7.dp),
                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
                color = color,
            )
        }
    }
}

internal fun lineEndMs(lines: List<LyricLine>, i: Int): Int {
    val start = lines[i].timeMs
    for (j in i + 1 until lines.size) if (lines[j].timeMs > start) return lines[j].timeMs
    return start + 5000
}
