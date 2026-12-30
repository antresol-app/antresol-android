package app.antresol.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.ui.layout.layout
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.antresol.mobile.R
import app.antresol.ui.components.opticalOffset
import app.antresol.ui.format.Durations
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolTextSizes

/**
 * A thin white scrubber with elapsed and remaining time under it. While the thumb is dragged the
 * times follow the finger; [onSeek] fires once, on release.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeSlider(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    /** True while the thumb is dragged, false when it is released. */
    onScrubbing: (Boolean) -> Unit = {},
) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = durationMs.coerceAtLeast(1)
    // A length not known yet holds the time at 0:00 no more: the elapsed time runs with the position.
    val shown = dragging?.let { (it * duration).toLong() } ?: if (durationMs > 0) positionMs.coerceIn(0, duration) else positionMs.coerceAtLeast(0)
    // TalkBack reads the time instead of a percentage.
    val spoken = stringResource(R.string.time_slider_position, Durations.clock(shown), Durations.clock(durationMs))
    Column(modifier.fillMaxWidth()) {
        ScrubSlider(
            value = dragging ?: (positionMs.toFloat() / duration).coerceIn(0f, 1f),
            dragging = dragging != null,
            onValueChange = {
                if (dragging == null) onScrubbing(true)
                dragging = it
            },
            onValueChangeFinished = {
                dragging?.let { onSeek((it * duration).toLong()) }
                dragging = null
                onScrubbing(false)
            },
            enabled = durationMs > 0,
            modifier = Modifier.fillMaxWidth().height(28.dp).semantics { stateDescription = spoken }.testTag("time-slider"),
        )
        Row(Modifier.fillMaxWidth()) {
            Text(Durations.clock(shown), style = Antresol.typography.caption, modifier = Modifier.weight(1f))
            // What is left is shown once the length is known; "-0:00" would say the video is over.
            if (durationMs > 0) Text("-" + Durations.clock((duration - shown).coerceAtLeast(0)), style = Antresol.typography.caption)
        }
    }
}

/** The thin white track with a round thumb, larger while [dragging]: a scale of 0 to 1 (a video, a song, a book). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScrubSlider(
    value: Float,
    dragging: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        enabled = enabled,
        colors = SliderDefaults.colors(
            thumbColor = AntresolColors.Label,
            activeTrackColor = AntresolColors.Label,
            inactiveTrackColor = AntresolColors.SliderTrack,
            disabledThumbColor = AntresolColors.LabelTertiary,
            disabledActiveTrackColor = AntresolColors.LabelTertiary,
        ),
        thumb = {
            // The room is the same at rest and while dragged: the slider lays its track out by it.
            Box(Modifier.size(TimeSliderThumb), contentAlignment = Alignment.Center) {
                Box(Modifier.size(if (dragging) TimeSliderThumb else 12.dp).background(AntresolColors.Label, CircleShape))
            }
        },
        track = { state ->
            SliderDefaults.Track(
                sliderState = state,
                modifier = Modifier.trackBeyond(TimeSliderRestThumbInset).height(4.dp).testTag("time-slider-track"),
                colors = SliderDefaults.colors(
                    activeTrackColor = AntresolColors.Label,
                    inactiveTrackColor = AntresolColors.SliderTrack,
                ),
                thumbTrackGapSize = 0.dp,
                drawStopIndicator = null,
            )
        },
        modifier = modifier,
    )
}

/** The thumb of [TimeSlider] while it is dragged. */
private val TimeSliderThumb = 18.dp

/** How far the track of [TimeSlider] runs past where the slider would end it (half a thumb from each side): to 6 dp, half the thumb at rest. */
private val TimeSliderRestThumbInset = (TimeSliderThumb - 12.dp) / 2

/** Makes a slider's track longer by [by] at each end. */
private fun Modifier.trackBeyond(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx() * 2
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + extra, maxWidth = constraints.maxWidth + extra))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
}

/** The width of the pill thumb of [StepSlider]: its centre runs from half of it to half of it short of the slider's right end. */
val StepSliderThumbWidth = 38.dp
private val StepSliderThumbHeight = 24.dp
private val StepSliderTrackHeight = 6.dp
private val StepSliderTickWidth = 2.dp
private val StepSliderTickHeight = 12.dp

/**
 * The Material 3 slider for a value in 0..1 that snaps to [steps] + 1 evenly spaced stops, each with a tick on the track (the
 * balance of the film and the voices: 0, 25, 50, 75, 100 %): a 6 dp track over the slider's whole width with a 2 × 12 dp stroke across it at each stop, a white pill thumb
 * ([StepSliderThumbWidth] wide) kept inside it, the app's colours. As in the system slider the thumb's centre runs from half the
 * thumb to the width less half the thumb, and the strokes stand where the centre stops. [onValueChange] fires on every move. [label] is what a
 * screen reader calls it, [spoken] what it says of the value.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StepSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    steps: Int,
    label: String,
    spoken: String,
    modifier: Modifier = Modifier,
    onFinished: () -> Unit = {},
) {
    val colors = SliderDefaults.colors(thumbColor = AntresolColors.Label)
    val thumbWidth = StepSliderThumbWidth
    Slider(
        value = value.coerceIn(0f, 1f),
        onValueChange = onValueChange,
        onValueChangeFinished = onFinished,
        steps = steps,
        colors = colors,
        thumb = {
            Box(
                Modifier
                    .size(thumbWidth, StepSliderThumbHeight)
                    .shadow(4.dp, CircleShape)
                    .background(AntresolColors.Label, CircleShape),
            )
        },
        track = { state ->
            val fraction = if (state.valueRange.endInclusive > state.valueRange.start) {
                (state.value - state.valueRange.start) / (state.valueRange.endInclusive - state.valueRange.start)
            } else {
                0f
            }
            Canvas(
                Modifier
                    // the slider lays its track out half a thumb in from each end: this one takes the whole width
                    .trackBeyond(thumbWidth / 2)
                    .height(StepSliderTrackHeight),
            ) {
                val half = thumbWidth.toPx() / 2
                val run = size.width - 2 * half
                val corner = CornerRadius(size.height / 2)
                val centre = half + run * fraction
                drawRoundRect(AntresolColors.SliderTrack, size = size, cornerRadius = corner)
                drawRoundRect(AntresolColors.Label, size = Size(centre, size.height), cornerRadius = corner)
                // the stops: short strokes across the track (the thumb, drawn after the track, is over them), bright on the filled part
                val tick = Size(StepSliderTickWidth.toPx(), StepSliderTickHeight.toPx())
                for (i in 0..steps + 1) {
                    val x = half + run * i / (steps + 1)
                    val color = if (x <= centre) AntresolColors.Label.copy(alpha = 0.95f) else AntresolColors.Label.copy(alpha = 0.45f)
                    drawRoundRect(
                        color,
                        topLeft = Offset(x - tick.width / 2, (size.height - tick.height) / 2),
                        size = tick,
                        cornerRadius = CornerRadius(1.dp.toPx()),
                    )
                }
            }
        },
        modifier = modifier.fillMaxWidth().height(28.dp).semantics {
            contentDescription = label
            stateDescription = spoken
        },
    )
}

/** A round icon button; [filled] draws the white primary variant (play/pause). */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    iconSize: Dp = 26.dp,
    filled: Boolean = false,
    glass: Boolean = false,
    tint: Color = if (filled) AntresolColors.LabelInverse else AntresolColors.Label,
    enabled: Boolean = true,
    /** On or off, for a button that switches something: a screen reader is told what the tint shows. */
    checked: Boolean? = null,
    /** The button's own colour (the red «leave» of a call); null: by [filled] and [glass]. */
    containerColor: Color? = null,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(
                when {
                    containerColor != null -> containerColor
                    filled -> AntresolColors.Label
                    glass -> AntresolColors.GlassOverVideo
                    else -> Color.Transparent
                },
            )
            .focusClickable(CircleShape, enabled = enabled, onClick = onClick)
            .checked(checked)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) tint else tint.copy(alpha = 0.35f), modifier = Modifier.size(iconSize).opticalOffset(icon))
    }
}

/** "Back 15" / "Forward 30": the circular arrow with the number inside. */
@Composable
fun SkipSecondsButton(
    seconds: Int,
    forward: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
    glass: Boolean = false,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(if (glass) AntresolColors.GlassOverVideo else Color.Transparent)
            .focusClickable(CircleShape, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            MobileIcons.SkipBackCircle,
            contentDescription = null,
            tint = AntresolColors.Label,
            modifier = Modifier.size(size * 0.62f).graphicsLayer { if (forward) scaleX = -1f },
        )
        Text(
            seconds.toString(),
            style = Antresol.typography.caption.copy(color = AntresolColors.Label, fontSize = AntresolTextSizes.phoneSkipSeconds, fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}
