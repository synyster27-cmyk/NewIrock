package com.memelab.editor.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.memelab.editor.tools.EraserPreview
import com.memelab.editor.tools.EraserSettings
import com.memelab.editor.tools.EraserShape
import com.memelab.editor.tools.EraserShapeMode
import com.memelab.editor.tools.EraserType
import kotlin.math.min

/**
 * The eraser dropdown: thumbnail previews of the seven eraser presets plus the
 * size / opacity / hardness / texture / shape controls that apply to the
 * selected preset.
 *
 * The panel is a view, not a screen: MainActivity hosts it in the editor stage
 * and pushes every change to [com.memelab.editor.MemeCanvasView], which is the
 * single source of truth for the eraser state.
 */
class EraserDropdownPanel(
    context: Context,
    private val maxHeightPx: Int
) : LinearLayout(context) {

    var onSettingsChanged: ((EraserSettings) -> Unit)? = null
    var onClose: (() -> Unit)? = null

    private var settings = EraserSettings()
    private var updatingUi = false

    private val density = resources.displayMetrics.density
    private val accent = Studio.ACTIVE
    private val textMuted = Studio.MUTED_LABEL
    private val chipBg = Studio.CHIP

    private val titleView: TextView
    private val subtitleView: TextView

    private val cards = mutableMapOf<EraserType, PresetCard>()

    private val sizeRow: SliderRow
    private val opacityRow: SliderRow
    private val hardnessRow: SliderRow
    private val textureRow: SliderRow

    private val shapeSection: LinearLayout
    private val shapeChips = mutableMapOf<EraserShape, ShapeChipView>()
    private lateinit var shapeModeRow: LinearLayout
    private val shapeModeChips = mutableMapOf<EraserShapeMode, TextView>()

    private class PresetCard(
        val root: LinearLayout,
        val thumb: ImageView,
        val label: TextView,
        var bitmap: Bitmap? = null
    )

    init {
        orientation = VERTICAL
        isClickable = true // swallow touches so they never reach the canvas
        elevation = dp(20).toFloat()

        background = Studio.surface(context, Studio.PANEL, 24f)

        setPadding(dp(16), dp(10), dp(16), dp(12))

        addView(Studio.grabHandle(context))

        // ---- header -------------------------------------------------------
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titles = LinearLayout(context).apply { orientation = VERTICAL }

        titleView = Studio.text(context, "Eraser", 16f, Studio.ACTIVE, 700)

        subtitleView = Studio.text(context, "", 11.5f, textMuted).apply {
            setPadding(0, dp(2), 0, 0)
        }

        titles.addView(titleView)
        titles.addView(subtitleView)

        header.addView(titles, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val closeBtn = Studio.iconButton(
            context, com.memelab.editor.R.drawable.ic_close, "Close eraser panel",
            40, 20, Studio.MUTED_LABEL, true
        ) { onClose?.invoke() }

        header.addView(closeBtn, LayoutParams(dp(40), dp(40)))

        addView(
            header,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        )

        // ---- scrollable body -----------------------------------------------
        val body = LinearLayout(context).apply { orientation = VERTICAL }

        val presetScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }

        val presetRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
        }

        EraserType.values().forEach { type ->
            val card = buildPresetCard(type)
            cards[type] = card
            presetRow.addView(card.root)
        }

        presetScroll.addView(presetRow)

        body.addView(
            presetScroll,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        )

        sizeRow = SliderRow("Size", 2, 120, " px") {
            publish(settings.copy(size = it.toFloat()))
        }

        opacityRow = SliderRow("Opacity", 1, 100, "%") {
            publish(settings.copy(opacity = it))
        }

        hardnessRow = SliderRow("Hardness", 0, 100, "%") {
            publish(settings.copy(hardness = it))
        }

        textureRow = SliderRow("Texture", 0, 100, "%") {
            publish(settings.copy(texture = it))
        }

        listOf(sizeRow, opacityRow, hardnessRow, textureRow).forEach {
            body.addView(it.root)
        }

        shapeSection = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
        }

        shapeSection.addView(
            Studio.text(context, "Shape", 12f, textMuted, 500),
            LayoutParams(dp(76), ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        val chipScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }

        val chipRow = LinearLayout(context).apply { orientation = HORIZONTAL }

        EraserShape.values().forEach { shape ->
            val chip = ShapeChipView(context, shape).apply {
                setOnClickListener { publish(settings.copy(shape = shape)) }
            }
            shapeChips[shape] = chip
            chipRow.addView(
                chip,
                LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(8) }
            )
        }

        chipScroll.addView(chipRow)
        shapeSection.addView(
            chipScroll,
            LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

        body.addView(shapeSection)

        shapeModeRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(2))
        }
        shapeModeRow.addView(
            Studio.text(context, "Mode", 12f, textMuted, 500),
            LayoutParams(dp(76), ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        EraserShapeMode.values().forEach { mode ->
            val chip = Studio.chip(context, mode.label, false, 36) {
                publish(settings.copy(shapeMode = mode))
            }
            shapeModeChips[mode] = chip
            shapeModeRow.addView(chip, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply { marginEnd = dp(8) })
        }
        body.addView(shapeModeRow)
        body.addView(Studio.text(
            context,
            "Drag on the canvas to draw a clean shape. Stroke erases the outline; Fill erases the whole shape.",
            10.5f, Color.parseColor("#71717A")
        ).apply { setPadding(0, dp(4), 0, dp(6)) })

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(body)
        }

        addView(
            scroll,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        setSettings(settings)
    }

    // ---- public API ---------------------------------------------------------

    /** Reflect [newSettings] in the UI without notifying [onSettingsChanged]. */
    fun setSettings(newSettings: EraserSettings) {
        val previous = settings
        settings = newSettings.sanitized()
        val type = settings.type

        updatingUi = true

        subtitleView.text = "${type.label} eraser · ${type.subtitle}"

        sizeRow.set(settings.size.toInt())
        opacityRow.set(settings.opacity)

        hardnessRow.root.visibility = if (type.usesHardness) VISIBLE else GONE
        hardnessRow.set(settings.hardness)

        textureRow.root.visibility = if (type.usesTexture) VISIBLE else GONE
        textureRow.setTitle(type.textureLabel.ifBlank { "Texture" })
        textureRow.set(settings.texture)

        shapeSection.visibility = if (type.usesShape) VISIBLE else GONE
        shapeModeRow.visibility = if (type.usesShape) VISIBLE else GONE
        shapeChips.forEach { (shape, chip) ->
            chip.chosen = shape == settings.shape
            chip.invalidate()
        }
        shapeModeChips.forEach { (mode, chip) ->
            Studio.styleChip(chip, mode == settings.shapeMode)
        }

        cards.forEach { (t, card) ->
            val selected = t == type
            card.root.background = cardBackground(selected)
            card.label.setTextColor(if (selected) Studio.ACTIVE else textMuted)
            card.label.setTypeface(Typeface.create("sans-serif-medium", if (selected) Typeface.BOLD else Typeface.NORMAL))
        }

        updatingUi = false

        // Thumbnails are rendered by the real eraser engine, so refresh the
        // ones whose appearance depends on what just changed.
        val firstTime = cards.values.any { it.bitmap == null }

        if (firstTime) {
            EraserType.values().forEach { refreshThumb(it) }
        } else {
            if (previous.type != type) refreshThumb(previous.type)
            refreshThumb(type)
            if (previous.shape != settings.shape) refreshThumb(EraserType.SHAPE)
        }
    }

    fun currentSettings(): EraserSettings = settings

    // ---- internals ----------------------------------------------------------

    private fun publish(next: EraserSettings) {
        if (updatingUi) return
        setSettings(next)
        onSettingsChanged?.invoke(settings)
    }

    private fun thumbSettingsFor(type: EraserType): EraserSettings =
        if (type == settings.type) {
            settings
        } else {
            EraserSettings(shape = settings.shape).withType(type)
        }

    private fun refreshThumb(type: EraserType) {
        val card = cards[type] ?: return

        val fresh = EraserPreview.render(
            thumbSettingsFor(type),
            dp(THUMB_W_DP),
            dp(THUMB_H_DP),
            density
        )

        card.thumb.setImageBitmap(fresh)
        card.bitmap = fresh
    }

    private fun cardBackground(selected: Boolean) =
        GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(if (selected) Studio.CHIP else Color.TRANSPARENT)
            setStroke(dp(2), if (selected) accent else Color.TRANSPARENT)
        }

    private fun buildPresetCard(type: EraserType): PresetCard {
        val root = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(6))
            contentDescription = "${type.label} eraser: ${type.subtitle}"
            isClickable = true
            setOnClickListener {
                if (settings.type != type) {
                    publish(settings.withType(type))
                }
            }
        }

        val thumb = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_XY
            background = GradientDrawable().apply {
                cornerRadius = dp(11).toFloat()
                setColor(Studio.CHIP)
            }
            clipToOutline = true
        }

        root.addView(thumb, LayoutParams(dp(THUMB_W_DP), dp(THUMB_H_DP)))

        val label = Studio.text(context, type.label, 11f, textMuted, 500).apply {
            gravity = Gravity.CENTER
        }

        root.addView(
            label,
            LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        )

        val lp = LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(6) }

        root.layoutParams = lp

        return PresetCard(root, thumb, label)
    }

    /** Thin adapter over the shared precision slider; only user drags reach [onUserChange]. */
    private inner class SliderRow(
        title: String,
        minValue: Int,
        maxValue: Int,
        suffix: String,
        private val onUserChange: (Int) -> Unit
    ) {
        private val row = Studio.SliderRow(
            context, title, minValue, maxValue, minValue, suffix,
            labelWidthDp = 76, readoutWidthDp = 54
        ) { v, fromUser ->
            if (!updatingUi && fromUser) onUserChange(v)
        }

        val root: LinearLayout get() = row.root

        fun setTitle(newTitle: String) = row.setTitle(newTitle)

        fun set(newValue: Int) = row.setValue(newValue)
    }

    private class ShapeChipView(
        context: Context,
        private val shape: EraserShape
    ) : View(context) {

        var chosen = false

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val rect = RectF()
        private val d = context.resources.displayMetrics.density

        init {
            contentDescription = "${shape.label} shape"
            isClickable = true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            rect.set(0f, 0f, width.toFloat(), height.toFloat())

            fill.style = Paint.Style.FILL
            fill.color = if (chosen) Studio.ACTIVE else Studio.CHIP
            canvas.drawRoundRect(rect, 14f * d, 14f * d, fill)

            if (!chosen) {
                // Hairline border for inactive squircles.
                fill.style = Paint.Style.STROKE
                fill.strokeWidth = d
                fill.color = Studio.HAIRLINE
                val inset = d / 2f
                canvas.drawRoundRect(inset, inset, width - inset, height - inset, 14f * d, 14f * d, fill)
                fill.style = Paint.Style.FILL
            }

            val s = min(width, height) * 0.5f
            val path = EraserPreview.shapeIconPath(shape, s)

            canvas.save()
            canvas.translate((width - s) / 2f, (height - s) / 2f)
            // Chosen state is white: the glyph flips to ink so it never disappears.
            fill.color = if (chosen) Studio.ON_LIGHT else Studio.MUTED_LABEL
            canvas.drawPath(path, fill)
            canvas.restore()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val parentCap = MeasureSpec.getSize(heightMeasureSpec)
        val cap = if (parentCap > 0) min(parentCap, maxHeightPx) else maxHeightPx

        super.onMeasure(
            widthMeasureSpec,
            MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST)
        )
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    private companion object {
        const val THUMB_W_DP = 92
        const val THUMB_H_DP = 62
    }
}
