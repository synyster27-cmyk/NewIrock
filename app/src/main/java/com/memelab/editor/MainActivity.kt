package com.memelab.editor

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.widget.ScrollView
import android.os.Bundle
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.HapticFeedbackConstants
import android.animation.ValueAnimator
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.Window
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.memelab.editor.export.ExportManager
import com.memelab.editor.text.TextTool
import com.memelab.editor.tools.EraserPreview
import com.memelab.editor.tools.ShapesRenderer
import com.memelab.editor.ui.CropOverlayView
import com.memelab.editor.ui.ObjectRemoverOverlayView
import com.memelab.editor.ui.ObjectRemoverBrushSlider
import com.memelab.editor.ui.ConfettiOverlayView
import com.memelab.editor.ui.EraserDropdownPanel
import com.memelab.editor.ui.Studio
import com.memelab.editor.ui.StrokePreviewView
import com.memelab.editor.ui.StudioToolButton
import com.memelab.editor.ui.tabular
import kotlin.math.roundToInt
import java.util.concurrent.Executors
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.photo.Photo

/**
 * MemeLab editor screen — "Dark Studio" layout.
 *
 *  ┌ header ─ wordmark · undo · redo · Export ┐
 *  │ stage   obsidian canvas well (photo = hero) │  ← floating sheets (Color, Brush Studio,
 *  │                                             │    Layers, Eraser presets) rise over it
 *  └ dock ── size strip (contextual) · tool row ┘
 *
 * All drawing / layer / text / export behaviour still lives in MemeCanvasView, TextTool,
 * EraserDropdownPanel and ExportManager; this class only arranges and styles the controls.
 */
class MainActivity : ComponentActivity() {

    private lateinit var editor: MemeCanvasView
    private lateinit var canvasCard: FrameLayout
    private lateinit var stage: FrameLayout
    private lateinit var brushSizeLabel: TextView
    private lateinit var sizeTitle: TextView
    private lateinit var sizeStrip: LinearLayout
    private lateinit var captionSheet: LinearLayout
    private lateinit var colorSheet: LinearLayout
    private lateinit var layersPanel: LinearLayout
    private lateinit var layersListContainer: LinearLayout
    private lateinit var layersToggleButton: StudioToolButton
    private lateinit var activeColorButton: StudioToolButton
    private lateinit var opacityRow: Studio.SliderRow
    private lateinit var layersTitle: TextView
    private lateinit var layersSubtitle: TextView
    private lateinit var layersAddBtn: ImageButton
    private lateinit var layersMergeBtn: ImageButton
    private lateinit var layersSmartLockBtn: ImageButton
    private lateinit var layersOpacityBox: LinearLayout
    private lateinit var layersMergeBar: LinearLayout
    private lateinit var mergeActionPill: LinearLayout
    private lateinit var mergeActionLabel: TextView

    // Picsart-style multi-select merge.
    private var mergeMode = false
    private val mergeSelection = mutableSetOf<Int>()
    private lateinit var brushSubBar: LinearLayout
    private lateinit var eraserSettingsBar: LinearLayout
    private lateinit var pixelateSettingsBar: LinearLayout
    private var pixelateModeLabel = "Brush"
    private var pixelateBlockSize = 18
    private var pixelateBrushSize = 72
    private var pixelateTintOpacity = 0
    private var pixelateEditModeLabel = "Select"
    private lateinit var eraserPanel: EraserDropdownPanel
    private lateinit var eraserSummaryThumb: ImageView
    private lateinit var eraserSummaryName: TextView
    private lateinit var eraserSummaryDetail: TextView
    private lateinit var shapeEraserActions: LinearLayout
    private lateinit var sizeSeekBar: SeekBar
    private lateinit var zoomReadout: TextView
    private lateinit var handButton: ImageButton
    private lateinit var sparkleButton: TextView
    private var confettiOverlay: ConfettiOverlayView? = null
    private var sparklePulseAnimator: ValueAnimator? = null
    private val objectRemovalExecutor = Executors.newSingleThreadExecutor()
    private var objectRemoverOverlay: ObjectRemoverOverlayView? = null
    private var objectRemoverSource: Bitmap? = null
    private var objectRemoverInitialVisibility = View.VISIBLE
    private var openCvReady = false
    private var objectRemovalBusy = false

    private var strokePreview: StrokePreviewView? = null
    private var brushStudioSize: Studio.SliderRow? = null

    private var isSyncingSizeUi = false
    private var brushSizePx = 18
    private var brushOpacityPct = 100
    private var brushHardnessPct = 85

    private val toolButtons = mutableMapOf<EditorTool, StudioToolButton>()
    private lateinit var viewportLockButton: StudioToolButton
    private val brushStyleButtons = mutableMapOf<BrushStyle, TextView>()

    // Remembered between openings so the Shapes sheet survives a trip to the full color picker.
    private var shapeName = "Square"
    private var shapeScalePct = 40
    private var shapeOpacityPct = 100
    private var shapeFillMode = true

    /** Curated studio swatches (shared with Text Studio). */
    private val palette = Studio.SWATCHES

    private var selectedColor = Color.parseColor("#F43F5E")
    private var selectedTool = EditorTool.MOVE
    private var selectedBrushStyle = BrushStyle.PEN
    private var returnToColorPickerAfterSample = false

    private val imagePicker =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri?.let {
                try {
                    contentResolver.openInputStream(it)?.use { stream ->
                        val bitmap = BitmapFactory.decodeStream(stream)

                        if (bitmap != null) {
                            editor.addImage(bitmap)
                            selectTool(EditorTool.MOVE)
                        } else {
                            Studio.toast(this, "Couldn't decode that image")
                        }
                    }
                } catch (_: Exception) {
                    Studio.toast(this, "Couldn't open that image")
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openCvReady = try { OpenCVLoader.initLocal() } catch (_: Throwable) { false }

        window.statusBarColor = Studio.CANVAS
        window.navigationBarColor = Studio.PANEL

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Studio.CANVAS)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // ── Header ────────────────────────────────────────────────────────────────────────────
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Studio.CANVAS)
            setPadding(dp(20), dp(5), dp(12), dp(5))
        }

        // Top row keeps the brand and primary actions together.
        val headerTopRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
        }

        headerTopRow.addView(
            Studio.text(this, "ì-RŐck☆", 19f, Studio.ACTIVE, 700).apply { letterSpacing = 0.01f },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        sparkleButton = TextView(this).apply {
            text = "✦"
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFD166.toInt())
            contentDescription = "Celebrate with confetti"
            isFocusable = true
            background = Studio.ripple(this@MainActivity, null, 18f)
            setPadding(dp(7), 0, dp(7), 0)
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                val decor = window.decorView as? ViewGroup
                if (decor != null) {
                    var overlay = confettiOverlay
                    if (overlay == null || overlay.parent == null) {
                        overlay = ConfettiOverlayView(this@MainActivity)
                        decor.addView(overlay, ViewGroup.LayoutParams(-1, -1))
                        confettiOverlay = overlay
                    }
                    val location = IntArray(2)
                    getLocationOnScreen(location)
                    val decorLocation = IntArray(2)
                    decor.getLocationOnScreen(decorLocation)
                    overlay?.burst(
                        location[0] + width / 2f - decorLocation[0],
                        location[1] + height / 2f - decorLocation[1]
                    )
                }
            }
        }
        headerTopRow.addView(sparkleButton, LinearLayout.LayoutParams(dp(40), dp(44)).apply {
            marginStart = dp(5)
            marginEnd = dp(5)
        })
        sparklePulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1050L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            addUpdateListener { animation ->
                val pulse = animation.animatedValue as Float
                val scale = 1f + pulse * .10f
                sparkleButton.scaleX = scale
                sparkleButton.scaleY = scale
                sparkleButton.alpha = .78f + pulse * .22f
            }
            start()
        }

        headerTopRow.addView(
            Studio.iconButton(this, R.drawable.ic_undo, "Undo", 44, 22, Studio.ACTIVE) { editor.undo() }
        )
        headerTopRow.addView(
            Studio.iconButton(this, R.drawable.ic_redo, "Redo", 44, 22, Studio.ACTIVE) { editor.redo() }
        )

        headerTopRow.addView(
            Studio.pillButton(this, "Export", true, R.drawable.ic_export, heightDp = 38) { exportImage() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)).apply {
                marginStart = dp(8)
            }
        )
        header.addView(headerTopRow)

        // Zoom controls live in the header, not over the artwork being edited.
        header.addView(
            buildZoomPill(),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2)
                bottomMargin = dp(2)
            }
        )

        root.addView(header)

        // ── Canvas ────────────────────────────────────────────────────────────────────────────
        editor = MemeCanvasView(this).apply {
            setColor(selectedColor)
            setTool(selectedTool)
            setBrushStyle(selectedBrushStyle)

            onLayersChanged = {
                refreshLayersPanel()
            }
            onShapeEditRequested = { index ->
                showShapesDialog(index)
            }
            onActiveToolChanged = { changedTool ->
                // Keep the visible toolbar, brush/eraser panels and internal state
                // synchronized when the canvas automatically returns to Move mode.
                selectTool(changedTool)
            }

            onCaptionTap = { index, _, _, _ ->
                val existing = editor.getCaptionAt(index)

                if (existing != null) {
                    TextTool.show(
                        activity = this@MainActivity,
                        existing = existing,
                        onFillColorChanged = { newColor ->
                            applySelectedColor(newColor)
                        }
                    ) { updated ->
                        editor.updateCaptionItemAt(index, updated)
                        selectTool(EditorTool.MOVE)
                    }
                }
            }

            onColorSampled = { sampledColor, finishedPicking ->
                applySelectedColor(sampledColor)

                if (finishedPicking) {
                    if (returnToColorPickerAfterSample) {
                        returnToColorPickerAfterSample = false
                        selectTool(EditorTool.BRUSH)
                        openColorSheet(sampledColor)
                    } else {
                        selectTool(EditorTool.BRUSH)
                    }
                }
            }
        }

        // The canvas sits in an obsidian well with a hairline frame; the photo stays the hero.
        canvasCard = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.WHITE)
            }
            foreground = Studio.surface(this@MainActivity, Color.TRANSPARENT, 16f, Studio.HAIRLINE)
            clipToOutline = true

            addView(
                editor,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }

        captionSheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            elevation = dp(16).toFloat()
            background = Studio.surface(this@MainActivity, Studio.PANEL, 24f)
            setPadding(dp(16), dp(14), dp(16), dp(16))
        }

        colorSheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            elevation = dp(20).toFloat()
            background = Studio.surface(this@MainActivity, Studio.PANEL, 24f)
            setPadding(dp(16), dp(10), dp(16), dp(14))
        }

        layersPanel = buildLayersPanel()

        eraserPanel = EraserDropdownPanel(
            this,
            (resources.displayMetrics.heightPixels * 0.5f).toInt()
        ).apply {
            visibility = View.GONE

            onSettingsChanged = { newSettings ->
                editor.setEraserSettings(newSettings)
                refreshEraserSummary()
                syncSizeUi()
            }

            onClose = { hideEraserPanel() }
        }

        // Tapping the canvas dismisses the dropdown; the preset stays active.
        editor.setOnTouchListener { _, ev ->
            if (
                ev.actionMasked == MotionEvent.ACTION_DOWN &&
                eraserPanel.visibility == View.VISIBLE
            ) {
                hideEraserPanel()
            }
            false
        }

        stage = FrameLayout(this).apply {
            setBackgroundColor(Studio.CANVAS)
            setPadding(dp(16), dp(6), dp(16), dp(14))
            clipChildren = false
            clipToPadding = false

            addView(
                canvasCard,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )

            addView(
                layersPanel,
                FrameLayout.LayoutParams(
                    dp(252),
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.END
                )
            )

            addView(
                colorSheet,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM
                )
            )

            addView(
                captionSheet,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM
                )
            )

            addView(
                eraserPanel,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM
                )
            )
        }

        brushSubBar = buildBrushSubBar()
        // Brush Studio is a floating panel over the canvas, not an inline toolbar.
        stage.addView(
            brushSubBar,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )

        editor.onViewportChanged = { zoom ->
            zoomReadout.text = "${(zoom * 100f).roundToInt()}%"
        }

        Studio.enablePanelTransitions(stage)

        root.addView(
            stage,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        // ── Dock ──────────────────────────────────────────────────────────────────────────────
        val bottomPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Studio.topSurface(this@MainActivity, Studio.PANEL, 24f)
            elevation = dp(12).toFloat()
            setPadding(0, dp(10), 0, dp(8))
        }

        eraserSettingsBar = buildEraserSettingsBar()
        bottomPanel.addView(eraserSettingsBar)
        pixelateSettingsBar = buildPixelateSettingsBar().apply { visibility = View.GONE }
        bottomPanel.addView(pixelateSettingsBar)

        // Contextual size strip: only shown for Brush and Eraser.
        sizeStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(20), dp(0), dp(20), dp(4))
        }

        sizeTitle = Studio.text(this, "Size", 12f, Studio.MUTED_LABEL, 500)
        sizeStrip.addView(
            sizeTitle,
            LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        sizeSeekBar = Studio.seekBar(this, max = 118, progress = 16).apply {
            setOnSeekBarChangeListener(
                object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(
                        s: SeekBar?,
                        p: Int,
                        fromUser: Boolean
                    ) {
                        if (isSyncingSizeUi) return

                        val px = p + 2

                        if (selectedTool == EditorTool.ERASER) {
                            editor.setEraserSize(px.toFloat())
                            eraserPanel.setSettings(editor.getEraserSettings())
                        } else {
                            brushSizePx = px
                            editor.setBrushSize(px.toFloat())
                            brushStudioSize?.setValue(px)
                            strokePreview?.apply { sizePx = px.toFloat(); refresh() }
                        }

                        brushSizeLabel.text = sizeLabelText(px)
                    }

                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                }
            )
        }

        sizeStrip.addView(
            sizeSeekBar,
            LinearLayout.LayoutParams(0, dp(36), 1f)
        )

        brushSizeLabel = Studio.readout(this, "18 px")
        sizeStrip.addView(
            brushSizeLabel,
            LinearLayout.LayoutParams(dp(52), ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        bottomPanel.addView(sizeStrip)

        val toolScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setPadding(dp(10), dp(2), dp(10), dp(0))
            clipToPadding = false
        }

        val toolRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        fun dockDivider(): View = View(this).apply {
            setBackgroundColor(Studio.HAIRLINE)
            layoutParams = LinearLayout.LayoutParams(dp(1), dp(28)).apply {
                marginStart = dp(6)
                marginEnd = dp(6)
            }
        }

        fun dockButton(btn: StudioToolButton): StudioToolButton {
            btn.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(2) }
            toolRow.addView(btn)
            return btn
        }

        activeColorButton = dockButton(
            StudioToolButton(this, null, "Color", "Color Picker").apply {
                setOnClickListener { toggleColorSheet() }
            }
        )

        toolRow.addView(dockDivider())

        val modeButtons = listOf(
            Triple(EditorTool.MOVE, R.drawable.ic_move, "Move"),
            Triple(EditorTool.BRUSH, R.drawable.ic_brush, "Brush"),
            Triple(EditorTool.ERASER, R.drawable.ic_eraser, "Eraser"),
            Triple(EditorTool.PIXELATE, R.drawable.ic_mosaic, "Mosaic")
        )

        modeButtons.forEach { (mode, iconRes, label) ->
            val btn = dockButton(StudioToolButton(this, iconRes, label))

            btn.setOnClickListener {
                returnToColorPickerAfterSample = false

                if (mode == EditorTool.ERASER) {
                    onEraserButtonTapped()
                } else {
                    selectTool(mode)
                }
            }

            if (mode == EditorTool.ERASER) {
                // Holding the eraser button always opens the preset dropdown.
                btn.setOnLongClickListener {
                    returnToColorPickerAfterSample = false
                    selectTool(EditorTool.ERASER)
                    showEraserPanel()
                    true
                }
            }

            toolButtons[mode] = btn
            if (mode == EditorTool.MOVE) {
                viewportLockButton = dockButton(StudioToolButton(this, R.drawable.ic_lock, "Move Lock", "Canvas movement locked. Brush and Eraser remain available."))
                viewportLockButton.setActive(true)
                viewportLockButton.setOnClickListener {
                    setHandMode(!editor.isHandMode())
                }
            }
        }

        toolRow.addView(dockDivider())

        dockButton(StudioToolButton(this, R.drawable.ic_text, "Text")).setOnClickListener {
            hideEraserPanel()

            TextTool.show(
                activity = this,
                defaultColor = selectedColor,
                onFillColorChanged = { newColor ->
                    applySelectedColor(newColor)
                }
            ) { newCaption ->
                editor.addCaptionItem(newCaption)
                selectTool(EditorTool.MOVE)
            }
        }

        dockButton(StudioToolButton(this, R.drawable.ic_shapes, "Shapes")).setOnClickListener {
            showShapesDialog()
        }

        dockButton(StudioToolButton(this, R.drawable.ic_add_photo_plus, "Photo", "Image")).setOnClickListener {
            imagePicker.launch("image/*")
        }

        dockButton(StudioToolButton(this, R.drawable.ic_crop, "Crop")).setOnClickListener {
            showCropDialog()
        }

        dockButton(StudioToolButton(this, R.drawable.ic_object_remover, "Remove", "Object Remover")).setOnClickListener {
            showObjectRemover()
        }

        toolRow.addView(dockDivider())

        layersToggleButton = dockButton(StudioToolButton(this, R.drawable.ic_layers, "Layers")).apply {
            setOnClickListener { toggleLayersPanel() }
        }

        dockButton(StudioToolButton(this, R.drawable.ic_clear, "Clear")).setOnClickListener {
            editor.clearArtwork()
        }

        toolScroll.addView(toolRow)
        bottomPanel.addView(toolScroll)

        root.addView(bottomPanel)

        setContentView(root)

        applySelectedColor(selectedColor)
        selectBrushStyle(selectedBrushStyle)
        selectTool(EditorTool.MOVE)
        refreshLayersPanel()
        refreshLayersToggleState()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            root.setOnApplyWindowInsetsListener { _, insets ->
                val sysBars = insets.getInsets(WindowInsets.Type.systemBars())

                header.setPadding(dp(20), dp(6) + sysBars.top, dp(12), dp(6))
                bottomPanel.setPadding(0, dp(10), 0, dp(8) + sysBars.bottom)

                insets
            }
        } else {
            @Suppress("DEPRECATION")
            root.setOnApplyWindowInsetsListener { _, insets ->
                @Suppress("DEPRECATION")
                val topInset = insets.systemWindowInsetTop

                @Suppress("DEPRECATION")
                val bottomInset = insets.systemWindowInsetBottom

                header.setPadding(dp(20), dp(6) + topInset, dp(12), dp(6))
                bottomPanel.setPadding(0, dp(10), 0, dp(8) + bottomInset)

                insets
            }
        }
    }

    // ── Zoom ──────────────────────────────────────────────────────────────────────────────────

    /** Floating zoom control: Hand (pan/pinch) · − · 100% (tap = fit) · +. */
    private fun buildZoomPill(): LinearLayout {
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            elevation = dp(10).toFloat()
            background = Studio.surface(this@MainActivity, Studio.PANEL_GLASS, 22f)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }

        handButton = Studio.iconButton(this, R.drawable.ic_hand, "Hand tool: drag to pan, pinch to zoom", 32, 16, Studio.MUTED_LABEL) {
            setHandMode(!editor.isHandMode())
        }

        pill.addView(handButton)
        pill.addView(Studio.iconButton(this, R.drawable.ic_minus, "Zoom out", 32, 14, Studio.MUTED_LABEL) {
            editor.zoomBy(1f / 1.5f)
        })

        zoomReadout = Studio.readout(this, "100%").apply {
            gravity = Gravity.CENTER
            isClickable = true
            contentDescription = "Zoom level. Tap to fit canvas to screen"
            setOnClickListener { editor.resetZoom() }
        }
        pill.addView(zoomReadout, LinearLayout.LayoutParams(dp(44), dp(30)))

        pill.addView(Studio.iconButton(this, R.drawable.ic_plus, "Zoom in", 32, 14, Studio.MUTED_LABEL) {
            editor.zoomBy(1.5f)
        })

        return pill
    }

    private fun setHandMode(on: Boolean) {
        editor.setHandMode(on)
        if (::handButton.isInitialized) {
            if (on) Studio.styleIconButton(handButton, true) else {
                handButton.imageTintList = ColorStateList.valueOf(Studio.MUTED_LABEL)
                handButton.background = Studio.ripple(this, null, 14f)
            }
        }
        if (::viewportLockButton.isInitialized) {
            viewportLockButton.setIcon(if (on) R.drawable.ic_unlock else R.drawable.ic_lock)
            viewportLockButton.setLabel(
                if (on) "Move Unlock" else "Move Lock",
                if (on) "Canvas movement unlocked. Drag to pan and pinch to zoom." else "Canvas movement locked. Brush and Eraser remain available."
            )
            viewportLockButton.setActive(!on)
        }
        if (on) Studio.toast(this, "Move unlocked: drag to pan, pinch to zoom")
        else Studio.toast(this, "Move locked: canvas stays in place")
    }

    // ── Eraser summary + panel ────────────────────────────────────────────────────────────────

    /**
     * Compact row shown above the dock while the eraser tool is active: the active preset's
     * thumbnail and name. Tapping it opens the full dropdown.
     */
    private fun buildEraserSettingsBar(): LinearLayout {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(16), dp(0), dp(16), dp(8))
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(14), dp(8))
            isClickable = true
            contentDescription = "Eraser presets"
            background = Studio.ripple(
                this@MainActivity,
                Studio.surface(this@MainActivity, Studio.PANEL_ELEVATED, 16f),
                16f
            )
            setOnClickListener { toggleEraserPanel() }
        }

        eraserSummaryThumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_XY
            clipToOutline = true
            background = Studio.surface(this@MainActivity, Studio.CHIP, 10f, Studio.HAIRLINE, 0f)
        }

        card.addView(eraserSummaryThumb, LinearLayout.LayoutParams(dp(54), dp(38)))

        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
        }

        eraserSummaryName = Studio.text(this, "", 13.5f, Studio.ACTIVE, 700)
        eraserSummaryDetail = Studio.text(this, "", 11.5f, Studio.MUTED_LABEL).tabular().apply {
            setPadding(0, dp(3), 0, 0)
        }

        texts.addView(eraserSummaryName)
        texts.addView(eraserSummaryDetail)

        card.addView(
            texts,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

        card.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_chevron_up)
                imageTintList = ColorStateList.valueOf(Studio.MUTED)
            },
            LinearLayout.LayoutParams(dp(20), dp(20))
        )

        container.addView(
            card,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        shapeEraserActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(0, dp(8), 0, 0)
        }
        shapeEraserActions.addView(
            Studio.pillButton(this, "Cancel", false, null, heightDp = 36) {
                editor.cancelShapeEraserPreview()
            }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(8) }
        )
        shapeEraserActions.addView(
            Studio.pillButton(this, "Apply", true, null, heightDp = 36) {
                if (!editor.applyShapeEraserPreview()) {
                    Toast.makeText(this@MainActivity, "Select an unlocked layer to erase", Toast.LENGTH_SHORT).show()
                }
                refreshEraserSummary()
            }, LinearLayout.LayoutParams(0, dp(36), 1f)
        )
        container.addView(shapeEraserActions, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        refreshEraserSummary()

        return container
    }

    private fun refreshEraserSummary() {
        val s = editor.getEraserSettings()
        val density = resources.displayMetrics.density

        val thumb = EraserPreview.render(s, dp(54), dp(38), density)
        eraserSummaryThumb.setImageBitmap(thumb)

        eraserSummaryName.text = "${s.type.label} eraser"

        val parts = mutableListOf("${s.size.toInt()} px", "${s.opacity}%")
        if (s.type.usesShape) parts.add(s.shape.label)

        eraserSummaryDetail.text = parts.joinToString("  ·  ")
        if (::shapeEraserActions.isInitialized) {
            shapeEraserActions.visibility = if (s.type.usesShape) View.VISIBLE else View.GONE
        }
    }

    private fun showEraserPanel() {
        layersPanel.visibility = View.GONE
        refreshLayersToggleState()
        colorSheet.visibility = View.GONE
        captionSheet.visibility = View.GONE
        brushSubBar.visibility = View.GONE

        eraserPanel.setSettings(editor.getEraserSettings())
        eraserPanel.visibility = View.VISIBLE
    }

    private fun hideEraserPanel() {
        if (::eraserPanel.isInitialized) {
            eraserPanel.visibility = View.GONE
        }
    }

    private fun toggleEraserPanel() {
        if (eraserPanel.visibility == View.VISIBLE) {
            hideEraserPanel()
        } else {
            showEraserPanel()
        }
    }

    private fun onEraserButtonTapped() {
        if (selectedTool != EditorTool.ERASER) {
            selectTool(EditorTool.ERASER)
            showEraserPanel()
        } else {
            toggleEraserPanel()
        }
    }

    private fun sizeLabelText(px: Int): String = "$px px"

    /** Points the shared size slider at the active tool's own size. */
    private fun syncSizeUi() {
        if (!::sizeSeekBar.isInitialized) return

        val px = if (selectedTool == EditorTool.ERASER) {
            editor.getEraserSettings().size.toInt()
        } else {
            brushSizePx
        }.coerceIn(2, 120)

        isSyncingSizeUi = true
        sizeSeekBar.progress = px - 2
        isSyncingSizeUi = false

        sizeTitle.text = if (selectedTool == EditorTool.ERASER) "Eraser" else "Size"
        brushSizeLabel.text = sizeLabelText(px)
    }

    // ── Color sheet ───────────────────────────────────────────────────────────────────────────

    private fun toggleColorSheet() {
        if (colorSheet.visibility == View.VISIBLE) {
            colorSheet.visibility = View.GONE
        } else {
            openColorSheet(selectedColor)
        }
    }

    private fun openColorSheet(initialColor: Int) {
        hideEraserPanel()
        layersPanel.visibility = View.GONE
        refreshLayersToggleState()
        captionSheet.visibility = View.GONE
        brushSubBar.visibility = View.GONE

        var currentColor = Color.rgb(
            Color.red(initialColor),
            Color.green(initialColor),
            Color.blue(initialColor)
        )

        var modeHsb = true

        colorSheet.removeAllViews()
        colorSheet.visibility = View.VISIBLE

        colorSheet.addView(Studio.grabHandle(this))

        // Header: live preview chip + hex readout on the left, actions on the right.
        val previewBox = View(this)
        val hexText = Studio.readout(this, "", Studio.MUTED_LABEL).apply {
            gravity = Gravity.START
            setPadding(0, dp(3), 0, 0)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        topBar.addView(previewBox, LinearLayout.LayoutParams(dp(40), dp(40)))

        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        titles.addView(Studio.text(this, "Color", 16f, Studio.ACTIVE, 700))
        titles.addView(hexText)

        topBar.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val eyedropperPickBtn = Studio.iconButton(
            this, R.drawable.ic_eyedropper, "Sample from canvas", 40, 20, Studio.ACTIVE, true
        ) {
            colorSheet.visibility = View.GONE
            returnToColorPickerAfterSample = true
            selectTool(EditorTool.EYEDROPPER)
        }

        val closeBtn = Studio.iconButton(
            this, R.drawable.ic_close, "Close color picker", 40, 20, Studio.MUTED_LABEL, true
        ) {
            colorSheet.visibility = View.GONE
        }

        val confirmBtn = Studio.iconButton(
            this, R.drawable.ic_check, "Apply color", 40, 20, Studio.ON_LIGHT
        ) {
            applySelectedColor(currentColor)
            colorSheet.visibility = View.GONE
        }
        Studio.styleIconButton(confirmBtn, true)

        listOf(eyedropperPickBtn, closeBtn, confirmBtn).forEach {
            (it.layoutParams as LinearLayout.LayoutParams).marginStart = dp(6)
            topBar.addView(it)
        }

        colorSheet.addView(topBar)

        // Curated swatches, always visible, equal width, crisp 2dp white selection ring.
        val swatchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(38)
            ).apply {
                topMargin = dp(12)
                bottomMargin = dp(4)
            }
        }

        colorSheet.addView(swatchRow)

        val wheelView = ColorWheelDiamondView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                dp(160),
                dp(160)
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(6)
                bottomMargin = dp(10)
            }
        }

        colorSheet.addView(wheelView)

        // Segmented HSB / RGB switch.
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = Studio.surface(this@MainActivity, Studio.BACKGROUND, 17f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(8)
            }
        }

        val hsbTab = Studio.chip(this, "HSB", true, 30) {}
        val rgbTab = Studio.chip(this, "RGB", false, 30) {}

        tabRow.addView(hsbTab, LinearLayout.LayoutParams(dp(72), dp(30)))
        tabRow.addView(rgbTab, LinearLayout.LayoutParams(dp(72), dp(30)).apply { marginStart = dp(3) })
        colorSheet.addView(tabRow)

        data class ChannelControl(
            val row: LinearLayout,
            val label: TextView,
            val minusBtn: ImageButton,
            val seekBar: SeekBar,
            val valueText: TextView,
            val plusBtn: ImageButton
        )

        fun makeChannelRow(
            initialTitle: String,
            maxVal: Int
        ): ChannelControl {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL

                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }

            val label = Studio.text(this, initialTitle, 12f, Studio.MUTED_LABEL, 500)

            val minusBtn = Studio.iconButton(this, R.drawable.ic_minus, "Decrease", 32, 16, Studio.MUTED_LABEL) {}
            val seekBar = Studio.seekBar(this, maxVal)
            val valueText = Studio.readout(this, "0")
            val plusBtn = Studio.iconButton(this, R.drawable.ic_plus, "Increase", 32, 16, Studio.MUTED_LABEL) {}

            row.addView(
                label,
                LinearLayout.LayoutParams(
                    dp(18),
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )

            row.addView(minusBtn)

            row.addView(
                seekBar,
                LinearLayout.LayoutParams(
                    0,
                    dp(34),
                    1f
                )
            )

            row.addView(
                valueText,
                LinearLayout.LayoutParams(
                    dp(32),
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )

            row.addView(plusBtn)

            return ChannelControl(
                row,
                label,
                minusBtn,
                seekBar,
                valueText,
                plusBtn
            )
        }

        val ch1 = makeChannelRow("H", 360)
        val ch2 = makeChannelRow("S", 100)
        val ch3 = makeChannelRow("B", 100)

        colorSheet.addView(ch1.row)
        colorSheet.addView(ch2.row)
        colorSheet.addView(ch3.row)

        var syncLock = false

        val swatchViews = mutableListOf<View>()
        fun refreshSwatchSelection() {
            swatchViews.forEachIndexed { index, swatch ->
                swatch.background = Studio.swatchDrawable(this, palette[index], palette[index] == currentColor)
            }
        }

        fun updatePreviewAndTabs() {
            previewBox.background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(currentColor)
                setStroke(dp(1), Color.parseColor("#3F3F46"))
            }

            hexText.text = String.format("#%06X", currentColor and 0xFFFFFF)

            Studio.styleChip(hsbTab, modeHsb)
            Studio.styleChip(rgbTab, !modeHsb)
            refreshSwatchSelection()
        }

        fun syncControlsFromColor(col: Int) {
            if (syncLock) return

            syncLock = true

            val hsv = FloatArray(3)
            Color.colorToHSV(col, hsv)

            wheelView.setHsv(hsv[0], hsv[1], hsv[2])

            if (modeHsb) {
                ch1.label.text = "H"
                ch2.label.text = "S"
                ch3.label.text = "B"

                ch1.seekBar.max = 360
                ch2.seekBar.max = 100
                ch3.seekBar.max = 100

                val hVal = hsv[0].roundToInt().coerceIn(0, 360)
                val sVal = (hsv[1] * 100f).roundToInt().coerceIn(0, 100)
                val bVal = (hsv[2] * 100f).roundToInt().coerceIn(0, 100)

                ch1.seekBar.progress = hVal
                ch2.seekBar.progress = sVal
                ch3.seekBar.progress = bVal

                ch1.valueText.text = hVal.toString()
                ch2.valueText.text = sVal.toString()
                ch3.valueText.text = bVal.toString()
            } else {
                ch1.label.text = "R"
                ch2.label.text = "G"
                ch3.label.text = "B"

                ch1.seekBar.max = 255
                ch2.seekBar.max = 255
                ch3.seekBar.max = 255

                val rVal = Color.red(col)
                val gVal = Color.green(col)
                val bVal = Color.blue(col)

                ch1.seekBar.progress = rVal
                ch2.seekBar.progress = gVal
                ch3.seekBar.progress = bVal

                ch1.valueText.text = rVal.toString()
                ch2.valueText.text = gVal.toString()
                ch3.valueText.text = bVal.toString()
            }

            updatePreviewAndTabs()
            syncLock = false
        }

        fun applyChannelsToColor() {
            if (syncLock) return

            currentColor = if (modeHsb) {
                Color.HSVToColor(
                    floatArrayOf(
                        ch1.seekBar.progress.toFloat(),
                        ch2.seekBar.progress / 100f,
                        ch3.seekBar.progress / 100f
                    )
                )
            } else {
                Color.rgb(
                    ch1.seekBar.progress,
                    ch2.seekBar.progress,
                    ch3.seekBar.progress
                )
            }

            syncControlsFromColor(currentColor)
        }

        wheelView.onColorChanged = { picked ->
            if (!syncLock) {
                currentColor = picked
                syncControlsFromColor(currentColor)
            }
        }

        fun bindChannelListeners(ctrl: ChannelControl) {
            ctrl.seekBar.setOnSeekBarChangeListener(
                object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(
                        s: SeekBar?,
                        p: Int,
                        fromUser: Boolean
                    ) {
                        if (syncLock) return

                        ctrl.valueText.text = p.toString()
                        applyChannelsToColor()
                    }

                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                }
            )

            ctrl.minusBtn.setOnClickListener {
                ctrl.seekBar.progress =
                    (ctrl.seekBar.progress - 1).coerceAtLeast(0)
            }

            ctrl.plusBtn.setOnClickListener {
                ctrl.seekBar.progress =
                    (ctrl.seekBar.progress + 1).coerceAtMost(ctrl.seekBar.max)
            }
        }

        bindChannelListeners(ch1)
        bindChannelListeners(ch2)
        bindChannelListeners(ch3)

        hsbTab.setOnClickListener {
            modeHsb = true
            syncControlsFromColor(currentColor)
        }

        rgbTab.setOnClickListener {
            modeHsb = false
            syncControlsFromColor(currentColor)
        }

        palette.forEachIndexed { index, preset ->
            val slot = FrameLayout(this).apply {
                isClickable = true
                contentDescription = String.format("Swatch #%06X", preset and 0xFFFFFF)
                setOnClickListener {
                    currentColor = preset
                    syncControlsFromColor(currentColor)
                }
            }
            val dot = View(this)
            slot.addView(dot, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
            swatchViews.add(dot)
            swatchRow.addView(slot, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }

        syncControlsFromColor(currentColor)
    }

    // ── Layers ────────────────────────────────────────────────────────────────────────────────

    private fun toggleLayersPanel() {
        val show = layersPanel.visibility != View.VISIBLE

        if (show) {
            hideEraserPanel()
            colorSheet.visibility = View.GONE
            captionSheet.visibility = View.GONE
        }

        mergeMode = false
        mergeSelection.clear()

        layersPanel.visibility = if (show) View.VISIBLE else View.GONE

        if (show) {
            applyMergeModeChrome()
            refreshLayersPanel()
        }

        refreshLayersToggleState()
    }

    private fun refreshLayersToggleState() {
        layersToggleButton.setActive(layersPanel.visibility == View.VISIBLE)
    }

    private fun buildLayersPanel(): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            elevation = dp(16).toFloat()
            background = Studio.surface(this@MainActivity, Studio.PANEL_GLASS, 20f)
            setPadding(dp(12), dp(12), dp(12), dp(12))

            // Header: title / merge-mode subtitle, then Add · Merge · Close.
            val header = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val titles = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            layersTitle = Studio.text(this@MainActivity, "Layers", 16f, Studio.ACTIVE, 700)
            layersSubtitle = Studio.text(this@MainActivity, "", 11f, Studio.MUTED_LABEL).tabular().apply {
                setPadding(0, dp(3), 0, 0)
                visibility = View.GONE
            }
            titles.addView(layersTitle)
            titles.addView(layersSubtitle)
            header.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            layersAddBtn = Studio.iconButton(this@MainActivity, R.drawable.ic_plus, "Add layer", 36, 18, Studio.ACTIVE, true) {
                editor.addBlankPaintLayer()
            }
            layersMergeBtn = Studio.iconButton(this@MainActivity, R.drawable.ic_merge, "Merge layers", 36, 18, Studio.ACTIVE, true) {
                setMergeMode(true)
            }
            layersSmartLockBtn = Studio.iconButton(
                this@MainActivity,
                R.drawable.ic_lock,
                "Smart layer lock on",
                36, 18, Studio.ACTIVE, true
            ) {
                val enabled = editor.toggleSmartLayerLocking()
                updateSmartLayerLockButton(enabled)
                Studio.toast(this@MainActivity, if (enabled) "Smart layer locking on" else "Smart layer locking off")
            }
            val closeBtn = Studio.iconButton(this@MainActivity, R.drawable.ic_close, "Close layers", 36, 18, Studio.MUTED_LABEL, true) {
                if (mergeMode) {
                    setMergeMode(false)
                } else {
                    layersPanel.visibility = View.GONE
                    refreshLayersToggleState()
                }
            }
            listOf(layersAddBtn, layersMergeBtn, layersSmartLockBtn, closeBtn).forEach {
                (it.layoutParams as LinearLayout.LayoutParams).marginStart = dp(6)
                header.addView(it)
            }
            addView(
                header,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            )

            val scroll = android.widget.ScrollView(this@MainActivity).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER

                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
            }

            layersListContainer = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
            }

            scroll.addView(layersListContainer)
            addView(scroll)

            // Normal mode: opacity for the active layer.
            layersOpacityBox = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(4), dp(8), dp(4))
                background = Studio.surface(this@MainActivity, Studio.BACKGROUND, 14f)
            }

            opacityRow = Studio.SliderRow(
                this@MainActivity, "Opacity", 0, 100, 100, "%",
                labelWidthDp = 54, readoutWidthDp = 40
            ) { p, _ ->
                editor.setActiveLayerOpacity(p / 100f)
            }

            layersOpacityBox.addView(opacityRow.root)
            addView(
                layersOpacityBox,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            )

            // Merge mode: Select-all chip + primary Merge pill.
            layersMergeBar = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                visibility = View.GONE
            }
            layersMergeBar.addView(
                Studio.chip(this@MainActivity, "All", false, 44) { selectAllMergeable() },
                LinearLayout.LayoutParams(dp(56), dp(44)).apply { marginEnd = dp(8) }
            )
            mergeActionPill = Studio.pillButton(this@MainActivity, "Merge", true, R.drawable.ic_merge, 44) { performMerge() }
            mergeActionLabel = mergeActionPill.getChildAt(mergeActionPill.childCount - 1) as TextView
            layersMergeBar.addView(mergeActionPill, LinearLayout.LayoutParams(0, dp(44), 1f))
            addView(
                layersMergeBar,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            )
        }

    private fun layerMergeable(info: LayerCardInfo): Boolean = info.visible && !info.locked

    private fun setMergeMode(on: Boolean, preselect: Int? = null) {
        mergeMode = on
        mergeSelection.clear()
        if (on && preselect != null) mergeSelection.add(preselect)
        applyMergeModeChrome()
        refreshLayersPanel()
    }

    /** Swaps the panel chrome between normal and merge mode. */
    private fun applyMergeModeChrome() {
        layersTitle.text = if (mergeMode) "Merge layers" else "Layers"
        layersSubtitle.visibility = if (mergeMode) View.VISIBLE else View.GONE
        layersAddBtn.visibility = if (mergeMode) View.GONE else View.VISIBLE
        layersMergeBtn.visibility = if (mergeMode) View.GONE else View.VISIBLE
        layersSmartLockBtn.visibility = if (mergeMode) View.GONE else View.VISIBLE
        layersOpacityBox.visibility = if (mergeMode) View.GONE else View.VISIBLE
        layersMergeBar.visibility = if (mergeMode) View.VISIBLE else View.GONE
        updateMergeUi()
    }

    private fun updateMergeUi() {
        if (!::layersSubtitle.isInitialized) return
        val n = mergeSelection.size
        layersSubtitle.text = if (n < 2) "Pick 2 or more · $n selected" else "$n selected"
        mergeActionLabel.text = if (n >= 2) "Merge $n layers" else "Merge"
        mergeActionPill.alpha = if (n >= 2) 1f else 0.4f
    }

    private fun selectAllMergeable() {
        val ids = editor.getLayerStackTopToBottom().filter { layerMergeable(it) }.map { it.index }
        if (mergeSelection.containsAll(ids)) mergeSelection.clear() else mergeSelection.addAll(ids)
        updateMergeUi()
        refreshLayersPanel()
    }

    private fun performMerge() {
        val picked = mergeSelection.toList()
        if (picked.size < 2) {
            Studio.toast(this, "Select at least 2 layers to merge")
            return
        }
        mergeMode = false
        mergeSelection.clear()
        applyMergeModeChrome()
        if (editor.mergeLayers(picked)) {
            Studio.toast(this, "Merged ${picked.size} layers")
        } else {
            Studio.toast(this, "Layers must be visible and unlocked to merge")
        }
        refreshLayersPanel()
    }

    /** Round selection indicator used in merge mode. */
    private fun mergeCheckbox(checked: Boolean): View =
        FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            val dot = FrameLayout(this@MainActivity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (checked) Studio.ACTIVE else Color.TRANSPARENT)
                    setStroke(dp(2), if (checked) Studio.ACTIVE else Color.parseColor("#52525B"))
                }
                if (checked) {
                    addView(
                        ImageView(this@MainActivity).apply {
                            setImageResource(R.drawable.ic_check)
                            imageTintList = ColorStateList.valueOf(Studio.ON_LIGHT)
                        },
                        FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER)
                    )
                }
            }
            addView(dot, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        }

    private fun updateSmartLayerLockButton(enabled: Boolean = editor.isSmartLayerLockingEnabled()) {
        if (!::layersSmartLockBtn.isInitialized) return
        layersSmartLockBtn.setImageResource(if (enabled) R.drawable.ic_lock else R.drawable.ic_unlock)
        layersSmartLockBtn.contentDescription = if (enabled) "Smart layer lock on" else "Smart layer lock off"
        layersSmartLockBtn.imageTintList = ColorStateList.valueOf(if (enabled) Studio.ACTIVE else Studio.MUTED_LABEL)
    }

    private fun refreshLayersPanel() {
        updateSmartLayerLockButton()
        layersListContainer.removeAllViews()

        val items = editor.getLayerStackTopToBottom()
        val activeIdx = editor.activeLayerIndex

        // Drop selections that no longer exist (undo/redo, deletes).
        mergeSelection.retainAll(items.filter { layerMergeable(it) }.map { it.index }.toSet())
        if (mergeMode) updateMergeUi()

        val activeOpacityPct = (
            (editor.getActiveLayerOpacity() ?: 1f) * 100f
        ).toInt().coerceIn(0, 100)

        opacityRow.setValue(activeOpacityPct)

        if (items.isEmpty()) {
            layersListContainer.addView(
                Studio.text(this, "No layers", 12f, Studio.MUTED_LABEL).apply {
                    setPadding(dp(6), dp(12), dp(6), dp(12))
                }
            )

            return
        }

        items.forEach { info ->
            val isSelected = !mergeMode && info.index == activeIdx
            val picked = mergeMode && info.index in mergeSelection
            val eligible = !mergeMode || layerMergeable(info)

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(6), dp(6), dp(6), dp(6))
                alpha = if (eligible) 1f else 0.45f

                background = Studio.ripple(
                    this@MainActivity,
                    Studio.surface(
                        this@MainActivity,
                        if (isSelected || picked) Studio.CHIP else Studio.PANEL_ELEVATED,
                        14f,
                        if (isSelected || picked) Studio.ACTIVE else Studio.HAIRLINE,
                        if (isSelected || picked) 1.5f else 1f
                    ),
                    14f
                )

                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(8)
                }

                setOnClickListener {
                    if (!mergeMode) {
                        editor.selectLayer(info.index)
                    } else if (!eligible) {
                        Studio.toast(this@MainActivity, if (info.locked) "Unlock this layer to merge it" else "Show this layer to merge it")
                    } else {
                        if (!mergeSelection.add(info.index)) mergeSelection.remove(info.index)
                        updateMergeUi()
                        refreshLayersPanel()
                    }
                }
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            if (mergeMode) {
                topRow.addView(mergeCheckbox(picked))
            } else {
                topRow.addView(
                    Studio.iconButton(
                        this,
                        if (info.visible) R.drawable.ic_eye else R.drawable.ic_eye_off,
                        if (info.visible) "Hide layer" else "Show layer",
                        36, 18,
                        if (info.visible) Studio.ACTIVE else Studio.MUTED
                    ) {
                        editor.toggleLayerVisibility(info.index)
                    }
                )
            }

            val thumbBox = FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(8).toFloat()
                    setColor(Color.WHITE)
                }

                clipToOutline = true

                layoutParams = LinearLayout.LayoutParams(
                    dp(44),
                    dp(44)
                ).apply {
                    marginEnd = dp(10)
                }
            }

            thumbBox.addView(
                ImageView(this).apply {
                    setImageBitmap(info.thumbnail)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    alpha = if (info.visible) 1f else 0.35f
                },
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )

            topRow.addView(thumbBox)

            val metaCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL

                layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                )
            }

            metaCol.addView(
                Studio.text(this, info.title, 12.5f, Studio.ACTIVE, if (isSelected || picked) 700 else 500).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }
            )

            metaCol.addView(
                Studio.text(
                    this,
                    "${info.kind} · ${(info.opacity * 100f).toInt()}%${if (info.locked) " · Locked" else ""}${if (!info.visible) " · Hidden" else ""}",
                    10.5f,
                    Studio.MUTED_LABEL
                ).tabular().apply {
                    setPadding(0, dp(3), 0, 0)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }
            )

            topRow.addView(metaCol)
            card.addView(topRow)

            // Actions are revealed for the active layer only, in two tidy rows of four.
            if (isSelected) {
                val grid = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, dp(6), 0, 0)
                }
                var row: LinearLayout? = null
                var inRow = 0

                fun actionButton(icon: Int, desc: String, enabled: Boolean = true, tint: Int = Studio.MUTED_LABEL, action: () -> Unit) {
                    if (row == null || inRow == 4) {
                        row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                        grid.addView(row)
                        inRow = 0
                    }
                    val b = Studio.iconButton(this, icon, desc, 36, 18, tint) { action() }
                    b.layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
                    b.alpha = if (enabled) 1f else 0.3f
                    row!!.addView(b)
                    inRow++
                }

                actionButton(
                    if (info.locked) R.drawable.ic_lock else R.drawable.ic_unlock,
                    if (info.locked) "Unlock layer" else "Lock layer"
                ) {
                    editor.setLayerLocked(info.index, !info.locked)
                }
                actionButton(R.drawable.ic_rename, "Rename layer") {
                    Studio.promptSheet(this, "Rename layer", info.title, "Save") { name ->
                        editor.renameLayer(info.index, name)
                    }
                }
                actionButton(R.drawable.ic_copy, "Duplicate layer") { editor.duplicateLayer(info.index) }
                actionButton(R.drawable.ic_clear, "Delete layer", tint = Studio.DANGER) { editor.deleteActiveLayer() }

                val topIdx = editor.layerCount() - 1
                actionButton(R.drawable.ic_arrow_up, "Move layer up", info.index < topIdx) {
                    if (info.index < topIdx) editor.moveLayer(info.index, info.index + 1)
                }
                actionButton(R.drawable.ic_arrow_down, "Move layer down", info.index > 0) {
                    if (info.index > 0) editor.moveLayer(info.index, info.index - 1)
                }
                actionButton(R.drawable.ic_merge_down, "Merge down", info.index > 0, Studio.ACTIVE) {
                    if (info.index == 0) {
                        Studio.toast(this, "No layer below to merge into")
                    } else if (editor.mergeLayerDown(info.index)) {
                        Studio.toast(this, "Merged down")
                    } else {
                        Studio.toast(this, "Both layers must be visible and unlocked")
                    }
                }
                actionButton(R.drawable.ic_merge, "Select layers to merge", editor.layerCount() > 1, Studio.ACTIVE) {
                    setMergeMode(true, info.index)
                }
                card.addView(grid)
            }

            layersListContainer.addView(card)
        }
    }

    // ── Brush Studio ──────────────────────────────────────────────────────────────────────────

    private fun buildBrushSubBar(): LinearLayout {
        val ctx = this
        val panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            elevation = dp(20).toFloat()
            background = Studio.surface(ctx, Studio.PANEL, 24f)
            setPadding(dp(16), dp(10), dp(16), dp(12))
        }

        panel.addView(Studio.grabHandle(ctx))

        panel.addView(
            Studio.sheetHeader(
                ctx, "Brush Studio", "Style, size and feel",
                Studio.iconButton(ctx, R.drawable.ic_close, "Close Brush Studio", 40, 20, Studio.MUTED_LABEL, true) {
                    brushSubBar.visibility = View.GONE
                }
            ),
            LinearLayout.LayoutParams(-1, -2)
        )

        val preview = StrokePreviewView(ctx).apply {
            background = Studio.surface(ctx, Studio.BACKGROUND, 16f)
            strokeColor = selectedColor
            sizePx = brushSizePx.toFloat()
            opacityPct = brushOpacityPct
            hardnessPct = brushHardnessPct
            style = selectedBrushStyle
        }
        strokePreview = preview
        panel.addView(
            preview,
            LinearLayout.LayoutParams(-1, dp(64)).apply {
                topMargin = dp(12)
                bottomMargin = dp(12)
            }
        )

        val styles = listOf(
            BrushStyle.PEN to "Pen", BrushStyle.PENCIL to "Pencil", BrushStyle.MARKER to "Marker",
            BrushStyle.AIRBRUSH to "Airbrush", BrushStyle.NEON to "Neon", BrushStyle.CHALK to "Chalk",
            BrushStyle.CALLIGRAPHY to "Calligraphy", BrushStyle.SOFT to "Soft"
        )

        val scroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val styleRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }

        styles.forEach { (style, label) ->
            val chip = Studio.chip(ctx, label, false, 36) { selectBrushStyle(style) }
            brushStyleButtons[style] = chip
            styleRow.addView(
                chip,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply { marginEnd = dp(6) }
            )
        }

        scroll.addView(styleRow)
        panel.addView(scroll, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })

        val sizeRow = Studio.SliderRow(ctx, "Size", 2, 120, brushSizePx, " px", labelWidthDp = 72, readoutWidthDp = 52) { v, fromUser ->
            if (fromUser) {
                brushSizePx = v
                editor.setBrushSize(v.toFloat())
                syncSizeUi()
            }
            preview.sizePx = v.toFloat()
            preview.refresh()
        }
        brushStudioSize = sizeRow
        panel.addView(sizeRow.root)

        panel.addView(
            Studio.SliderRow(ctx, "Opacity", 0, 100, brushOpacityPct, "%", labelWidthDp = 72, readoutWidthDp = 52) { v, fromUser ->
                brushOpacityPct = v
                if (fromUser) editor.setBrushOpacity(v)
                preview.opacityPct = v
                preview.refresh()
            }.root
        )

        panel.addView(
            Studio.SliderRow(ctx, "Hardness", 0, 100, brushHardnessPct, "%", labelWidthDp = 72, readoutWidthDp = 52) { v, fromUser ->
                brushHardnessPct = v
                if (fromUser) editor.setBrushHardness(v)
                preview.hardnessPct = v
                preview.refresh()
            }.root
        )

        panel.addView(
            Studio.SliderRow(ctx, "Smoothing", 0, 90, 55, "%", labelWidthDp = 72, readoutWidthDp = 52) { v, _ ->
                editor.setStrokeSmoothing(v / 100f)
            }.root
        )

        return panel
    }

    private fun selectBrushStyle(style: BrushStyle) {
        selectedBrushStyle = style
        editor.setBrushStyle(style)

        brushStyleButtons.forEach { (item, chip) ->
            Studio.styleChip(chip, item == style)
        }

        strokePreview?.apply {
            this.style = style
            refresh()
        }
    }

    // ── Legacy caption sheet (unchanged; Text Studio replaced it as the entry point) ─────────

    private fun openCaptionSheet(
        editingIndex: Int?,
        initialText: String,
        initialColor: Int,
        initialScale: Float
    ) {
        colorSheet.visibility = View.GONE

        var activeColor: Int = initialColor
        var activeScale: Float = initialScale.coerceIn(0.5f, 2.0f)

        captionSheet.removeAllViews()
        captionSheet.visibility = View.VISIBLE

        val topHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL

            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
        }

        topHeader.addView(
            TextView(this).apply {
                text = if (editingIndex == null) "New Caption" else "Edit Caption"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
            },
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        topHeader.addView(
            Button(this).apply {
                text = "Close"
                textSize = 11f
                isAllCaps = false
                maxLines = 1
                minimumWidth = 0
                minWidth = 0
                minimumHeight = 0
                minHeight = 0
                setPadding(dp(10), 0, dp(10), 0)
                setTextColor(Color.parseColor("#A1A1AA"))
                backgroundTintList = ColorStateList.valueOf(
                    Color.parseColor("#242429")
                )

                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    dp(30)
                )

                setOnClickListener {
                    captionSheet.visibility = View.GONE
                }
            }
        )

        captionSheet.addView(topHeader)

        val previewBox = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#1A1A1E"))
            }

            setPadding(dp(12), dp(10), dp(12), dp(10))

            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
        }

        val previewText = TextView(this).apply {
            gravity = Gravity.CENTER
            text = if (initialText.isBlank()) {
                "PREVIEW TEXT"
            } else {
                initialText.uppercase()
            }

            textSize = 18f * activeScale
            setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD))
            setTextColor(activeColor)
            setShadowLayer(4f, 0f, 3f, Color.BLACK)
        }

        previewBox.addView(
            previewText,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        captionSheet.addView(previewBox)

        val input = EditText(this).apply {
            hint = "Write your caption..."
            setText(initialText)
            setSelection(text.length)
            textSize = 14f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#A1A1AA"))
            setPadding(dp(12), dp(10), dp(12), dp(10))

            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#0E0E10"))
                setStroke(dp(1), Color.parseColor("#2C2C32"))
            }

            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }

            addTextChangedListener(
                object : TextWatcher {
                    override fun beforeTextChanged(
                        s: CharSequence?,
                        start: Int,
                        count: Int,
                        after: Int
                    ) {}

                    override fun onTextChanged(
                        s: CharSequence?,
                        start: Int,
                        before: Int,
                        count: Int
                    ) {
                        val str = s?.toString()?.trim().orEmpty()

                        previewText.text = if (str.isEmpty()) {
                            "PREVIEW TEXT"
                        } else {
                            str.uppercase()
                        }
                    }

                    override fun afterTextChanged(s: Editable?) {}
                }
            )
        }

        captionSheet.addView(input)

        val colorScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false

            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
        }

        val colorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val sheetDots = mutableListOf<Pair<Int, View>>()

        fun refreshSheetDots() {
            sheetDots.forEach { (hexColor, dot) ->
                val isSelected = hexColor == activeColor

                dot.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(hexColor)

                    setStroke(
                        if (isSelected) dp(3) else dp(1),
                        if (isSelected) Color.WHITE
                        else Color.parseColor("#2C2C32")
                    )
                }

                dot.scaleX = if (isSelected) 1.12f else 1.0f
                dot.scaleY = if (isSelected) 1.12f else 1.0f
            }
        }

        palette.forEach { hexColor ->
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    dp(26),
                    dp(26)
                ).apply {
                    marginEnd = dp(8)
                }

                setOnClickListener {
                    activeColor = hexColor
                    previewText.setTextColor(activeColor)
                    refreshSheetDots()
                }
            }

            sheetDots.add(hexColor to dot)
            colorRow.addView(dot)
        }

        refreshSheetDots()
        colorScroll.addView(colorRow)
        captionSheet.addView(colorScroll)

        val scaleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL

            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(10)
            }
        }

        val scaleLabel = TextView(this).apply {
            text = "Scale: ${(activeScale * 100f).toInt()}%"
            textSize = 11f
            setTextColor(Color.parseColor("#A1A1AA"))
        }

        scaleRow.addView(
            scaleLabel,
            LinearLayout.LayoutParams(
                dp(74),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val initialProgress = (
            (activeScale * 100f).toInt() - 50
        ).coerceIn(0, 150)

        scaleRow.addView(
            SeekBar(this).apply {
                max = 150
                progress = initialProgress
                progressTintList = ColorStateList.valueOf(Color.WHITE)
                progressBackgroundTintList = ColorStateList.valueOf(Color.parseColor("#2C2C32"))
                thumbTintList = null
                setThumb(resources.getDrawable(com.memelab.editor.R.drawable.studio_seek_thumb, this@MainActivity.theme))
                progressDrawable = resources.getDrawable(com.memelab.editor.R.drawable.studio_seek_track, this@MainActivity.theme)

                setOnSeekBarChangeListener(
                    object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(
                            s: SeekBar?,
                            p: Int,
                            fromUser: Boolean
                        ) {
                            val nextScale = (p + 50) / 100f

                            activeScale = nextScale
                            scaleLabel.text =
                                "Scale: ${(nextScale * 100f).toInt()}%"

                            previewText.textSize = 18f * nextScale
                        }

                        override fun onStartTrackingTouch(s: SeekBar?) {}
                        override fun onStopTrackingTouch(s: SeekBar?) {}
                    }
                )
            },
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        captionSheet.addView(scaleRow)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        if (editingIndex != null) {
            actions.addView(
                Button(this).apply {
                    text = "Delete"
                    textSize = 12f
                    isAllCaps = false
                    setTextColor(Color.WHITE)
                    backgroundTintList = ColorStateList.valueOf(
                        Color.parseColor("#EF4444")
                    )

                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        dp(36)
                    ).apply {
                        marginEnd = dp(8)
                    }

                    setOnClickListener {
                        editor.removeElementAt(editingIndex)
                        captionSheet.visibility = View.GONE
                    }
                }
            )
        }

        actions.addView(
            Button(this).apply {
                text = if (editingIndex == null) {
                    "Add to Canvas"
                } else {
                    "Apply"
                }

                textSize = 12f
                isAllCaps = false
                setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(
                    Color.parseColor("#FFFFFF")
                )

                layoutParams = LinearLayout.LayoutParams(
                    0,
                    dp(36),
                    1f
                )

                setOnClickListener {
                    val cleaned = input.text.toString().trim()

                    if (cleaned.isNotEmpty()) {
                        if (editingIndex == null) {
                            editor.addCaption(
                                cleaned,
                                activeColor,
                                activeScale
                            )
                        } else {
                            editor.updateCaptionAt(
                                editingIndex,
                                cleaned.uppercase(),
                                activeColor,
                                activeScale
                            )
                        }

                        captionSheet.visibility = View.GONE
                        selectTool(EditorTool.MOVE)
                    } else {
                        Toast.makeText(
                            this@MainActivity,
                            "Type a caption first",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        )

        captionSheet.addView(actions)
    }

    // ── Color + tool state ────────────────────────────────────────────────────────────────────

    private fun applySelectedColor(newColor: Int) {
        selectedColor = newColor
        if (::editor.isInitialized) {
            editor.configurePixelate(pixelateModeLabel, pixelateBlockSize, pixelateBrushSize.toFloat(), selectedColor, pixelateTintOpacity)
        }

        editor.setColor(newColor)

        activeColorButton.setSwatch(newColor)

        strokePreview?.apply {
            strokeColor = newColor
            refresh()
        }
    }

    private fun buildPixelateSettingsBar(): LinearLayout {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(4), dp(14), dp(8))
        }
        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun modeChip(label: String, mode: String) {
            modeRow.addView(Studio.pillButton(this, label, mode == pixelateModeLabel, heightDp = 34) {
                pixelateModeLabel = mode
                editor.configurePixelate(mode, pixelateBlockSize, pixelateBrushSize.toFloat(), selectedColor, pixelateTintOpacity)
                // Refresh selected states without changing the editor tool.
                pixelateSettingsBar.removeAllViews()
                pixelateSettingsBar.addView(buildPixelateSettingsBar().apply { visibility = View.VISIBLE })
            }, LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(5) })
        }
        modeChip("Brush", "Brush"); modeChip("Rectangle", "Rectangle"); modeChip("Circle", "Circle")
        panel.addView(modeRow)
        val editRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun editChip(label: String, mode: String) {
            editRow.addView(Studio.pillButton(this, label, label == pixelateEditModeLabel, heightDp = 32) {
                pixelateEditModeLabel = label
                editor.setPixelateEditMode(mode)
                pixelateSettingsBar.removeAllViews()
                pixelateSettingsBar.addView(buildPixelateSettingsBar().apply { visibility = View.VISIBLE })
                if (mode != "select") Studio.toast(this, if (mode == "individual") "Tap individual mosaic blocks to recolor" else "Color All mode: tint every mosaic block")
            }, LinearLayout.LayoutParams(0, dp(32), 1f).apply { marginEnd = dp(5) })
        }
        editChip("Select", "select"); editChip("Edit Blocks", "individual"); editChip("Color All", "all")
        panel.addView(editRow)
        val blockSlider = Studio.SliderRow(this, "Pixel Size", 3, 100, pixelateBlockSize, "px", 70, 48) { value, _ ->
            pixelateBlockSize = value
            editor.configurePixelate(pixelateModeLabel, pixelateBlockSize, pixelateBrushSize.toFloat(), selectedColor, pixelateTintOpacity)
        }
        panel.addView(blockSlider.root)
        val brushSlider = Studio.SliderRow(this, "Brush Size", 8, 240, pixelateBrushSize, "px", 70, 48) { value, _ ->
            pixelateBrushSize = value
            editor.configurePixelate(pixelateModeLabel, pixelateBlockSize, pixelateBrushSize.toFloat(), selectedColor, pixelateTintOpacity)
        }
        brushSlider.root.visibility = if (pixelateModeLabel == "Brush") View.VISIBLE else View.GONE
        panel.addView(brushSlider.root)
        val tintSlider = Studio.SliderRow(this, "Color Opacity", 0, 100, pixelateTintOpacity, "%", 70, 48) { value, _ ->
            pixelateTintOpacity = value
            editor.configurePixelate(pixelateModeLabel, pixelateBlockSize, pixelateBrushSize.toFloat(), selectedColor, pixelateTintOpacity)
        }
        panel.addView(tintSlider.root)
        val colorRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        colorRow.addView(Studio.pillButton(this, "Choose Color", false, heightDp = 34, icon = null) { toggleColorSheet() }, LinearLayout.LayoutParams(0, dp(34), 1f))
        panel.addView(colorRow)
        val editActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun refreshAfterPixelateHistory(changed: Boolean) {
            if (!changed) { Studio.toast(this, "No mosaic edit in history"); return }
            pixelateTintOpacity = editor.getPixelateTintOpacity()
            selectedColor = editor.getPixelateTintColor()
            activeColorButton.setSwatch(selectedColor)
            pixelateSettingsBar.removeAllViews()
            pixelateSettingsBar.addView(buildPixelateSettingsBar().apply { visibility = View.VISIBLE })
        }
        editActions.addView(Studio.pillButton(this, "Undo", false, heightDp = 32) { refreshAfterPixelateHistory(editor.undoPixelateEdit()) }, LinearLayout.LayoutParams(0, dp(32), 1f).apply { marginEnd = dp(5) })
        editActions.addView(Studio.pillButton(this, "Redo", false, heightDp = 32) { refreshAfterPixelateHistory(editor.redoPixelateEdit()) }, LinearLayout.LayoutParams(0, dp(32), 1f))
        panel.addView(editActions)
        val actionRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        actionRow.addView(Studio.pillButton(this, "Clear", false, heightDp = 34) {
            editor.clearPixelateSelection(); pixelateEditModeLabel = "Select"
            pixelateSettingsBar.removeAllViews()
            pixelateSettingsBar.addView(buildPixelateSettingsBar().apply { visibility = View.VISIBLE })
        }, LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(5) })
        actionRow.addView(Studio.pillButton(this, "Apply", true, heightDp = 34) {
            if (!editor.applyPixelateSelection()) Studio.toast(this, "Select an area first") else {
                pixelateEditModeLabel = "Select"
                pixelateSettingsBar.removeAllViews()
                pixelateSettingsBar.addView(buildPixelateSettingsBar().apply { visibility = View.VISIBLE })
            }
        }, LinearLayout.LayoutParams(0, dp(34), 1f))
        panel.addView(actionRow)
        editor.configurePixelate(pixelateModeLabel, pixelateBlockSize, pixelateBrushSize.toFloat(), selectedColor, pixelateTintOpacity)
        return panel
    }

    private fun selectTool(tool: EditorTool) {
        if (::handButton.isInitialized && editor.isHandMode()) setHandMode(false)
        selectedTool = tool
        editor.setTool(tool)

        // Brush tool opens/closes the floating Brush Studio; other tools dismiss it.
        if (tool != EditorTool.BRUSH) {
            brushSubBar.visibility = View.GONE
        } else {
            brushSubBar.visibility = if (brushSubBar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        eraserSettingsBar.visibility =
            if (tool == EditorTool.ERASER) {
                View.VISIBLE
            } else {
                View.GONE
            }
        pixelateSettingsBar.visibility = if (tool == EditorTool.PIXELATE) View.VISIBLE else View.GONE

        sizeStrip.visibility =
            if (tool == EditorTool.ERASER || tool == EditorTool.BRUSH) {
                View.VISIBLE
            } else {
                View.GONE
            }

        if (tool != EditorTool.ERASER) {
            hideEraserPanel()
        }

        syncSizeUi()

        toolButtons.forEach { (mode, button) ->
            button.setActive(mode == tool)
        }
    }

    // ── Shapes ────────────────────────────────────────────────────────────────────────────────

    private fun showShapesDialog(editIndex: Int? = null) {
        val ctx = this
        val existingShape = editIndex?.let { editor.getShapeSpecAt(it) }
        if (editIndex != null && existingShape == null) return
        var dialogShapeColor = existingShape?.color ?: selectedColor
        if (existingShape != null) {
            shapeName = existingShape.shape
            shapeScalePct = existingShape.sizePercent
            shapeOpacityPct = existingShape.opacityPercent
            shapeFillMode = existingShape.fill
        }
        var shapeStrokeWidthPct = existingShape?.strokeWidthPercent ?: 1
        var dialog: Dialog? = null
        val eraserMode = editor.getActiveTool() == EditorTool.ERASER

        val panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(18))
        }
        panel.addView(Studio.grabHandle(ctx))
        panel.addView(
            Studio.sheetHeader(
                ctx,
                if (eraserMode) "Shape Eraser" else if (editIndex != null) "Edit Shape" else "Shape Studio",
                if (eraserMode) "Choose a clean erase shape" else "Design your shape, then add it to the canvas",
                Studio.iconButton(ctx, R.drawable.ic_close, "Close", 40, 20, Studio.MUTED_LABEL, true) { dialog?.dismiss() }
            ),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        )

        // Large live preview: every control below refreshes this exact rendered shape.
        val previewFrame = FrameLayout(ctx).apply {
            background = Studio.surface(ctx, Studio.CANVAS, 18f, Studio.HAIRLINE)
            clipToOutline = true
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val preview = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Live shape preview"
        }
        previewFrame.addView(preview, FrameLayout.LayoutParams(-1, dp(154), Gravity.CENTER))
        val previewLabel = Studio.text(ctx, shapeName, 10f, Studio.MUTED_LABEL, 600).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            letterSpacing = .08f
        }
        previewFrame.addView(previewLabel, FrameLayout.LayoutParams(-1, dp(18), Gravity.BOTTOM))
        panel.addView(previewFrame, LinearLayout.LayoutParams(-1, dp(184)).apply { bottomMargin = dp(14) })

        fun refreshPreview() {
            preview.setImageBitmap(
                ShapesRenderer.render(600, 300, shapeName, dialogShapeColor, shapeScalePct,
                    shapeOpacityPct, shapeFillMode, shapeStrokeWidthPct)
            )
            previewLabel.text = shapeName.uppercase()
        }

        fun drawerHeader(title: String, subtitle: String): LinearLayout {
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            row.addView(Studio.text(ctx, title, 13f, Studio.ACTIVE, 700))
            row.addView(Studio.text(ctx, subtitle, 10.5f, Studio.MUTED_LABEL, 400).apply {
                setPadding(0, dp(3), 0, 0)
            })
            return row
        }

        // Full-page selection drawers: open as dedicated pages instead of cramped horizontal strips.
        fun openSelectionPage(title: String, subtitle: String, contentBuilder: (LinearLayout, Dialog) -> Unit) {
            val page = Dialog(ctx)
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(18), dp(20), dp(18))
                setBackgroundColor(Studio.PANEL)
            }
            val header = Studio.sheetHeader(ctx, title, subtitle,
                Studio.iconButton(ctx, R.drawable.ic_close, "Back", 42, 20, Studio.MUTED_LABEL, true) { page.dismiss() })
            root.addView(header, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18) })
            val scroll = ScrollView(ctx).apply {
                isFillViewport = true
                isVerticalScrollBarEnabled = false
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    contentBuilder(this, page)
                })
            }
            root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            page.requestWindowFeature(Window.FEATURE_NO_TITLE)
            page.setContentView(root)
            page.window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                setDimAmount(0.72f)
                addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                statusBarColor = Studio.PANEL
                navigationBarColor = Studio.PANEL
            }
            page.show()
            page.window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        }

        val drawerButtons = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val shapePageButton = Studio.pillButton(ctx, "Shapes · $shapeName", true, R.drawable.ic_shapes, 52) {
            openSelectionPage("Choose Shape", "All shapes · tap one to select") { pageBody, page ->
                val grid = GridLayout(ctx).apply { columnCount = 3; useDefaultMargins = false }
                ShapesRenderer.shapeNames.forEach { name ->
                    val selected = name == shapeName
                    val tile = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        setPadding(dp(8), dp(12), dp(8), dp(12))
                        background = Studio.ripple(ctx, Studio.surface(ctx, if (selected) Studio.ACTIVE else Studio.CHIP, 16f, if (selected) Studio.ACTIVE else Studio.HAIRLINE), 16f)
                        isClickable = true; isFocusable = true
                        val icon = ImageView(ctx).apply {
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            setImageBitmap(ShapesRenderer.render(120, 120, name, if (selected) Studio.ON_LIGHT else Studio.ACTIVE, 72, 100, false, 2))
                        }
                        addView(icon, LinearLayout.LayoutParams(dp(62), dp(62)))
                        addView(Studio.text(ctx, name, 11f, if (selected) Studio.ON_LIGHT else Studio.MUTED_LABEL, 600).apply { gravity = Gravity.CENTER; setPadding(0, dp(7), 0, 0) })
                        setOnClickListener { shapeName = name; refreshPreview(); page.dismiss() }
                    }
                    val lp = GridLayout.LayoutParams().apply { width = 0; height = dp(112); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); setMargins(dp(5), dp(5), dp(5), dp(5)) }
                    grid.addView(tile, lp)
                }
                pageBody.addView(grid)
            }
        }
        drawerButtons.addView(shapePageButton, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(8) })

        if (!eraserMode) {
            val colorPageButton = Studio.pillButton(ctx, "Colors", false, null, 52) {
                openSelectionPage("Choose Color", "Select a color for the shape") { pageBody, page ->
                    val current = View(ctx).apply { background = Studio.surface(ctx, dialogShapeColor, 16f, Studio.HAIRLINE) }
                    pageBody.addView(Studio.text(ctx, "CURRENT COLOR", 11f, Studio.MUTED_LABEL, 700))
                    pageBody.addView(current, LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(8); bottomMargin = dp(14) })
                    val hex = EditText(ctx).apply {
                        setSingleLine(); hint = "#RRGGBB"; setText(String.format("#%06X", dialogShapeColor and 0xFFFFFF))
                        textSize = 14f; setTextColor(Studio.ACTIVE); setPadding(dp(14), 0, dp(14), 0)
                        background = Studio.surface(ctx, Studio.BACKGROUND, 12f)
                    }
                    pageBody.addView(hex, LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(12) })
                    val grid = GridLayout(ctx).apply { columnCount = 5 }
                    palette.forEach { color ->
                        val swatch = View(ctx).apply {
                            background = Studio.swatchDrawable(ctx, color, color == dialogShapeColor)
                            isClickable = true
                            setOnClickListener { dialogShapeColor = color; applySelectedColor(color); current.background = Studio.surface(ctx, color, 16f, Studio.HAIRLINE); hex.setText(String.format("#%06X", color and 0xFFFFFF)); refreshPreview(); page.dismiss() }
                        }
                        grid.addView(swatch, GridLayout.LayoutParams().apply { width = 0; height = dp(54); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); setMargins(dp(5), dp(5), dp(5), dp(5)) })
                    }
                    pageBody.addView(grid)
                    pageBody.addView(Studio.pillButton(ctx, "Custom color picker", false, null, 48) { page.dismiss(); dialog?.dismiss(); openColorSheet(dialogShapeColor) }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(14) })
                    pageBody.addView(Studio.pillButton(ctx, "Apply HEX color", true, null, 48) {
                        val raw = hex.text.toString().trim().removePrefix("#")
                        if (raw.length == 6) runCatching { dialogShapeColor = Color.parseColor("#$raw") }
                        applySelectedColor(dialogShapeColor); refreshPreview(); page.dismiss()
                    }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(8) })
                }
            }
            drawerButtons.addView(colorPageButton, LinearLayout.LayoutParams(0, dp(52), 1f))
        }
        panel.addView(drawerButtons, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })

        // Styling controls are grouped into a compact settings surface.
        panel.addView(Studio.sectionTitle(ctx, "STYLE"), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        val segment = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = Studio.surface(ctx, Studio.BACKGROUND, 15f)
        }
        val fillChip = Studio.chip(ctx, "Fill", shapeFillMode, 38) {}
        val strokeChip = Studio.chip(ctx, "Stroke", !shapeFillMode, 38) {}
        fun updateMode() {
            Studio.styleChip(fillChip, shapeFillMode)
            Studio.styleChip(strokeChip, !shapeFillMode)
            refreshPreview()
        }
        fillChip.setOnClickListener { shapeFillMode = true; updateMode() }
        strokeChip.setOnClickListener { shapeFillMode = false; updateMode() }
        segment.addView(fillChip, LinearLayout.LayoutParams(0, dp(38), 1f))
        segment.addView(strokeChip, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginStart = dp(3) })
        panel.addView(segment, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        panel.addView(Studio.SliderRow(ctx, "Opacity", 0, 100, shapeOpacityPct, "%", labelWidthDp = 76) { v, _ ->
            shapeOpacityPct = v; refreshPreview()
        }.root)
        panel.addView(Studio.SliderRow(ctx, "Stroke width", 1, 20, shapeStrokeWidthPct, "x", labelWidthDp = 92) { v, _ ->
            shapeStrokeWidthPct = v; refreshPreview()
        }.root)
        panel.addView(Studio.SliderRow(ctx, "Scale", 12, 100, shapeScalePct, "%", labelWidthDp = 76) { v, _ ->
            shapeScalePct = v; refreshPreview()
        }.root)
        refreshPreview()

        if (!eraserMode) {
            panel.addView(Studio.pillButton(ctx, "Fill canvas background", false, R.drawable.ic_layers, 42) {
                editor.addBackgroundLayer(dialogShapeColor)
                Studio.toast(this, "Background layer added")
                dialog?.dismiss()
            }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(12) })
        }

        val actions = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(14), 0, 0)
        }
        actions.addView(Studio.pillButton(ctx, "Cancel", false) { dialog?.dismiss() })
        actions.addView(
            Studio.pillButton(ctx, if (eraserMode) "Use Shape Eraser" else if (editIndex != null) "Save Changes" else "Add Shape", true) {
                if (eraserMode) {
                    val settings = editor.getEraserSettings()
                    val mapped = when (shapeName) {
                        "Square", "Rounded" -> com.memelab.editor.tools.EraserShape.SQUARE
                        "Diamond" -> com.memelab.editor.tools.EraserShape.DIAMOND
                        "Triangle" -> com.memelab.editor.tools.EraserShape.TRIANGLE
                        "Star", "Burst" -> com.memelab.editor.tools.EraserShape.STAR
                        "Heart" -> com.memelab.editor.tools.EraserShape.HEART
                        else -> com.memelab.editor.tools.EraserShape.CIRCLE
                    }
                    editor.setEraserSettings(settings.copy(
                        type = com.memelab.editor.tools.EraserType.SHAPE,
                        shape = mapped,
                        shapeMode = if (shapeFillMode) com.memelab.editor.tools.EraserShapeMode.FILL else com.memelab.editor.tools.EraserShapeMode.STROKE,
                        size = shapeScalePct.toFloat()
                    ))
                    refreshEraserSummary()
                } else {
                    val spec = ShapeLayerSpec(shapeName, dialogShapeColor, shapeScalePct,
                        shapeOpacityPct, shapeFillMode, shapeStrokeWidthPct)
                    if (editIndex != null) editor.updateShapeLayer(editIndex, spec)
                    else editor.addShapeLayer(shapeName, dialogShapeColor, shapeScalePct,
                        shapeOpacityPct, shapeFillMode, shapeStrokeWidthPct)
                }
                dialog?.dismiss()
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) }
        )
        panel.addView(actions)
        dialog = Studio.showSheet(this, panel, 0.92f)
    }

    // ── Crop ──────────────────────────────────────────────────────────────────────────────────

    private fun showCropDialog() {
        // Crop directly over the working canvas so the artwork remains large and easy to inspect.
        if (!::canvasCard.isInitialized || !::stage.isInitialized) return
        if (canvasCard.findViewWithTag<View>("memelab_crop_overlay") != null) return

        val source = editor.exportBitmap(includeSelectionGuides = false)
        val cropView = CropOverlayView(this, source).apply {
            tag = "memelab_crop_overlay"
            background = Studio.surface(this@MainActivity, Studio.CANVAS, 16f)
            clipToOutline = true
        }
        val oldEditorVisibility = editor.visibility
        editor.visibility = View.INVISIBLE
        canvasCard.addView(cropView, FrameLayout.LayoutParams(-1, -1))

        lateinit var bottomBar: LinearLayout
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Studio.surface(this@MainActivity, Studio.PANEL, 22f)
            elevation = dp(12).toFloat()
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        topBar.addView(Studio.iconButton(this, R.drawable.ic_close, "Cancel crop", 42, 22, Studio.ACTIVE, true) {
            finishCropMode(cropView, source, oldEditorVisibility, topBar, bottomBar)
        })
        topBar.addView(Studio.text(this, "Crop", 16f, Studio.ACTIVE, 700).apply {
            setPadding(dp(8), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        topBar.addView(Studio.pillButton(this, "↻ Rotate", false) { cropView.rotateClockwise() })

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Studio.surface(this@MainActivity, Studio.PANEL, 22f)
            elevation = dp(14).toFloat()
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val ratioRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val ratioChips = mutableListOf<TextView>()
        var selectedRatioIdx = 0
        fun refreshRatioChips() {
            ratioChips.forEachIndexed { i, chip -> Studio.styleChip(chip, i == selectedRatioIdx) }
        }
        fun ratioButton(label: String, ratio: Float?) {
            val idx = ratioChips.size
            val chip = Studio.chip(this, label, idx == 0, 36) {
                selectedRatioIdx = idx
                refreshRatioChips()
                cropView.setRatio(ratio)
            }
            ratioChips.add(chip)
            ratioRow.addView(chip, LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                if (idx > 0) marginStart = dp(5)
            })
        }
        ratioButton("Free", null)
        ratioButton("1:1", 1f)
        ratioButton("4:5", 0.8f)
        ratioButton("16:9", 16f / 9f)
        ratioButton("9:16", 9f / 16f)
        bottomBar.addView(ratioRow)
        bottomBar.addView(Studio.pillButton(this, "Apply Crop", true, R.drawable.ic_check) {
            editor.cropArtwork(cropView.normalizedCrop(), cropView.rotationDegrees)
            finishCropMode(cropView, source, oldEditorVisibility, topBar, bottomBar)
        }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(9) })

        stage.addView(topBar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply {
            setMargins(dp(12), dp(12), dp(12), 0)
        })
        stage.addView(bottomBar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            setMargins(dp(12), 0, dp(12), dp(12))
        })
    }

    private fun finishCropMode(
        cropView: CropOverlayView,
        source: Bitmap,
        oldEditorVisibility: Int,
        topBar: View,
        bottomBar: View?
    ) {
        canvasCard.removeView(cropView)
        cropView.release()
        stage.removeView(topBar)
        bottomBar?.let { stage.removeView(it) }
        editor.visibility = oldEditorVisibility
        if (!source.isRecycled) source.recycle()
    }

    // ── Object Remover (in-place canvas mode) ────────────────────────────────────────────────

    private fun showObjectRemover() {
        if (!::canvasCard.isInitialized || !::stage.isInitialized) return
        if (!openCvReady) {
            Studio.toast(this, "Object Remover couldn't initialize OpenCV")
            return
        }
        if (canvasCard.findViewWithTag<View>("irock_object_remover_overlay") != null) return

        val source = editor.exportBitmap(includeSelectionGuides = false)
        objectRemoverSource = source
        objectRemoverInitialVisibility = editor.visibility
        val overlay = ObjectRemoverOverlayView(this, source).apply {
            tag = "irock_object_remover_overlay"
            background = Studio.surface(this@MainActivity, Studio.CANVAS, 16f)
        }
        objectRemoverOverlay = overlay
        editor.visibility = View.INVISIBLE
        canvasCard.addView(overlay, FrameLayout.LayoutParams(-1, -1))

        val topBar = LinearLayout(this).apply {
            tag = "irock_object_remover_top"
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Studio.surface(this@MainActivity, Studio.PANEL, 22f)
            elevation = dp(12).toFloat()
            setPadding(dp(9), dp(6), dp(9), dp(6))
        }
        val cancelTop = Studio.iconButton(this, R.drawable.ic_close, "Cancel object removal", 42, 22, Studio.ACTIVE, true) {
            finishObjectRemover(false)
        }
        topBar.addView(cancelTop)
        topBar.addView(Studio.text(this, "Object Remover", 15f, Studio.ACTIVE, 700),
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(7) })
        val before = Studio.pillButton(this, "Before", false) { }
        before.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> overlay.setShowOriginal(true)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> overlay.setShowOriginal(false)
            }
            true
        }
        topBar.addView(before)
        topBar.addView(Studio.pillButton(this, "Done", true, R.drawable.ic_check) {
            finishObjectRemover(true)
        }.apply { contentDescription = "Finish object removal" }, LinearLayout.LayoutParams(-2, dp(40)).apply { marginStart = dp(6) })

        val bottomBar = LinearLayout(this).apply {
            tag = "irock_object_remover_bottom"
            orientation = LinearLayout.VERTICAL
            background = Studio.surface(this@MainActivity, Studio.PANEL, 24f)
            elevation = dp(16).toFloat()
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val sliderHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        sliderHeader.addView(Studio.text(this, "BRUSH SIZE", 10f, Studio.MUTED, 700).apply { letterSpacing = .12f },
            LinearLayout.LayoutParams(0, -2, 1f))
        val brushValue = Studio.text(this, "34", 12f, Studio.ACTIVE, 600)
        sliderHeader.addView(brushValue)
        bottomBar.addView(sliderHeader)

        val slider = ObjectRemoverBrushSlider(this, 34, onValueChanged = { value, fromUser ->
            brushValue.text = value.toString()
            overlay.setBrushSizeDp(value.toFloat())
            if (fromUser) bottomBar.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE)
        }, onFinished = { overlay.hideBrushPreview() })
        bottomBar.addView(slider, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(2) })

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(5), 0, 0)
        }
        fun actionIcon(res: Int, label: String, enabled: () -> Boolean, action: () -> Unit): ImageButton {
            return Studio.iconButton(this, res, label, 42, 21, Studio.ACTIVE, true, action).apply {
                alpha = if (enabled()) 1f else .35f
            }
        }
        val undo = actionIcon(R.drawable.ic_undo, "Undo", { overlay.canUndo() }) { overlay.undo() }
        val redo = actionIcon(R.drawable.ic_redo, "Redo", { overlay.canRedo() }) { overlay.redo() }
        val reset = actionIcon(R.drawable.ic_clear, "Reset brush", { true }) { overlay.reset() }
        actionRow.addView(undo); actionRow.addView(redo); actionRow.addView(reset)
        actionRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        actionRow.addView(Studio.pillButton(this, "Apply", true, R.drawable.ic_check) {
            runObjectRemoval(overlay, undo, redo)
        }, LinearLayout.LayoutParams(-2, dp(42)))
        bottomBar.addView(actionRow)

        stage.addView(topBar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply {
            setMargins(dp(12), dp(12), dp(12), 0)
        })
        stage.addView(bottomBar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            setMargins(dp(12), 0, dp(12), dp(12))
        })
        overlay.setBrushSizeDp(34f)
        overlay.hideBrushPreview()
        overlay.setOnTouchListener { _, _ ->
            undo.alpha = if (overlay.canUndo()) 1f else .35f
            redo.alpha = if (overlay.canRedo()) 1f else .35f
            false
        }
    }

    private fun runObjectRemoval(overlay: ObjectRemoverOverlayView, undo: View, redo: View) {
        if (objectRemovalBusy) return
        if (!overlay.hasStrokes()) { Studio.toast(this, "Brush over an object first"); return }
        val maskBitmap = overlay.buildMask()

        objectRemovalBusy = true
        val progress = ProgressBar(this).apply { isIndeterminate = true }
        val scrim = FrameLayout(this).apply {
            setBackgroundColor(0x55000000)
            addView(progress, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
        }
        stage.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        val source = overlay.currentBitmap().copy(Bitmap.Config.ARGB_8888, true)
        objectRemovalExecutor.execute {
            var result: Bitmap? = null
            var failure: Throwable? = null
            try { result = inpaintWithOpenCv(source, maskBitmap) } catch (t: Throwable) { failure = t }
            source.recycle(); maskBitmap.recycle()
            runOnUiThread {
                stage.removeView(scrim)
                objectRemovalBusy = false
                val output = result
                if (output != null) {
                    overlay.replaceWorkingBitmap(output)
                    undo.alpha = 1f
                    redo.alpha = .35f
                    Studio.toast(this, "Object removed. Brush another area or tap Done.")
                } else {
                    Studio.toast(this, "Couldn't remove that area${failure?.message?.let { ": $it" } ?: ""}")
                }
            }
        }
    }

    private fun inpaintWithOpenCv(source: Bitmap, maskBitmap: Bitmap): Bitmap {
        val rgba = Mat()
        val rgb = Mat()
        val alpha = Mat()
        val maskRgba = Mat()
        val maskGray = Mat()
        val dilated = Mat()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(5.0, 5.0))
        val resultRgb = Mat()
        val resultRgba = Mat()
        try {
            Utils.bitmapToMat(source, rgba)
            Utils.bitmapToMat(maskBitmap, maskRgba)
            Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
            Core.extractChannel(rgba, alpha, 3)
            Imgproc.cvtColor(maskRgba, maskGray, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.threshold(maskGray, maskGray, 1.0, 255.0, Imgproc.THRESH_BINARY)
            Imgproc.dilate(maskGray, dilated, kernel)
            Photo.inpaint(rgb, dilated, resultRgb, 5.0, Photo.INPAINT_TELEA)
            Imgproc.cvtColor(resultRgb, resultRgba, Imgproc.COLOR_RGB2RGBA)
            Core.insertChannel(alpha, resultRgba, 3)
            return Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888).also {
                Utils.matToBitmap(resultRgba, it)
            }
        } finally {
            rgba.release(); rgb.release(); alpha.release(); maskRgba.release(); maskGray.release()
            dilated.release(); kernel.release(); resultRgb.release(); resultRgba.release()
        }
    }

    private fun finishObjectRemover(commit: Boolean) {
        if (objectRemovalBusy) return
        val overlay = objectRemoverOverlay ?: return
        if (commit) {
            val finalBitmap = overlay.currentBitmap().copy(Bitmap.Config.ARGB_8888, true)
            editor.replaceArtworkWithBitmap(finalBitmap, "Object Removed")
        }
        canvasCard.removeView(overlay)
        overlay.release()
        objectRemoverOverlay = null
        objectRemoverSource?.let { if (!it.isRecycled) it.recycle() }
        objectRemoverSource = null
        editor.visibility = objectRemoverInitialVisibility
        // Remove the transient bars by their tags.
        stage.findViewWithTag<View>("irock_object_remover_top")?.let { stage.removeView(it) }
        stage.findViewWithTag<View>("irock_object_remover_bottom")?.let { stage.removeView(it) }
        // Bars are tagged by locating the two most recently added non-canvas children.
        val children = (0 until stage.childCount).map { stage.getChildAt(it) }
        children.filter { it.tag == "irock_object_remover_top" || it.tag == "irock_object_remover_bottom" }.forEach(stage::removeView)
    }

    // ── Export ────────────────────────────────────────────────────────────────────────────────

    private fun exportImage() {
        val bitmap = editor.exportBitmap(includeSelectionGuides = false)

        val saved = ExportManager.savePng(this, bitmap)

        Studio.toast(
            this,
            if (saved) "Saved to Pictures/MemeLab" else "Export failed",
            if (saved) 3200L else 2200L
        )

        bitmap.recycle()
    }

    override fun onDestroy() {
        objectRemovalExecutor.shutdownNow()
        sparklePulseAnimator?.cancel()
        sparklePulseAnimator = null
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
