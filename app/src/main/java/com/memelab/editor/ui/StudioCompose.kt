package com.memelab.editor.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Dark Studio tokens for Compose surfaces (mirrors [Studio] for the View screens). */
internal object StudioColors {
    val Canvas = Color(0xFF0B0B0D)
    val Background = Color(0xFF0E0E10)
    val Panel = Color(0xFF16161A)
    val PanelElevated = Color(0xFF1A1A1E)
    val Chip = Color(0xFF222228)
    val Hairline = Color(0xFF27272D)
    val Track = Color(0xFF34343B)
    val Muted = Color(0xFF9CA3AF)
    val MutedLabel = Color(0xFFA1A1AA)
    val OnLight = Color(0xFF18181B)
    val SwatchRing = Color(0xFF3F3F46)
}

/** Curated studio swatches: white, ink, rose, orange, amber, emerald, sky, indigo, pink. */
internal val StudioSwatchColors: List<Int> = listOf(
    0xFFFFFFFF.toInt(), 0xFF18181B.toInt(), 0xFFF43F5E.toInt(),
    0xFFFB923C.toInt(), 0xFFFBBF24.toInt(), 0xFF10B981.toInt(),
    0xFF38BDF8.toInt(), 0xFF818CF8.toInt(), 0xFFF472B6.toInt()
)

/** Tabular numerals: digits keep a fixed width so readouts never jitter while scrubbing. */
internal val StudioTnum = TextStyle(fontFeatureSettings = "tnum")

@Composable
internal fun StudioReadout(text: String, modifier: Modifier = Modifier, color: Color = Color.White) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        style = StudioTnum
    )
}

/** 3dp precision track with an 8dp white thumb (22dp frame keeps a generous grab area). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StudioSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier
) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
        modifier = modifier.height(36.dp),
        thumb = {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(8.dp)
                        .shadow(3.dp, CircleShape, clip = false)
                        .background(Color.White, CircleShape)
                )
            }
        },
        track = { state -> StudioTrack(state) }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudioTrack(state: SliderState) {
    val range = state.valueRange
    val span = (range.endInclusive - range.start).takeIf { it != 0f } ?: 1f
    val fraction = ((state.value - range.start) / span).coerceIn(0f, 1f)
    Box(
        Modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(StudioColors.Track)
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction)
                .fillMaxHeight()
                .background(Color.White)
        )
    }
}

/** Label · slider · fixed-width tabular readout. */
@Composable
internal fun StudioSliderRow(
    label: String,
    readout: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    labelColor: Color = StudioColors.MutedLabel
) {
    Row(modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            color = labelColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(64.dp)
        )
        StudioSlider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier.weight(1f)
        )
        StudioReadout(
            readout,
            modifier = Modifier.width(48.dp).padding(start = 8.dp),
        )
    }
}

/** Square icon button with a >=44dp touch target and optional chip background. */
@Composable
internal fun StudioIconButton(
    @DrawableRes icon: Int,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    tint: Color = Color.White,
    background: Color = Color.Transparent,
    bordered: Boolean = false
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(background)
            .then(if (bordered) Modifier.border(BorderStroke(1.dp, StudioColors.Hairline), shape) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/** Circular swatch; the selected one gets a crisp 2dp white ring separated by a 2dp gap. */
@Composable
internal fun StudioSwatch(
    color: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .then(if (selected) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
            .padding(if (selected) 4.dp else 0.dp)
            .background(Color(color), CircleShape)
            .then(if (!selected) Modifier.border(1.dp, StudioColors.SwatchRing, CircleShape) else Modifier)
    )
}

/** Squircle toggle (bold / italic style buttons). */
@Composable
internal fun StudioToggleChip(
    @DrawableRes icon: Int,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    StudioIconButton(
        icon = icon,
        description = description,
        onClick = onClick,
        modifier = modifier,
        size = 44.dp,
        iconSize = 20.dp,
        tint = if (selected) StudioColors.OnLight else StudioColors.MutedLabel,
        background = if (selected) Color.White else StudioColors.Chip,
        bordered = !selected
    )
}
