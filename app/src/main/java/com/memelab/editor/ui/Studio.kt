package com.memelab.editor.ui

import android.animation.LayoutTransition
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.annotation.DrawableRes
import com.memelab.editor.R

/** Tabular numerals so readouts never jitter while a value is being scrubbed. */
internal fun TextView.tabular(): TextView {
    fontFeatureSettings = "tnum"
    return this
}

/**
 * MemeLab "Dark Studio" design system for the View-based screens.
 *
 * Everything visual that was previously hard-coded in MainActivity / panels lives here:
 * palette tokens, hairline panels, tool buttons, curated swatches, precision sliders,
 * chips, sheets, dialogs and the floating toast. Behaviour is never owned by this file;
 * callers pass in their existing callbacks.
 */
internal object Studio {

    // ---- palette ---------------------------------------------------------------------------
    val CANVAS = Color.parseColor("#0B0B0D")        // deep obsidian: stage + app background
    val BACKGROUND = Color.parseColor("#0E0E10")    // inputs / recessed wells
    val PANEL = Color.parseColor("#16161A")         // floating panels + dock
    val PANEL_ELEVATED = Color.parseColor("#1A1A1E")
    val PANEL_GLASS = Color.parseColor("#F216161A") // layers panel, slightly see-through
    val CHIP = Color.parseColor("#222228")          // pill / squircle chips
    val HAIRLINE = Color.parseColor("#27272D")      // 1dp borders
    val TRACK = Color.parseColor("#34343B")         // slider rails
    val ACTIVE = Color.WHITE
    val MUTED = Color.parseColor("#9CA3AF")         // inactive icons
    val MUTED_LABEL = Color.parseColor("#A1A1AA")   // inactive labels
    val ON_LIGHT = Color.parseColor("#18181B")      // text on white controls
    val DANGER = Color.parseColor("#F43F5E")

    /** Curated swatch set: white, ink, rose, orange, amber, emerald, sky, indigo, pink. */
    val SWATCHES = intArrayOf(
        Color.parseColor("#FFFFFF"),
        Color.parseColor("#18181B"),
        Color.parseColor("#F43F5E"),
        Color.parseColor("#FB923C"),
        Color.parseColor("#FBBF24"),
        Color.parseColor("#10B981"),
        Color.parseColor("#38BDF8"),
        Color.parseColor("#818CF8"),
        Color.parseColor("#F472B6")
    )

    // ---- metrics ---------------------------------------------------------------------------
    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()
    fun dpf(ctx: Context, v: Float): Float = v * ctx.resources.displayMetrics.density

    // ---- surfaces --------------------------------------------------------------------------
    fun surface(
        ctx: Context,
        fill: Int = PANEL,
        radiusDp: Float = 16f,
        strokeColor: Int = HAIRLINE,
        strokeDp: Float = 1f
    ): GradientDrawable = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dpf(ctx, radiusDp)
        if (strokeDp > 0f) setStroke(maxOf(1, dpf(ctx, strokeDp).toInt()), strokeColor)
    }

    /** Dock-style surface with only the top corners rounded. */
    fun topSurface(ctx: Context, fill: Int = PANEL, radiusDp: Float = 24f): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            val r = dpf(ctx, radiusDp)
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            setStroke(maxOf(1, dpf(ctx, 1f).toInt()), HAIRLINE)
        }

    fun ripple(ctx: Context, content: Drawable?, radiusDp: Float = 14f): Drawable {
        val mask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dpf(ctx, radiusDp)
        }
        return RippleDrawable(ColorStateList.valueOf(Color.parseColor("#24FFFFFF")), content, mask)
    }

    // ---- type ------------------------------------------------------------------------------
    fun text(
        ctx: Context,
        value: CharSequence,
        sizeSp: Float = 13f,
        color: Int = ACTIVE,
        weight: Int = 400
    ): TextView = TextView(ctx).apply {
        text = value
        textSize = sizeSp
        setTextColor(color)
        typeface = when {
            weight >= 700 -> Typeface.create("sans-serif-medium", Typeface.BOLD)
            weight >= 500 -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
            else -> Typeface.create("sans-serif", Typeface.NORMAL)
        }
        includeFontPadding = false
    }

    fun readout(ctx: Context, value: CharSequence = "", color: Int = ACTIVE): TextView =
        text(ctx, value, 12f, color, 500).tabular().apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }

    fun sectionTitle(ctx: Context, value: String): TextView =
        text(ctx, value, 11f, MUTED_LABEL, 500).apply {
            letterSpacing = 0.06f
            isAllCaps = true
        }

    // ---- icons & buttons -------------------------------------------------------------------
    /** Square icon button with a >=44dp touch target and optional tinted chip background. */
    fun iconButton(
        ctx: Context,
        @DrawableRes icon: Int,
        description: String,
        sizeDp: Int = 44,
        iconDp: Int = 22,
        tint: Int = MUTED,
        chipBackground: Boolean = false,
        onClick: () -> Unit
    ): ImageButton = ImageButton(ctx).apply {
        setImageResource(icon)
        contentDescription = description
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        imageTintList = ColorStateList.valueOf(tint)
        val inset = ((sizeDp - iconDp) / 2).coerceAtLeast(0)
        setPadding(dp(ctx, inset), dp(ctx, inset), dp(ctx, inset), dp(ctx, inset))
        background = ripple(ctx, if (chipBackground) surface(ctx, CHIP, 14f, HAIRLINE) else null, 14f)
        layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
        setOnClickListener { onClick() }
    }

    fun styleIconButton(btn: ImageButton, active: Boolean, activeFill: Int = ACTIVE) {
        val ctx = btn.context
        btn.imageTintList = ColorStateList.valueOf(if (active) ON_LIGHT else MUTED)
        btn.background = ripple(ctx, surface(ctx, if (active) activeFill else CHIP, 14f, if (active) activeFill else HAIRLINE), 14f)
    }

    /** White (primary) or chip-gray (secondary) pill button. */
    fun pillButton(
        ctx: Context,
        label: String,
        primary: Boolean,
        @DrawableRes icon: Int? = null,
        heightDp: Int = 44,
        danger: Boolean = false,
        onClick: () -> Unit
    ): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        contentDescription = label
        val fill = when {
            danger -> DANGER
            primary -> ACTIVE
            else -> CHIP
        }
        val fg = if (primary && !danger) ON_LIGHT else ACTIVE
        background = ripple(ctx, surface(ctx, fill, heightDp / 2f, if (primary || danger) fill else HAIRLINE), heightDp / 2f)
        setPadding(dp(ctx, 18), 0, dp(ctx, 18), 0)
        minimumHeight = dp(ctx, heightDp)
        if (icon != null) {
            addView(ImageView(ctx).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(fg)
            }, LinearLayout.LayoutParams(dp(ctx, 18), dp(ctx, 18)).apply { marginEnd = dp(ctx, 8) })
        }
        addView(text(ctx, label, 13.5f, fg, 700))
        setOnClickListener { onClick() }
    }

    /** Pill / squircle chip (tool, style and mode selectors). */
    fun chip(ctx: Context, label: String, selected: Boolean, heightDp: Int = 36, onClick: () -> Unit): TextView =
        TextView(ctx).apply {
            text = label
            textSize = 12f
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0)
            minHeight = dp(ctx, heightDp)
            isClickable = true
            setOnClickListener { onClick() }
            styleChip(this, selected)
        }

    fun styleChip(chip: TextView, selected: Boolean) {
        val ctx = chip.context
        chip.background = ripple(
            ctx,
            surface(ctx, if (selected) ACTIVE else CHIP, 14f, if (selected) ACTIVE else HAIRLINE),
            14f
        )
        chip.setTextColor(if (selected) ON_LIGHT else MUTED_LABEL)
        chip.typeface = Typeface.create("sans-serif-medium", if (selected) Typeface.BOLD else Typeface.NORMAL)
    }

    // ---- swatches --------------------------------------------------------------------------
    /** Circular swatch; selected state gets a crisp 2dp white ring separated by a 2dp gap. */
    fun swatchDrawable(ctx: Context, color: Int, selected: Boolean): Drawable {
        val ring = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.TRANSPARENT)
            if (selected) setStroke(dp(ctx, 2), ACTIVE)
        }
        val fill = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            if (!selected) setStroke(maxOf(1, dp(ctx, 1)), Color.parseColor("#3F3F46"))
        }
        return LayerDrawable(arrayOf(ring, fill)).apply {
            val inset = if (selected) dp(ctx, 4) else 0
            setLayerInset(1, inset, inset, inset, inset)
        }
    }

    fun swatchView(ctx: Context, color: Int, selected: Boolean, sizeDp: Int = 32, marginEndDp: Int = 6): View =
        View(ctx).apply {
            background = swatchDrawable(ctx, color, selected)
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp)).apply {
                marginEnd = dp(ctx, marginEndDp)
            }
        }

    // ---- precision slider ------------------------------------------------------------------
    fun styleSeekBar(seek: SeekBar) {
        val ctx = seek.context
        seek.thumbTintList = null
        seek.progressTintList = null
        seek.progressBackgroundTintList = null
        seek.progressDrawable = ctx.resources.getDrawable(R.drawable.studio_seek_track, ctx.theme)
        seek.thumb = ctx.resources.getDrawable(R.drawable.studio_seek_thumb, ctx.theme)
        seek.splitTrack = false
        seek.thumbOffset = 0
        seek.setPadding(dp(ctx, 12), 0, dp(ctx, 12), 0)
    }

    fun seekBar(ctx: Context, max: Int, progress: Int = 0): SeekBar =
        SeekBar(ctx).apply {
            this.max = max
            this.progress = progress
            styleSeekBar(this)
        }

    /**
     * One-line slider: label, 3dp track with 8dp thumb, and a tabular-numeral readout of fixed width.
     * [onChange] receives (value, fromUser); [setValue] updates the UI without firing it.
     */
    class SliderRow(
        ctx: Context,
        private var title: String,
        private val minValue: Int,
        maxValue: Int,
        initial: Int,
        private val suffix: String = "",
        labelWidthDp: Int = 64,
        readoutWidthDp: Int = 48,
        private val onChange: (Int, Boolean) -> Unit
    ) {
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val label = text(ctx, title, 12f, MUTED_LABEL, 500)
        val seek = seekBar(ctx, maxValue - minValue, initial - minValue)
        val readout = readout(ctx)
        var value = initial
            private set
        private var silent = false

        init {
            root.addView(label, LinearLayout.LayoutParams(dp(ctx, labelWidthDp), ViewGroup.LayoutParams.WRAP_CONTENT))
            root.addView(seek, LinearLayout.LayoutParams(0, dp(ctx, 36), 1f))
            root.addView(readout, LinearLayout.LayoutParams(dp(ctx, readoutWidthDp), ViewGroup.LayoutParams.WRAP_CONTENT))
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    value = p + minValue
                    render()
                    if (!silent) onChange(value, fromUser)
                }

                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
            render()
        }

        fun setTitle(newTitle: String) {
            title = newTitle
            label.text = newTitle
        }

        fun setValue(v: Int) {
            silent = true
            value = v.coerceIn(minValue, minValue + seek.max)
            seek.progress = value - minValue
            render()
            silent = false
        }

        private fun render() {
            readout.text = "$value$suffix"
        }
    }

    // ---- sheets & dialogs ------------------------------------------------------------------
    /** Floating-card handle shown at the top of bottom sheets. */
    fun grabHandle(ctx: Context): View = View(ctx).apply {
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#3F3F46"))
            cornerRadius = dpf(ctx, 2f)
        }
        layoutParams = LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(ctx, 10)
        }
    }

    /** Header row used by every sheet: title (+ optional subtitle) on the left, actions on the right. */
    fun sheetHeader(ctx: Context, title: String, subtitle: String? = null, vararg actions: View): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            col.addView(text(ctx, title, 16f, ACTIVE, 700))
            if (subtitle != null) {
                col.addView(text(ctx, subtitle, 11.5f, MUTED_LABEL).apply { setPadding(0, dp(ctx, 2), 0, 0) })
            }
            addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            actions.forEachIndexed { i, v ->
                addView(v, (v.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 40)))
                    .apply { if (i > 0) marginStart = dp(ctx, 6) })
            }
        }

    /** Gentle fade + rise when floating panels toggle visibility inside [group]. */
    fun enablePanelTransitions(group: ViewGroup, riseDp: Int = 14) {
        val rise = dpf(group.context, riseDp.toFloat())
        val t = LayoutTransition()
        t.disableTransitionType(LayoutTransition.CHANGING)
        t.disableTransitionType(LayoutTransition.CHANGE_APPEARING)
        t.disableTransitionType(LayoutTransition.CHANGE_DISAPPEARING)
        t.setAnimator(
            LayoutTransition.APPEARING,
            ObjectAnimator.ofPropertyValuesHolder(
                null as Any?,
                PropertyValuesHolder.ofFloat(View.ALPHA, 0f, 1f),
                PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, rise, 0f)
            )
        )
        t.setAnimator(
            LayoutTransition.DISAPPEARING,
            ObjectAnimator.ofPropertyValuesHolder(null as Any?, PropertyValuesHolder.ofFloat(View.ALPHA, 1f, 0f))
        )
        t.setDuration(LayoutTransition.APPEARING, 240)
        t.setDuration(LayoutTransition.DISAPPEARING, 150)
        group.layoutTransition = t
    }

    /**
     * Presents [content] as a floating bottom card (24dp radius, hairline border) in a dim,
     * slide-up dialog. [maxHeightFraction] caps the card; content scrolls beyond it.
     */
    fun showSheet(activity: Activity, content: View, maxHeightFraction: Float = 0.86f): Dialog {
        val dialog = Dialog(activity)
        val ctx = activity
        val card = FrameLayout(ctx).apply {
            background = surface(ctx, PANEL, 24f)
            clipToOutline = true
            elevation = dpf(ctx, 24f)
        }
        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        card.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val holder = FrameLayout(ctx).apply {
            setPadding(dp(ctx, 10), dp(ctx, 10), dp(ctx, 10), dp(ctx, 10))
            addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.setContentView(holder)
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setDimAmount(0.6f)
            addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes = attributes.apply { windowAnimations = R.style.StudioSheetAnimation }
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            statusBarColor = CANVAS
        }
        dialog.setOnShowListener {
            val maxPx = (activity.resources.displayMetrics.heightPixels * maxHeightFraction).toInt()
            holder.measure(
                View.MeasureSpec.makeMeasureSpec(activity.resources.displayMetrics.widthPixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            if (holder.measuredHeight > maxPx) {
                dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, maxPx)
            }
        }
        dialog.show()
        return dialog
    }

    /** Dark text prompt that replaces the stock AlertDialog (used for renaming layers). */
    fun promptSheet(
        activity: Activity,
        title: String,
        initial: String,
        confirmLabel: String,
        onConfirm: (String) -> Unit
    ) {
        val ctx = activity
        val panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 18), dp(ctx, 12), dp(ctx, 18), dp(ctx, 18))
        }
        panel.addView(grabHandle(ctx))
        panel.addView(text(ctx, title, 16f, ACTIVE, 700), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(ctx, 12) })
        val edit = EditText(ctx).apply {
            setText(initial)
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
            textSize = 15f
            setTextColor(ACTIVE)
            setHintTextColor(Color.parseColor("#71717A"))
            setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0)
            background = surface(ctx, BACKGROUND, 14f)
        }
        panel.addView(edit, LinearLayout.LayoutParams(-1, dp(ctx, 48)).apply { bottomMargin = dp(ctx, 14) })
        val row = LinearLayout(ctx).apply { gravity = Gravity.END }
        var dialogRef: Dialog? = null
        row.addView(pillButton(ctx, "Cancel", false) { dialogRef?.dismiss() })
        row.addView(
            pillButton(ctx, confirmLabel, true) {
                onConfirm(edit.text.toString())
                dialogRef?.dismiss()
            },
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(ctx, 8) }
        )
        panel.addView(row)
        dialogRef = showSheet(activity, panel, 0.6f)
        dialogRef?.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    // ---- toast -----------------------------------------------------------------------------
    /** Floating pill replacing the system Toast: hairline border, fade + rise, auto-dismiss. */
    fun toast(activity: Activity, message: String, durationMs: Long = 2200L) {
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val ctx = activity
        val pill = text(ctx, message, 13f, ACTIVE, 500).apply {
            setPadding(dp(ctx, 18), dp(ctx, 12), dp(ctx, 18), dp(ctx, 12))
            background = surface(ctx, PANEL_ELEVATED, 22f)
            elevation = dpf(ctx, 20f)
            alpha = 0f
            translationY = dpf(ctx, 12f)
        }
        root.addView(
            pill,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
                .apply { bottomMargin = dp(ctx, 150) }
        )
        pill.animate().alpha(1f).translationY(0f).setDuration(220).start()
        pill.postDelayed({
            pill.animate().alpha(0f).translationY(dpf(ctx, 8f)).setDuration(200)
                .withEndAction { (pill.parent as? ViewGroup)?.removeView(pill) }.start()
        }, durationMs)
    }
}

/**
 * Bottom-dock tool: 24dp icon over a 10sp label inside a 56dp touch target.
 * Active = white glyph + label on a chip; inactive = muted zinc.
 */
internal class StudioToolButton(
    context: Context,
    @DrawableRes icon: Int?,
    labelText: String,
    description: String = labelText
) : LinearLayout(context) {

    private val iconView = ImageView(context)
    private val label = Studio.text(context, labelText, 10f, Studio.MUTED_LABEL, 500)
    private var active = false

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        contentDescription = description
        val d = { v: Int -> Studio.dp(context, v) }
        setPadding(d(6), d(6), d(6), d(5))
        minimumWidth = d(56)
        minimumHeight = d(56)

        if (icon != null) iconView.setImageResource(icon)
        iconView.scaleType = ImageView.ScaleType.FIT_CENTER
        addView(iconView, LayoutParams(d(24), d(24)))
        addView(label, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = d(4) })
        label.maxLines = 1
        applyState()
    }

    fun setActive(value: Boolean) {
        active = value
        applyState()
    }

    fun setIcon(@DrawableRes icon: Int) {
        iconView.setImageResource(icon)
        applyState()
    }

    fun setLabel(text: String, description: String = text) {
        label.text = text
        contentDescription = description
    }

    /** Turns the icon slot into a live color swatch (used by the Color tool). */
    fun setSwatch(color: Int) {
        iconView.imageTintList = null
        iconView.setImageDrawable(null)
        iconView.background = Studio.swatchDrawable(context, color, true)
    }

    private fun applyState() {
        if (iconView.drawable != null) {
            iconView.imageTintList = ColorStateList.valueOf(if (active) Studio.ACTIVE else Studio.MUTED)
        }
        label.setTextColor(if (active) Studio.ACTIVE else Studio.MUTED_LABEL)
        background = Studio.ripple(
            context,
            if (active) Studio.surface(context, Studio.CHIP, 16f, Studio.HAIRLINE) else null,
            16f
        )
    }
}
