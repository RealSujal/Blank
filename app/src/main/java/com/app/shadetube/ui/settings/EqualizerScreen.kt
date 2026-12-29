package com.app.shadetube.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.app.shadetube.R
import com.app.shadetube.playback.dsp.EQ_BANDS
import com.app.shadetube.playback.dsp.EQ_FREQUENCIES
import com.app.shadetube.playback.dsp.EQ_MAX_GAIN_DB
import com.app.shadetube.playback.dsp.EqMath
import com.app.shadetube.ui.components.ShadeTextButton
import com.app.shadetube.ui.theme.ShadeMono
import com.app.shadetube.ui.theme.ShadeTheme
import com.app.shadetube.ui.theme.ShadeTubeThemeOf
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val coral: Color @Composable get() = if (ShadeTheme.extras.isDark) Color(0xffff756e) else Color(0xffae302a)

@Composable
private fun PresetPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(label, Modifier.clip(shape).background(if (selected) ShadeTheme.extras.surface3 else Color.Transparent)
        .border(1.dp, ShadeTheme.extras.outline, shape).clickable(onClick = onClick)
        .padding(horizontal = 13.dp, vertical = 6.dp), color = ShadeTheme.extras.text1, fontSize = 14.sp)
}

private const val CUSTOM = "custom"

@Composable
internal fun eqPresetName(id: String): String = stringResource(
    when (id) {
        "flat" -> R.string.eq_preset_flat
        "bass" -> R.string.eq_preset_bass
        "bass-cut" -> R.string.settings_eq_bass_cut
        "treble" -> R.string.settings_eq_treble
        "treble-cut" -> R.string.settings_eq_treble_cut
        "vocal" -> R.string.eq_preset_vocal
        "pop" -> R.string.settings_eq_pop
        "rock" -> R.string.settings_eq_rock
        "hiphop" -> R.string.settings_eq_hiphop
        "electronic" -> R.string.settings_eq_electronic
        "jazz" -> R.string.settings_eq_jazz
        "classical" -> R.string.settings_eq_classical
        "acoustic" -> R.string.settings_eq_acoustic
        "loudness" -> R.string.settings_eq_loudness
        "speech" -> R.string.settings_eq_speech
        else -> R.string.eq_preset_custom
    },
)

private fun bandLabel(f: Float): String = if (f >= 1000f) "${(f / 1000f).let { if (it % 1f == 0f) it.toInt().toString() else it.toString() }}k" else f.toInt().toString()

private fun dbLabel(v: Float): String {
    val r = (v * 2).roundToInt() / 2f
    val s = if (r % 1f == 0f) abs(r).toInt().toString() else String.format(Locale.ROOT, "%.1f", abs(r))
    return when {
        r > 0f -> "+$s"
        r < 0f -> "−$s"
        else -> "0"
    }
}

/** Ekolayzer (SCREENS 22): switch, preset chips, the editable curve, band labels, preamp. Writes [SettingsStore]. */
@Composable
fun EqualizerScreen(contentPadding: PaddingValues) {
    val vm: SettingsViewModel = viewModel { SettingsViewModel() }
    val s by vm.settings.collectAsStateWithLifecycle()
    val gains = remember(s.eqGains, s.eqPreset) {
        if (s.eqGains.size == EQ_BANDS) s.eqGains else EqMath.findPreset(s.eqPreset)?.gainsDb ?: List(EQ_BANDS) { 0f }
    }
    val x = ShadeTheme.extras
    fun setBand(i: Int, db: Float) {
        val v = ((db * 2).roundToInt() / 2f).coerceIn(-EQ_MAX_GAIN_DB, EQ_MAX_GAIN_DB)
        if (gains[i] == v) return
        val next = gains.toMutableList().also { it[i] = v }
        vm.change { it.copy(eqGains = next, eqPreset = CUSTOM, eqEnabled = true) }
    }
    SettingsScaffold(
        stringResource(R.string.eq_title),
        contentPadding,
        actions = {
            ShadeTextButton(
                stringResource(R.string.settings_eq_reset),
                { vm.change { it.copy(eqGains = List(EQ_BANDS) { 0f }, eqPreset = "flat", eqPreampDb = 0f) } },
                color = x.text2,
            )
        },
    ) {
        item(key = "enable") {
            SettingsCard(padding = 0.dp) {
                SettingsSwitchRow(
                    stringResource(R.string.eq_title), s.eqEnabled, { v -> vm.change { it.copy(eqEnabled = v) } },
                    icon = R.drawable.ic_equalizer,
                    subtitle = if (s.eqEnabled) eqPresetName(s.eqPreset) else stringResource(R.string.settings_off),
                )
            }
        }
        item(key = "g_presets") {
            Text(stringResource(R.string.eq_presets).uppercase(), Modifier.padding(start = 16.dp, top = 20.dp, bottom = 10.dp),
                color = x.text2, fontSize = 12.sp, letterSpacing = 1.sp)
        }
        item(key = "presets") {
            val first = listOf("flat", "bass", "bass-cut", "treble", "vocal", "hiphop", "electronic")
            LazyRow(Modifier.background(x.surface0), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.eqPreset == CUSTOM) item(key = CUSTOM) { PresetPill(stringResource(R.string.eq_preset_custom), true) {} }
                items(EqMath.presets.sortedBy { first.indexOf(it.id).takeIf { i -> i >= 0 } ?: 99 }, key = { it.id }) { p ->
                    PresetPill(eqPresetName(p.id), s.eqPreset == p.id) {
                        vm.change { it.copy(eqPreset = p.id, eqGains = p.gainsDb, eqEnabled = true) }
                    }
                }
            }
        }
        item(key = "curve") {
            val shape = RoundedCornerShape(14.dp)
            Column(Modifier.padding(horizontal = 14.dp, vertical = 14.dp).clip(shape)
                .background(x.surface1).border(1.dp, x.outlineVariant, shape).padding(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    EqCurve(
                        gains = gains,
                        enabled = s.eqEnabled,
                        onBandChange = ::setBand,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.padding(top = 12.dp).width(1.dp).height(202.dp).background(x.outlineVariant))
                    PreampSlider(
                        valueDb = s.eqPreampDb,
                        enabled = s.eqEnabled,
                        onChange = { v -> vm.change { it.copy(eqPreampDb = ((v * 2).roundToInt() / 2f).coerceIn(-EQ_MAX_GAIN_DB, EQ_MAX_GAIN_DB)) } },
                    )
                }
            }
        }
        item(key = "note") {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ⓘ", color = x.text2, fontSize = 16.sp)
                Text(stringResource(R.string.settings_eq_note), color = x.text2, fontSize = 12.sp, lineHeight = 16.sp)
            }
        }
    }
}

/** Ten draggable bands with a smoothed curve through their gain values. */
@Composable
internal fun EqCurve(
    gains: List<Float>,
    enabled: Boolean,
    onBandChange: (Int, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val x = ShadeTheme.extras
    val measurer = rememberTextMeasurer()
    val current by rememberUpdatedState(gains)
    val onChange by rememberUpdatedState(onBandChange)
    var active by remember { mutableIntStateOf(-1) }
    val lineColor = if (enabled) coral else x.text2
    val fillColor = Brush.verticalGradient(listOf(lineColor.copy(alpha = .42f), Color.Transparent), endY = with(androidx.compose.ui.platform.LocalDensity.current) { 184.dp.toPx() })
    val labelStyle = TextStyle(fontSize = 10.sp, color = x.text2)
    val valueStyle = TextStyle(fontSize = 10.sp, color = lineColor)
    val cd = stringResource(R.string.settings_eq_curve_cd, gains.joinToString(", ") { dbLabel(it) })
    Canvas(
        modifier
            .fillMaxWidth()
            .height(184.dp + 40.dp)
            .semantics { contentDescription = cd }
            .pointerInput(Unit) {
                val plotH = 184.dp.toPx()
                val pad = 13.dp.toPx()
                fun bandAt(px: Float): Int {
                    val step = (size.width - 2 * pad) / (EQ_BANDS - 1)
                    return ((px - pad) / step).roundToInt().coerceIn(0, EQ_BANDS - 1)
                }
                fun dbAt(py: Float): Float {
                    val t = ((py - pad) / (plotH - 2 * pad)).coerceIn(0f, 1f)
                    return EQ_MAX_GAIN_DB - t * 2 * EQ_MAX_GAIN_DB
                }
                detectDragGestures(
                    onDragStart = { o -> active = bandAt(o.x); onChange(active, dbAt(o.y)) },
                    onDragEnd = { active = -1 },
                    onDragCancel = { active = -1 },
                    onDrag = { change, _ ->
                        change.consume()
                        if (active >= 0) onChange(active, dbAt(change.position.y))
                    },
                )
            }
            .pointerInput(Unit) {
                val plotH = 184.dp.toPx()
                val pad = 13.dp.toPx()
                detectTapGestures { o ->
                    if (o.y > plotH) return@detectTapGestures
                    val step = (size.width - 2 * pad) / (EQ_BANDS - 1)
                    val i = ((o.x - pad) / step).roundToInt().coerceIn(0, EQ_BANDS - 1)
                    val t = ((o.y - pad) / (plotH - 2 * pad)).coerceIn(0f, 1f)
                    onChange(i, EQ_MAX_GAIN_DB - t * 2 * EQ_MAX_GAIN_DB)
                }
            },
    ) {
        val pad = 13.dp.toPx()
        val plotH = 184.dp.toPx()
        val w = size.width - 2 * pad
        val h = plotH - 2 * pad
        fun xOf(i: Int) = pad + w * i / (EQ_BANDS - 1)
        fun yOf(db: Float) = pad + h * (EQ_MAX_GAIN_DB - db) / (2 * EQ_MAX_GAIN_DB)

        // Panel + grid: 0 dB, ±6, ±12; band verticals.
        drawRoundRect(x.surface1, size = Size(size.width, plotH), cornerRadius = CornerRadius(12.dp.toPx()))
        for (db in listOf(-12f, -6f, 0f, 6f, 12f)) {
            drawLine(if (db == 0f) x.outline else x.outlineVariant, Offset(pad, yOf(db)), Offset(pad + w, yOf(db)), strokeWidth = 1.dp.toPx())
        }
        for (i in 0 until EQ_BANDS) drawLine(x.outlineVariant, Offset(xOf(i), pad), Offset(xOf(i), pad + h), strokeWidth = 1f)

        // Catmull-Rom through the handles.
        val pts = List(EQ_BANDS) { Offset(xOf(it), yOf(gains.getOrElse(it) { 0f })) }
        val curve = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 0 until pts.size - 1) {
                val p0 = pts[maxOf(i - 1, 0)]
                val p1 = pts[i]
                val p2 = pts[i + 1]
                val p3 = pts[minOf(i + 2, pts.size - 1)]
                val c1 = p1 + (p2 - p0) / 6f
                val c2 = p2 - (p3 - p1) / 6f
                cubicTo(c1.x, c1.y, c2.x, c2.y, p2.x, p2.y)
            }
        }
        val fill = Path().apply {
            addPath(curve)
            lineTo(pts.last().x, pad + h)
            lineTo(pts.first().x, pad + h)
            close()
        }
        drawPath(fill, fillColor)
        drawPath(curve, lineColor, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        pts.forEachIndexed { i, p ->
            val r = (if (i == active) 8.dp else 5.5.dp).toPx()
            drawCircle(Brush.radialGradient(listOf(lineColor.copy(alpha = .32f), Color.Transparent), p, r * 3), r * 3, p)
            drawCircle(x.surface1, r, p)
            drawCircle(lineColor, r, p, style = Stroke(1.5.dp.toPx()))
            drawCircle(lineColor, r * .54f, p)
        }
        drawBandLabels(measurer, labelStyle, valueStyle, plotH, ::xOf, gains)
    }
}

private fun DrawScope.drawBandLabels(
    measurer: androidx.compose.ui.text.TextMeasurer,
    labelStyle: TextStyle,
    valueStyle: TextStyle,
    top: Float,
    xOf: (Int) -> Float,
    gains: List<Float>,
) {
    for (i in 0 until EQ_BANDS) {
        val label = measurer.measure(bandLabel(EQ_FREQUENCIES[i]), labelStyle)
        drawText(label, topLeft = Offset(xOf(i) - label.size.width / 2f, top + 6.dp.toPx()))
        val value = measurer.measure(dbLabel(gains.getOrElse(i) { 0f }), valueStyle)
        drawText(value, topLeft = Offset(xOf(i) - value.size.width / 2f, top + 6.dp.toPx() + label.size.height + 2.dp.toPx()))
    }
}

/** Vertical preamp slider with a zero reference and gain readout. */
@Composable
internal fun PreampSlider(valueDb: Float, enabled: Boolean, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val x = ShadeTheme.extras
    val current by rememberUpdatedState(onChange)
    val color = if (enabled) coral else x.text2
    val title = stringResource(R.string.eq_preamp)
    Column(modifier.width(46.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(
            Modifier
                .width(46.dp)
                .height(184.dp)
                .semantics { contentDescription = "$title ${dbLabel(valueDb)} dB" }
                .pointerInput(Unit) {
                    val pad = 13.dp.toPx()
                    fun dbAt(y: Float): Float {
                        val t = ((y - pad) / (size.height - 2 * pad)).coerceIn(0f, 1f)
                        return EQ_MAX_GAIN_DB - t * 2 * EQ_MAX_GAIN_DB
                    }
                    detectDragGestures(onDragStart = { current(dbAt(it.y)) }) { change, _ ->
                        change.consume()
                        current(dbAt(change.position.y))
                    }
                }
                .pointerInput(Unit) {
                    val pad = 13.dp.toPx()
                    detectTapGestures { o ->
                        val t = ((o.y - pad) / (size.height - 2 * pad)).coerceIn(0f, 1f)
                        current(EQ_MAX_GAIN_DB - t * 2 * EQ_MAX_GAIN_DB)
                    }
                },
        ) {
            val pad = 13.dp.toPx()
            val h = size.height - 2 * pad
            val cx = size.width / 2
            fun yOf(db: Float) = pad + h * (EQ_MAX_GAIN_DB - db) / (2 * EQ_MAX_GAIN_DB)
            val track = 4.dp.toPx()
            drawRoundRect(x.outlineVariant, Offset(cx - track / 2, pad), Size(track, h), CornerRadius(track / 2))
            val y0 = yOf(0f)
            val yv = yOf(valueDb)
            drawRect(color, Offset(cx - track / 2, minOf(y0, yv)), Size(track, abs(yv - y0)))
            drawLine(x.outline, Offset(cx - 8.dp.toPx(), y0), Offset(cx + 8.dp.toPx(), y0), strokeWidth = 1.dp.toPx())
            drawCircle(color.copy(alpha = .12f), 12.dp.toPx(), Offset(cx, yv))
            drawCircle(color, 6.dp.toPx(), Offset(cx, yv))
        }
        Spacer(Modifier.height(6.dp))
        Text(title, style = ShadeMono.small.copy(fontSize = 10.sp), color = x.text2, maxLines = 1)
        Text(dbLabel(valueDb), style = ShadeMono.small.copy(fontSize = 10.sp), color = color, maxLines = 1)
    }
}

@Preview(widthDp = 412, heightDp = 360)
@Composable
private fun EqCurvePreview() {
    ShadeTubeThemeOf {
        Row(Modifier.background(ShadeTheme.extras.surface0).padding(12.dp)) {
            EqCurve(EqMath.presets[7].gainsDb, true, { _, _ -> }, Modifier.weight(1f))
            PreampSlider(-2f, true, {})
        }
    }
}
