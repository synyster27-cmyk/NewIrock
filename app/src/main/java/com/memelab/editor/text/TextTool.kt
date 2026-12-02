package com.memelab.editor.text

import android.app.Activity
import android.graphics.Color as AndroidColor
import android.graphics.Typeface
import android.view.ViewGroup
import android.widget.FrameLayout
import com.memelab.editor.ui.StudioSwatch
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Font as LocalFont
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.text.googlefonts.Font as GoogleFontFace
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.memelab.editor.CaptionItem
import com.memelab.editor.text.FontManager
import com.memelab.editor.R
import com.memelab.editor.ui.StudioColors
import com.memelab.editor.ui.StudioIconButton
import com.memelab.editor.ui.StudioSliderRow
import com.memelab.editor.ui.StudioSwatchColors
import com.memelab.editor.ui.StudioTnum
import com.memelab.editor.ui.StudioToggleChip
import java.io.File

private const val BG = 0xFF0B0B0D
private const val CANVAS_BG = 0xFF0B0B0D
private const val CARD_BG = 0xFF16161A
private const val ACCENT = 0xFFFFFFFF

private data class FontChoice(
    val name: String,
    val family: String,
    val category: String
)

private val googleFontChoices = listOf(
    FontChoice("Montserrat", "google:Montserrat", "Modern Sans"),
    FontChoice("Poppins", "google:Poppins", "Modern Sans"),
    FontChoice("Plus Jakarta Sans", "google:Plus Jakarta Sans", "Modern Sans"),
    FontChoice("Oswald", "google:Oswald", "Modern Sans"),
    FontChoice("Playfair Display", "google:Playfair Display", "Editorial Serif"),
    FontChoice("Cinzel", "google:Cinzel", "Editorial Serif"),
    FontChoice("Cormorant Garamond", "google:Cormorant Garamond", "Editorial Serif"),
    FontChoice("Lora", "google:Lora", "Editorial Serif"),
    FontChoice("Pacifico", "google:Pacifico", "Handwriting & Script"),
    FontChoice("Caveat", "google:Caveat", "Handwriting & Script"),
    FontChoice("Dancing Script", "google:Dancing Script", "Handwriting & Script"),
    FontChoice("Great Vibes", "google:Great Vibes", "Handwriting & Script"),
    FontChoice("Satisfy", "google:Satisfy", "Handwriting & Script"),
    FontChoice("Bebas Neue", "google:Bebas Neue", "Bold Display & Retro"),
    FontChoice("Anton", "google:Anton", "Bold Display & Retro"),
    FontChoice("Righteous", "google:Righteous", "Bold Display & Retro"),
    FontChoice("Abril Fatface", "google:Abril Fatface", "Bold Display & Retro"),
    FontChoice("Permanent Marker", "google:Permanent Marker", "Bold Display & Retro"),
    FontChoice("Space Mono", "google:Space Mono", "Tech & Monospace"),
    FontChoice("JetBrains Mono", "google:JetBrains Mono", "Tech & Monospace")
)

private fun installBundledFonts(activity: Activity): List<FontChoice> {
    // Keep the existing local font files available for older text layers.
    val fontsDir = File(activity.filesDir, "memelab_fonts").apply { mkdirs() }
    val assetFiles = listOf(
        "Cabin-Regular.otf", "Cabin-Bold.otf", "ComicNeue-Regular.otf", "ComicNeue-Bold.otf",
        "GFS-Didot.otf", "FreeSans.otf", "FreeSerif.otf", "FreeMono.otf", "Amiri-Regular.ttf",
        "Cantarell-VF.otf"
    )
    assetFiles.forEach { name ->
        val destination = File(fontsDir, name)
        if (!destination.exists() || destination.length() == 0L) {
            runCatching {
                activity.assets.open("fonts/$name").use { input -> destination.outputStream().use(input::copyTo) }
            }
        }
    }
    val legacyChoices = listOf(
        "Cabin" to "Cabin-Regular.otf",
        "Cabin Bold" to "Cabin-Bold.otf",
        "Comic Neue" to "ComicNeue-Regular.otf",
        "Comic Neue Bold" to "ComicNeue-Bold.otf",
        "GFS Didot" to "GFS-Didot.otf",
        "FreeSans" to "FreeSans.otf",
        "FreeSerif" to "FreeSerif.otf",
        "FreeMono" to "FreeMono.otf",
        "Amiri" to "Amiri-Regular.ttf",
        "Cantarell" to "Cantarell-VF.otf"
    ).map { (label, filename) ->
        FontChoice(label, File(fontsDir, filename).absolutePath, "Classic & Local")
    }
    return googleFontChoices + legacyChoices
}

object TextTool {

    fun show(
        activity: Activity,
        existing: CaptionItem? = null,
        defaultColor: Int = AndroidColor.WHITE,
        onFillColorChanged: ((Int) -> Unit)? = null,
        onApply: (CaptionItem) -> Unit
    ) {

        val root = activity.findViewById<ViewGroup>(
            android.R.id.content
        ) ?: return

        val fontChoices = installBundledFonts(activity)

        val initial = existing?.copy() ?: CaptionItem(
            text = "",
            color = defaultColor,
            xRatio = 0.5f,
            yRatio = 0.5f
        )

        val overlay = FrameLayout(activity).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(0xFF0B0B0D.toInt())
            elevation = 1000f
        }

        val composeView = ComposeView(activity).apply {

            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnDetachedFromWindow
            )

            setContent {

                val dialogTheme = darkColorScheme(
                    primary = Color(ACCENT),
                    onPrimary = Color(0xFF18181B),
                    background = Color(BG),
                    onBackground = Color.White,
                    surface = Color(CARD_BG),
                    onSurface = Color.White,
                    surfaceVariant = Color(0xFF222228),
                    onSurfaceVariant = Color(0xFFA1A1AA)
                )

                MaterialTheme(colorScheme = dialogTheme) {

                    TextEditorScreen(
                        activity = activity,
                        initial = initial,
                        fontChoices = fontChoices,
                        onCancel = {
                            root.removeView(overlay)
                        },
                        onApply = { result ->

                            onFillColorChanged?.invoke(result.color)

                            onApply(result)

                            root.removeView(overlay)
                        }
                    )
                }
            }
        }

        overlay.addView(
            composeView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        root.addView(overlay)
    }
}

@Composable
private fun TextEditorScreen(
    activity: Activity,
    initial: CaptionItem,
    fontChoices: List<FontChoice>,
    onCancel: () -> Unit,
    onApply: (CaptionItem) -> Unit
) {

    var text by remember {
        mutableStateOf(initial.text)
    }

    var fillColor by remember {
        mutableIntStateOf(initial.color)
    }

    var outlineColor by remember {
        mutableIntStateOf(initial.outlineColor)
    }

    var fontSize by remember {
        mutableFloatStateOf(
            initial.fontSizeSp.coerceIn(12f, 72f)
        )
    }

    var bold by remember {
        mutableStateOf(initial.bold)
    }

    var italic by remember {
        mutableStateOf(initial.italic)
    }

    var fillEnabled by remember {
        mutableStateOf(initial.fillEnabled)
    }

    var outlineEnabled by remember {
        mutableStateOf(initial.outlineEnabled)
    }

    var outlineWidth by remember {
        mutableFloatStateOf(
            initial.outlineWidth.coerceIn(0.02f, 0.35f)
        )
    }

    // Fill and outline opacity are independent. Preserve existing alpha when
    // editing older text layers, while new colors remain fully opaque by default.
    var fillOpacity by remember {
        mutableFloatStateOf(AndroidColor.alpha(initial.color) / 255f)
    }
    var outlineOpacity by remember {
        mutableFloatStateOf(AndroidColor.alpha(initial.outlineColor) / 255f)
    }

    fun colorWithOpacity(color: Int, opacity: Float): Int =
        (color and 0x00FFFFFF) or
            ((opacity.coerceIn(0f, 1f) * 255f).toInt() shl 24)

    var fontFamily by remember {
        mutableStateOf(initial.fontFamily)
    }

    LaunchedEffect(fontFamily) {
        if (fontFamily.startsWith("google:")) {
            FontManager.requestGoogleTypeface(activity, fontFamily) {
                activity.findViewById<ViewGroup>(android.R.id.content)?.invalidate()
            }
        }
    }

    var fontPopupExpanded by remember { mutableStateOf(false) }

    val displayedFonts = fontChoices

    // Keep the text-entry preview on a consistent light surface so both fill and
    // outline colors remain easy to inspect, including dark outlines.
    val previewBackdrop = Color(0xFFE4E4E7)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioColors.Canvas)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding()
    ) {

        // HEADER

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {

            StudioIconButton(
                icon = R.drawable.ic_chevron_left,
                description = "Back",
                onClick = onCancel
            )

            Text(
                text = "Text",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 4.dp)
            )

            // Font selector lives in the header so its list no longer competes
            // with the keyboard or the bottom editing controls.
            Row(
                modifier = Modifier
                    .height(38.dp)
                    .clip(RoundedCornerShape(19.dp))
                    .background(StudioColors.Chip)
                    .border(1.dp, StudioColors.Hairline, RoundedCornerShape(19.dp))
                    .clickable(role = Role.Button) { fontPopupExpanded = true }
                    .padding(start = 14.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    fontChoices.firstOrNull { it.family == fontFamily }?.name ?: "Font",
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier.widthIn(max = 110.dp)
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    painterResource(R.drawable.ic_chevron_down),
                    contentDescription = null,
                    tint = StudioColors.Muted,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(Modifier.width(8.dp))

            Row(
                modifier = Modifier
                    .height(38.dp)
                    .alpha(if (text.isNotBlank()) 1f else 0.4f)
                    .clip(RoundedCornerShape(19.dp))
                    .background(Color.White)
                    .clickable(role = Role.Button) {

                        if (text.isNotBlank()) {

                            onApply(
                                initial.copy(
                                    text = text,
                                    color = colorWithOpacity(fillColor, fillOpacity),
                                    fontFamily = fontFamily,
                                    fontSizeSp = fontSize,
                                    bold = bold,
                                    italic = italic,
                                    outlineEnabled = outlineEnabled,
                                    fillEnabled = fillEnabled,
                                    outlineColor = colorWithOpacity(outlineColor, outlineOpacity),
                                    outlineWidth = outlineWidth
                                )
                            )
                        }
                    }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = StudioColors.OnLight,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "Done",
                    color = StudioColors.OnLight,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // LIVE PREVIEW

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1.2f)
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(previewBackdrop)
                .border(1.dp, StudioColors.Hairline, RoundedCornerShape(20.dp))
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {

            val previewFamily = composeFontFamily(fontFamily, bold, italic)
            val previewStrokePx = with(LocalDensity.current) {
                (fontSize.sp.toPx() * outlineWidth).coerceAtLeast(0.5f)
            }
            val previewStyle = TextStyle(
                fontSize = fontSize.sp,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
                fontFamily = previewFamily,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                lineHeight = (fontSize * 1.2f).sp
            )

            // Both layers share identical text, typography, width and alignment.
            // This prevents the outline from appearing offset like a shadow.
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                if (outlineEnabled && text.isNotEmpty()) {
                    Text(
                        text = text,
                        modifier = Modifier.fillMaxWidth(),
                        style = previewStyle.copy(
                            color = Color(colorWithOpacity(outlineColor, outlineOpacity)),
                            drawStyle = Stroke(width = previewStrokePx)
                        )
                    )
                }

                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    textStyle = previewStyle.copy(
                        color = if (fillEnabled) Color(colorWithOpacity(fillColor, fillOpacity)) else Color.Transparent
                    ),
                    cursorBrush = SolidColor(Color(0xFF18181B)),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { innerTextField ->
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            if (text.isEmpty()) {
                                Text(
                                    "Type your text...",
                                    color = Color(0xFF71717A),
                                    fontSize = 22.sp,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            innerTextField()
                        }
                    }
                )
            }
        }

        // STYLE SHEET

        val sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(sheetShape)
                .background(StudioColors.Panel)
                .border(1.dp, StudioColors.Hairline, sheetShape)
                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp)
        ) {

            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 10.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(StudioColors.SwatchRing)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Fill chip and its independent color swatch/palette.
                ColorControlGroup(
                    icon = R.drawable.ic_fill_style,
                    label = "Fill",
                    color = fillColor,
                    selected = fillEnabled,
                    enabled = fillEnabled,
                    indicator = fillEnabled,
                    onIconClick = { fillEnabled = !fillEnabled },
                    onColorSelected = { fillColor = it }
                )

                Spacer(Modifier.width(8.dp))

                // Outline chip toggles the stroke; its color swatch remains independently usable.
                ColorControlGroup(
                    icon = R.drawable.ic_outline_style,
                    label = "Outline",
                    color = outlineColor,
                    selected = outlineEnabled,
                    enabled = outlineEnabled,
                    indicator = outlineEnabled,
                    onIconClick = { outlineEnabled = !outlineEnabled },
                    onColorSelected = { outlineColor = it }
                )

                Spacer(Modifier.weight(1f))

                StudioToggleChip(
                    icon = R.drawable.ic_bold,
                    description = "Bold",
                    selected = bold,
                    onClick = { bold = !bold }
                )

                Spacer(Modifier.width(6.dp))

                StudioToggleChip(
                    icon = R.drawable.ic_italic,
                    description = "Italic",
                    selected = italic,
                    onClick = { italic = !italic }
                )
            }

            Spacer(Modifier.height(8.dp))

            StudioSliderRow(
                label = "Size",
                readout = "${fontSize.toInt()}",
                value = fontSize,
                onValueChange = { fontSize = it },
                valueRange = 12f..72f
            )

            StudioSliderRow(
                label = "Fill Opacity",
                readout = "${(fillOpacity * 100f).toInt()}%",
                value = fillOpacity,
                onValueChange = { fillOpacity = it },
                valueRange = 0f..1f
            )

            if (outlineEnabled) {
                StudioSliderRow(
                    label = "Outline",
                    readout = "${(outlineWidth * 100f).toInt()}%",
                    value = outlineWidth,
                    onValueChange = { outlineWidth = it },
                    valueRange = 0.02f..0.35f
                )

                StudioSliderRow(
                    label = "Outline Opacity",
                    readout = "${(outlineOpacity * 100f).toInt()}%",
                    value = outlineOpacity,
                    onValueChange = { outlineOpacity = it },
                    valueRange = 0f..1f
                )
            }
        }

        // Keyboard-safe font chooser. It is opened from the header and uses a
        // bounded, independently scrollable dialog rather than a bottom popup.
        if (fontPopupExpanded) {
            Dialog(
                onDismissRequest = { fontPopupExpanded = false },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(0.92f).heightIn(max = 460.dp),
                    color = StudioColors.Panel,
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, StudioColors.Hairline),
                    shadowElevation = 24.dp
                ) {
                    var activeCategory by remember { mutableStateOf("Modern Sans") }
                    val categories = listOf(
                        "Modern Sans", "Editorial Serif", "Handwriting & Script",
                        "Bold Display & Retro", "Tech & Monospace", "Classic & Local"
                    )
                    val categoryFonts = displayedFonts.filter { it.category == activeCategory }
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Font library", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                                Text("20 Google Fonts + local classics · live previews", color = StudioColors.MutedLabel, fontSize = 12.sp)
                            }
                            StudioIconButton(
                                icon = R.drawable.ic_close,
                                description = "Close",
                                onClick = { fontPopupExpanded = false },
                                size = 40.dp,
                                iconSize = 20.dp,
                                tint = StudioColors.MutedLabel,
                                background = StudioColors.Chip,
                                bordered = true
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            categories.forEach { category ->
                                val active = activeCategory == category
                                Text(
                                    category,
                                    modifier = Modifier.clip(RoundedCornerShape(18.dp))
                                        .background(if (active) Color.White else StudioColors.Chip)
                                        .clickable { activeCategory = category }
                                        .padding(horizontal = 13.dp, vertical = 9.dp),
                                    color = if (active) Color.Black else StudioColors.MutedLabel,
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                        Text(activeCategory, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        LazyRow(
                            modifier = Modifier.fillMaxWidth().height(112.dp),
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                            contentPadding = PaddingValues(end = 2.dp)
                        ) {
                            items(categoryFonts, key = { it.family }) { choice ->
                                val selected = fontFamily == choice.family
                                Column(
                                    Modifier.width(142.dp).fillMaxHeight()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(if (selected) Color(0xFF29292E) else StudioColors.Chip)
                                        .then(if (selected) Modifier.border(1.dp, Color.White, RoundedCornerShape(16.dp)) else Modifier.border(1.dp, StudioColors.Hairline, RoundedCornerShape(16.dp)))
                                        .clickable {
                                            fontFamily = choice.family
                                            FontManager.requestGoogleTypeface(activity, choice.family) { activity.findViewById<ViewGroup>(android.R.id.content)?.invalidate() }
                                            fontPopupExpanded = false
                                        }
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "Aa",
                                        fontSize = 31.sp,
                                        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                                        fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
                                        fontFamily = composeFontFamily(choice.family, bold, italic),
                                        color = Color.White,
                                        maxLines = 1
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(choice.name, color = if (selected) Color.White else StudioColors.MutedLabel, fontSize = 11.sp, maxLines = 1, modifier = Modifier.weight(1f))
                                        if (selected) Icon(painterResource(R.drawable.ic_check), contentDescription = "Selected", tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                        Text("Swipe to browse · selected font is applied to the canvas", color = StudioColors.MutedLabel, fontSize = 11.sp)
                    }
                }
            }
        }

    }
}

/**
 * Fill / Outline control: a squircle chip (icon + label) plus its own live swatch that opens the
 * full color picker. `selected` = this target is the one the swatch row edits; `enabled` dims the
 * chip when the stroke is off.
 */
@Composable
private fun ColorControlGroup(
    icon: Int,
    label: String,
    color: Int,
    selected: Boolean,
    enabled: Boolean,
    indicator: Boolean,
    onIconClick: () -> Unit,
    onColorSelected: (Int) -> Unit
) {
    var paletteExpanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val highlighted = selected || indicator

    Row(
        modifier = Modifier
            .height(44.dp)
            .clip(shape)
            .background(StudioColors.Chip)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) Color.White else StudioColors.Hairline,
                shape = shape
            )
            .padding(start = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Only the icon/label area toggles the feature. The swatch has its own
        // independent click target, so opening the picker cannot toggle it.
        Row(
            modifier = Modifier
                .height(44.dp)
                .clickable(role = Role.Button, onClick = onIconClick),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = if (enabled || highlighted) Color.White else StudioColors.MutedLabel,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                label,
                color = if (enabled) Color.White else StudioColors.MutedLabel,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.width(8.dp))
        }
        Box {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { paletteExpanded = true }
                    .border(2.dp, Color.White, CircleShape)
                    .padding(4.dp)
                    .background(Color(color), CircleShape)
            )
            if (paletteExpanded) {
                StudioColorPickerDialog(
                    title = "$label Color",
                    initialColor = color,
                    onDismiss = { paletteExpanded = false },
                    onApply = { chosen ->
                        onColorSelected(chosen)
                        paletteExpanded = false
                    }
                )
            }
        }
    }
}


@Composable
private fun composeFontFamily(
    family: String,
    bold: Boolean,
    italic: Boolean
): FontFamily {
    if (family.startsWith("google:")) {
        val provider = remember {
            androidx.compose.ui.text.googlefonts.GoogleFont.Provider(
                providerAuthority = "com.google.android.gms.fonts",
                providerPackage = "com.google.android.gms",
                certificates = R.array.com_google_android_gms_fonts_certs
            )
        }
        val name = family.removePrefix("google:")
        return remember(family, bold, italic, provider) {
            val requestedWeight = if (bold) FontWeight.Bold else FontWeight.Normal
            FontFamily(
                GoogleFontFace(
                    googleFont = GoogleFont(name),
                    fontProvider = provider,
                    weight = requestedWeight,
                    style = if (italic) FontStyle.Italic else FontStyle.Normal
                ),
                // Bundled fallback keeps the picker and preview usable offline.
                LocalFont(R.font.cabin_regular)
            )
        }
    }
    return try {
        FontFamily(FontManager.getTypeface(family, bold, italic))
    } catch (_: Exception) {
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        FontFamily(Typeface.create(Typeface.DEFAULT, style))
    }
}

@Composable
private fun StudioColorPickerDialog(
    title: String,
    initialColor: Int,
    onDismiss: () -> Unit,
    onApply: (Int) -> Unit
) {
    val hsv = remember(initialColor) {
        FloatArray(3).also { AndroidColor.colorToHSV(initialColor, it) }
    }
    var hue by remember(initialColor) { mutableFloatStateOf(hsv[0]) }
    var saturation by remember(initialColor) { mutableFloatStateOf(hsv[1]) }
    var value by remember(initialColor) { mutableFloatStateOf(hsv[2]) }
    var hex by remember(initialColor) { mutableStateOf(String.format("#%06X", initialColor and 0xFFFFFF)) }
    val selected = AndroidColor.HSVToColor(floatArrayOf(hue, saturation, value))

    // Presets: the curated studio swatches, then soft tints, then deep tones. No neon primaries.
    val presets: List<Int> = StudioSwatchColors + listOf(
        0xFFFDA4AF.toInt(), 0xFFFDBA74.toInt(), 0xFFFCD34D.toInt(), 0xFF6EE7B7.toInt(),
        0xFF7DD3FC.toInt(), 0xFFA5B4FC.toInt(), 0xFFF9A8D4.toInt(), 0xFFE4E4E7.toInt(),
        0xFFA1A1AA.toInt(),
        0xFFBE123C.toInt(), 0xFFC2410C.toInt(), 0xFFB45309.toInt(), 0xFF047857.toInt(),
        0xFF0369A1.toInt(), 0xFF4338CA.toInt(), 0xFFBE185D.toInt(), 0xFF52525B.toInt(),
        0xFF09090B.toInt()
    )

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.94f).wrapContentHeight(),
            color = StudioColors.Panel, shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, StudioColors.Hairline),
            shadowElevation = 24.dp
        ) {
            Column(Modifier.padding(18.dp).heightIn(max = 600.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text(
                            String.format("#%06X", selected and 0xFFFFFF),
                            color = StudioColors.MutedLabel, fontSize = 12.sp, style = StudioTnum
                        )
                    }
                    Box(Modifier.size(38.dp).clip(CircleShape).background(Color(selected)).border(2.dp, Color.White, CircleShape))
                }
                // Saturation/value field: white-to-hue horizontally, black overlay vertically.
                Canvas(Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(16.dp))
                    .pointerInput(hue) {
                        fun setSV(x: Float, y: Float) {
                            saturation = (x / size.width).coerceIn(0f, 1f)
                            value = (1f - y / size.height).coerceIn(0f, 1f)
                            hex = String.format("#%06X", AndroidColor.HSVToColor(floatArrayOf(hue, saturation, value)) and 0xFFFFFF)
                        }
                        detectTapGestures { setSV(it.x, it.y) }
                    }
                    .pointerInput(hue) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            saturation = (change.position.x / size.width).coerceIn(0f, 1f)
                            value = (1f - change.position.y / size.height).coerceIn(0f, 1f)
                            hex = String.format("#%06X", AndroidColor.HSVToColor(floatArrayOf(hue, saturation, value)) and 0xFFFFFF)
                        }
                    }) {
                    val pureHue = Color(AndroidColor.HSVToColor(floatArrayOf(hue, 1f, 1f)))
                    drawRect(Brush.horizontalGradient(listOf(Color.White, pureHue)))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    val cx = saturation * size.width
                    val cy = (1f - value) * size.height
                    drawCircle(Color.White, radius = 8.dp.toPx(), center = androidx.compose.ui.geometry.Offset(cx, cy), style = Stroke(width = 2.dp.toPx()))
                    drawCircle(Color.Black.copy(alpha = 0.55f), radius = 10.dp.toPx(), center = androidx.compose.ui.geometry.Offset(cx, cy), style = Stroke(width = 1.dp.toPx()))
                }
                // Full hue strip with a ring thumb.
                Canvas(Modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(50))
                    .pointerInput(Unit) {
                        detectTapGestures {
                            hue = (it.x / size.width * 360f).coerceIn(0f, 360f)
                            hex = String.format("#%06X", AndroidColor.HSVToColor(floatArrayOf(hue, saturation, value)) and 0xFFFFFF)
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            hue = (change.position.x / size.width * 360f).coerceIn(0f, 360f)
                            hex = String.format("#%06X", AndroidColor.HSVToColor(floatArrayOf(hue, saturation, value)) and 0xFFFFFF)
                        }
                    }) {
                    val hues = (0..6).map { Color(AndroidColor.HSVToColor(floatArrayOf(it * 60f, 1f, 1f))) }
                    drawRect(Brush.horizontalGradient(hues))
                    val r = size.height / 2f - 2.dp.toPx()
                    val x = (hue / 360f * size.width).coerceIn(r + 2.dp.toPx(), size.width - r - 2.dp.toPx())
                    val c = androidx.compose.ui.geometry.Offset(x, size.height / 2f)
                    drawCircle(Color(AndroidColor.HSVToColor(floatArrayOf(hue, 1f, 1f))), radius = r, center = c)
                    drawCircle(Color.White, radius = r, center = c, style = Stroke(width = 2.5.dp.toPx()))
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("HEX", color = StudioColors.MutedLabel, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.width(42.dp))
                    OutlinedTextField(
                        value = hex,
                        onValueChange = { input ->
                            val normalized = input.uppercase().let { if (it.startsWith("#")) it else "#$it" }
                            hex = normalized.take(7)
                            val digits = normalized.removePrefix("#")
                            if (digits.length == 6 && digits.all { it in "0123456789ABCDEF" }) {
                                val parsed = try { AndroidColor.parseColor("#${digits}") } catch (_: Exception) { null }
                                if (parsed != null) AndroidColor.colorToHSV(parsed, hsv).also { hue = hsv[0]; saturation = hsv[1]; value = hsv[2] }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        textStyle = TextStyle(color = Color.White, fontSize = 14.sp, fontFeatureSettings = "tnum"),
                        modifier = Modifier.weight(1f).height(52.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.White, unfocusedBorderColor = StudioColors.Hairline,
                            focusedContainerColor = StudioColors.Background, unfocusedContainerColor = StudioColors.Background,
                            cursorColor = Color.White, focusedTextColor = Color.White, unfocusedTextColor = Color.White
                        )
                    )
                }
                Text("Presets", color = StudioColors.MutedLabel, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.chunked(9).forEach { rowColors ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            rowColors.forEach { swatch ->
                                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    StudioSwatch(
                                        color = swatch,
                                        selected = swatch == selected,
                                        size = 30.dp,
                                        onClick = {
                                            AndroidColor.colorToHSV(swatch, hsv)
                                            hue = hsv[0]; saturation = hsv[1]; value = hsv[2]
                                            hex = String.format("#%06X", swatch and 0xFFFFFF)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text("Cancel", color = StudioColors.MutedLabel) }
                    Spacer(Modifier.width(6.dp))
                    Button(
                        onClick = { onApply(selected) },
                        shape = RoundedCornerShape(22.dp),
                        contentPadding = PaddingValues(horizontal = 22.dp),
                        modifier = Modifier.height(44.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = StudioColors.OnLight)
                    ) {
                        Text("Apply", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
