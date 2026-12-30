package com.app.shadetube.ui.nowplaying

import com.app.shadetube.ui.theme.ShadeTheme
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.app.shadetube.AppGraph
import com.app.shadetube.R
import com.app.shadetube.catalog.Track
import com.app.shadetube.lyrics.LyricLine
import com.app.shadetube.lyrics.Lyrics
import com.app.shadetube.lyrics.LyricsTimeline
import com.app.shadetube.lyrics.activeLine
import com.app.shadetube.playback.Status
import com.app.shadetube.ui.components.PlayPauseButton
import com.app.shadetube.ui.components.SeekBar
import com.app.shadetube.ui.components.ShadeIconButton
import com.app.shadetube.ui.theme.ShadeMotion
import kotlinx.coroutines.delay
import kotlin.math.floor

/**
 * Full-screen karaoke (SCREENS #12, README › Karaoke dolum efekti): blurred cover backdrop; the active line is drawn
 * twice — text3 underneath, accent on top clipped to the sung part (word timing when the lyrics have it, else the
 * line's elapsed fraction; wrapped lines fill in reading order). Controls hide after 3 s without a touch (250 ms fade).
 */
@Composable
internal fun KaraokeScreen(vm: LyricsViewModel, track: Track, artworkUrl: String?, onClose: () -> Unit, background: androidx.compose.ui.graphics.Color? = null) {
    BackHandler(onBack = onClose)
    val state by vm.state.collectAsStateWithLifecycle()
    val offset by vm.offsetMs.collectAsStateWithLifecycle()
    LyricsStage(track, artworkUrl, state, offset, vm, onClose,background)
}

private val KARAOKE_STYLE = TextStyle(fontSize = 32.sp, lineHeight = 40.sp)

/** The sung part of [line] at [clock] in characters (fractional). */
internal fun sungChars(line: LyricLine, endMs: Int, clock: Int): Float {
    val text = line.text
    if (text.isEmpty()) return 0f
    if (line.words.isNotEmpty()) {
        var before = 0
        for ((w, word) in line.words.withIndex()) {
            val wEnd = line.words.getOrNull(w + 1)?.timeMs ?: endMs
            if (clock < word.timeMs) return before.toFloat()
            if (clock < wEnd) {
                val f = ((clock - word.timeMs).toFloat() / (wEnd - word.timeMs).coerceAtLeast(1)).coerceIn(0f, 1f)
                return before + word.text.trimEnd().length * f
            }
            before += word.text.length
        }
        return text.length.toFloat()
    }
    val f = ((clock - line.timeMs).toFloat() / (endMs - line.timeMs).coerceAtLeast(1)).coerceIn(0f, 1f)
    return text.length * f
}

@Composable
internal fun KaraokeLine(line: LyricLine, endMs: Int, compact: Boolean = false, clock: () -> Int) {
    val x = ShadeTheme.extras
    val accent = ShadeTheme.accent
    val style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.displaySmall.merge(KARAOKE_STYLE)
    val align = if (compact) TextAlign.Start else TextAlign.Center
    val limit = if (compact) 2 else Int.MAX_VALUE
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val text = line.text.ifBlank { "♪" }
    Box {
        Text(text, style = style, color = if (compact) ShadeTheme.extras.text1.copy(alpha = .45f) else x.text3, maxLines = limit, textAlign = align, onTextLayout = { layout = it })
        Text(
            text, style = style, color = if (compact) ShadeTheme.extras.text1 else accent.accent, maxLines = limit, textAlign = align,
            modifier = Modifier.drawWithContent {
                val l = layout ?: return@drawWithContent
                val chars = sungChars(line, endMs, clock()).coerceIn(0f, text.length.toFloat())
                if (chars >= text.length) {
                    drawContent()
                    return@drawWithContent
                }
                if (chars <= 0f) return@drawWithContent
                val idx = floor(chars).toInt().coerceIn(0, text.length - 1)
                if (idx >= l.getLineEnd(l.lineCount - 1)) { drawContent(); return@drawWithContent }
                val ln = l.getLineForOffset(idx)
                val x0 = l.getHorizontalPosition(idx, true)
                val x1 = if (idx + 1 < l.getLineEnd(ln)) l.getHorizontalPosition(idx + 1, true) else l.getLineRight(ln)
                val cut = x0 + (x1 - x0) * (chars - idx)
                val path = Path().apply {
                    if (ln > 0) addRect(Rect(0f, 0f, size.width, l.getLineTop(ln)))
                    addRect(Rect(0f, l.getLineTop(ln), cut, l.getLineBottom(ln)))
                }
                clipPath(path) { this@drawWithContent.drawContent() }
            },
        )
    }
}
