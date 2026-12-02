package com.memelab.editor.tools

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * The seven eraser presets. Each preset is a genuinely different erasing
 * algorithm (see [EraserStroker]); the flags below say which of the shared
 * controls actually influence that algorithm so the UI only shows sliders
 * that do something.
 */
enum class EraserType(
    val label: String,
    val subtitle: String,
    val usesHardness: Boolean,
    val usesTexture: Boolean,
    val usesShape: Boolean,
    val textureLabel: String,
    val defaultHardness: Int,
    val defaultTexture: Int
) {
    SOFT("Soft", "Smooth, feathered edges", true, false, false, "", 20, 0),
    HARD("Hard", "Sharp, clean edges", false, false, false, "", 100, 0),
    GRAIN("Grain", "Rough, grainy removal", false, true, false, "Grain", 100, 60),
    PIXEL("Pixel", "Blocky, pixelated removal", false, true, false, "Pixel size", 100, 45),
    TEXTURE("Texture", "Irregular, textured removal", false, true, false, "Roughness", 100, 55),
    SPRAY("Spray", "Scattered, spray-like removal", true, true, false, "Density", 40, 60),
    SHAPE("Shape", "Circle, square, star and more", true, false, true, "", 100, 0)
}

enum class EraserShapeMode(val label: String) {
    STROKE("Stroke"), FILL("Fill")
}

enum class EraserShape(val label: String) {
    CIRCLE("Circle"),
    SQUARE("Square"),
    DIAMOND("Diamond"),
    TRIANGLE("Triangle"),
    STAR("Star"),
    HEART("Heart");

    /** Outline centred on (0,0) that fits inside a circle of the given radius. */
    fun buildPath(radius: Float, out: Path = Path()): Path {
        out.reset()
        val r = radius
        when (this) {
            CIRCLE -> out.addOval(RectF(-r, -r, r, r), Path.Direction.CW)

            SQUARE -> {
                val h = r * 0.88f
                out.addRect(-h, -h, h, h, Path.Direction.CW)
            }

            DIAMOND -> {
                val d = r * 1.05f
                out.moveTo(0f, -d)
                out.lineTo(d, 0f)
                out.lineTo(0f, d)
                out.lineTo(-d, 0f)
                out.close()
            }

            TRIANGLE -> {
                val d = r * 1.08f
                for (i in 0 until 3) {
                    val a = (-PI / 2.0 + i * 2.0 * PI / 3.0)
                    val px = (cos(a) * d).toFloat()
                    val py = (sin(a) * d).toFloat() + d * 0.25f
                    if (i == 0) out.moveTo(px, py) else out.lineTo(px, py)
                }
                out.close()
            }

            STAR -> {
                val outer = r * 1.12f
                val inner = outer * 0.45f
                for (i in 0 until 10) {
                    val a = (-PI / 2.0 + i * PI / 5.0)
                    val rad = if (i % 2 == 0) outer else inner
                    val px = (cos(a) * rad).toFloat()
                    val py = (sin(a) * rad).toFloat()
                    if (i == 0) out.moveTo(px, py) else out.lineTo(px, py)
                }
                out.close()
            }

            HEART -> {
                val s = r * 1.05f
                out.moveTo(0f, s * 0.95f)
                out.cubicTo(-s * 1.35f, s * 0.15f, -s * 0.85f, -s * 0.95f, 0f, -s * 0.38f)
                out.cubicTo(s * 0.85f, -s * 0.95f, s * 1.35f, s * 0.15f, 0f, s * 0.95f)
                out.close()
            }
        }
        return out
    }
}

/**
 * Everything the eraser needs. [size] is the brush diameter in view pixels.
 * [opacity] is 1..100. [hardness] and [texture] are 0..100 and are only read
 * when the active [type] says it uses them.
 */
data class EraserSettings(
    val type: EraserType = EraserType.HARD,
    val size: Float = 24f,
    val opacity: Int = 100,
    val hardness: Int = 100,
    val texture: Int = 50,
    val shape: EraserShape = EraserShape.CIRCLE,
    val shapeMode: EraserShapeMode = EraserShapeMode.STROKE
) {
    fun sanitized(): EraserSettings = copy(
        size = size.coerceIn(2f, 120f),
        opacity = opacity.coerceIn(1, 100),
        hardness = hardness.coerceIn(0, 100),
        texture = texture.coerceIn(0, 100)
    )

    /** Switching preset loads that preset's own hardness/texture defaults. */
    fun withType(newType: EraserType): EraserSettings = copy(
        type = newType,
        hardness = newType.defaultHardness,
        texture = newType.defaultTexture
    )
}

/** Procedural tiles used by the Grain and Texture erasers. */
internal object EraserTextures {

    private val cache = HashMap<Int, Bitmap>()

    private fun remember(key: Int, make: () -> Bitmap): Bitmap {
        cache[key]?.let { if (!it.isRecycled) return it }
        if (cache.size > 24) cache.clear()
        val bmp = make()
        cache[key] = bmp
        return bmp
    }

    /** Binary speckle. Higher [amount] (0..1) leaves fewer erased specks. */
    fun grainTile(amount: Float, variant: Int): Bitmap {
        val q = (amount.coerceIn(0f, 1f) * 20f).toInt()
        return remember(1000 + q * 10 + variant) {
            val size = 96
            val coverage = 1f - 0.86f * (q / 20f)
            val rnd = Random(7919 + variant * 31 + q)
            val px = IntArray(size * size) {
                if (rnd.nextFloat() < coverage) Color.WHITE else Color.TRANSPARENT
            }
            Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
        }
    }

    /** Smooth blotchy fractal noise, thresholded into an irregular mask. */
    fun textureTile(roughness: Float): Bitmap {
        val q = (roughness.coerceIn(0f, 1f) * 20f).toInt()
        return remember(5000 + q) {
            val size = 192
            val rnd = Random(104729)
            val octaves = intArrayOf(5, 10, 20, 40)
            val weights = floatArrayOf(0.46f, 0.27f, 0.17f, 0.10f)
            val field = FloatArray(size * size)

            for (o in octaves.indices) {
                val cells = octaves[o]
                val grid = FloatArray(cells * cells) { rnd.nextFloat() }
                for (y in 0 until size) {
                    val gy = y * cells / size.toFloat()
                    val y0 = floor(gy).toInt()
                    val fy = gy - y0
                    val sy = fy * fy * (3f - 2f * fy)
                    val ya = y0 % cells
                    val yb = (y0 + 1) % cells
                    for (x in 0 until size) {
                        val gx = x * cells / size.toFloat()
                        val x0 = floor(gx).toInt()
                        val fx = gx - x0
                        val sx = fx * fx * (3f - 2f * fx)
                        val xa = x0 % cells
                        val xb = (x0 + 1) % cells
                        val top = grid[ya * cells + xa] * (1f - sx) + grid[ya * cells + xb] * sx
                        val bot = grid[yb * cells + xa] * (1f - sx) + grid[yb * cells + xb] * sx
                        field[y * size + x] += (top * (1f - sy) + bot * sy) * weights[o]
                    }
                }
            }

            var lo = Float.MAX_VALUE
            var hi = -Float.MAX_VALUE
            for (v in field) {
                lo = min(lo, v)
                hi = max(hi, v)
            }
            val span = max(hi - lo, 1e-4f)

            val threshold = 0.04f + 0.84f * (q / 20f)
            val band = 0.05f

            val px = IntArray(size * size) { i ->
                val v = (field[i] - lo) / span
                val t = ((v - (threshold - band)) / (2f * band)).coerceIn(0f, 1f)
                val a = (t * t * (3f - 2f * t) * 255f).toInt()
                Color.argb(a, 255, 255, 255)
            }
            Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
        }
    }
}

/**
 * Draws one eraser stroke into a transparent *mask* bitmap. White pixels in
 * the mask mean "remove this". The mask is later composited onto the target
 * layer with DST_OUT at the eraser opacity, so the target is only modified
 * when the stroke is committed (which keeps undo/redo snapshots exact).
 *
 * Coordinates handed to [begin]/[lineTo] are in the mask's own pixel space.
 * [sx]/[sy] are mask pixels per "view pixel"; all sizes in [EraserSettings]
 * are in view pixels, so the brush looks the same size on every layer type
 * regardless of the layer bitmap's resolution (and stays round on captions,
 * whose mask is stretched non-uniformly over the text box).
 */
internal class EraserStroker(
    private val canvas: Canvas,
    settings: EraserSettings,
    private val sx: Float,
    private val sy: Float,
    seed: Int = System.nanoTime().toInt()
) {
    private val type = settings.type
    private val shape = settings.shape
    private val settingsShapeMode = settings.shapeMode
    private val diameter = settings.size.coerceIn(2f, 400f)
    private val radius = diameter / 2f
    private val tex = settings.texture.coerceIn(0, 100) / 100f
    private val hard = (
        if (type.usesHardness) settings.hardness else type.defaultHardness
        ).coerceIn(0, 100) / 100f

    private val rnd = Random(seed)
    private var carry = 0f
    private var lastLx = 0f
    private var lastLy = 0f

    // ---- per-type resources -------------------------------------------------

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = diameter
    }

    // Grain draws a dense core and a sparser outer ring.
    private val coreGrainPaint: Paint?
    private val outerGrainPaint: Paint?

    private val softPaint: Paint?
    private val pixelPaint: Paint?
    private val sprayPaint: Paint?
    private val shapePaint: Paint?
    private val shapePath: Path?
    private val shapeScratch = Path()
    private val shapeMatrix = Matrix()

    private val cell: Float = max(2.5f, diameter * (0.05f + 0.30f * tex))
    private val visitedCells = HashSet<Long>()

    private val spacing: Float = when (type) {
        EraserType.SOFT -> max(0.75f, diameter * 0.08f)
        EraserType.PIXEL -> cell
        EraserType.SPRAY -> max(0.75f, diameter * 0.05f)
        EraserType.SHAPE -> max(1f, diameter * 0.10f)
        else -> 1f
    }

    private val sprayExponent = 0.5f + 1.3f * (1f - hard)
    private val sprayDotRadius = (radius * 0.05f).coerceIn(1f, 3.2f)

    // Each stamp sweeps ~0.2 * R^2 of new area (spacing is 0.1 * diameter);
    // scatter enough dots to hit the density the slider asks for.
    private val sprayDotsPerStamp = max(
        2,
        (
            (0.10f + 0.90f * tex) * 0.2f * radius * radius /
                (PI.toFloat() * sprayDotRadius * sprayDotRadius)
            ).toInt()
    )

    init {
        var core: Paint? = null
        var outer: Paint? = null
        var soft: Paint? = null
        var pixel: Paint? = null
        var spray: Paint? = null
        var shp: Paint? = null
        var sp: Path? = null

        when (type) {
            EraserType.GRAIN -> {
                core = shaderPaint(EraserTextures.grainTile(tex, 0), 1.6f, false)
                core.strokeWidth = diameter * 0.72f
                outer = shaderPaint(
                    EraserTextures.grainTile((tex * 0.6f + 0.4f).coerceAtMost(1f), 1),
                    1.6f,
                    false
                )
            }

            EraserType.TEXTURE -> {
                core = shaderPaint(EraserTextures.textureTile(tex), 2.4f, true)
            }

            EraserType.SOFT -> {
                val inner = (hard * 0.97f).coerceIn(0f, 0.97f)
                soft = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    shader = RadialGradient(
                        0f, 0f, radius,
                        intArrayOf(Color.WHITE, Color.WHITE, Color.TRANSPARENT),
                        floatArrayOf(0f, inner, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
            }

            EraserType.PIXEL -> {
                pixel = Paint().apply {
                    color = Color.WHITE
                    style = Paint.Style.FILL
                    isAntiAlias = false
                }
            }

            EraserType.SPRAY -> {
                spray = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    style = Paint.Style.FILL
                }
            }

            EraserType.SHAPE -> {
                sp = shape.buildPath(radius)
                val softness = 1f - hard
                val blur = softness * radius * 0.55f * (sx + sy) * 0.5f
                shp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    style = Paint.Style.FILL
                    maskFilter = if (blur > 0.6f) {
                        BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
                    } else {
                        null
                    }
                }
            }

            EraserType.HARD -> Unit
        }

        coreGrainPaint = if (type == EraserType.GRAIN || type == EraserType.TEXTURE) core else null
        outerGrainPaint = outer
        softPaint = soft
        pixelPaint = pixel
        sprayPaint = spray
        shapePaint = shp
        shapePath = sp
    }

    private fun shaderPaint(tile: Bitmap, tileScale: Float, smooth: Boolean): Paint {
        val shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        val m = Matrix()
        m.postScale(tileScale, tileScale)
        m.postTranslate(rnd.nextFloat() * tile.width, rnd.nextFloat() * tile.height)
        shader.setLocalMatrix(m)

        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.shader = shader
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = diameter
            isFilterBitmap = smooth
        }
    }

    // ---- public API ---------------------------------------------------------

    fun begin(bx: Float, by: Float) {
        val lx = bx / sx
        val ly = by / sy
        lastLx = lx
        lastLy = ly
        carry = 0f
        visitedCells.clear()

        when (type) {
            EraserType.HARD,
            EraserType.GRAIN,
            EraserType.TEXTURE -> lineSegment(lx, ly, lx + 0.01f, ly + 0.01f)

            EraserType.SOFT -> softStamp(lx, ly)
            EraserType.PIXEL -> pixelSegment(lx, ly, lx, ly)
            EraserType.SPRAY -> sprayStamp(lx, ly)
            EraserType.SHAPE -> Unit // Shape eraser is a single geometric drag, not a freehand stamp.
        }
    }

    fun lineTo(bx0: Float, by0: Float, bx1: Float, by1: Float) {
        val x0 = bx0 / sx
        val y0 = by0 / sy
        val x1 = bx1 / sx
        val y1 = by1 / sy

        when (type) {
            EraserType.HARD,
            EraserType.GRAIN,
            EraserType.TEXTURE -> lineSegment(x0, y0, x1, y1)

            EraserType.SOFT -> stampAlong(x0, y0, x1, y1) { x, y -> softStamp(x, y) }
            EraserType.PIXEL -> pixelSegment(x0, y0, x1, y1)
            EraserType.SPRAY -> stampAlong(x0, y0, x1, y1) { x, y -> sprayStamp(x, y) }
            EraserType.SHAPE -> Unit // updated by drawShapeGesture() from the drag bounds
        }

        lastLx = x1
        lastLy = y1
    }

    /** Draw one clean geometric eraser mask from the drag's start/end bounds. */
    fun drawShapeGesture(x0: Float, y0: Float, x1: Float, y1: Float) {
        if (type != EraserType.SHAPE) return
        val left = min(x0, x1)
        val top = min(y0, y1)
        val right = max(x0, x1)
        val bottom = max(y0, y1)
        val rect = if (right - left < 2f || bottom - top < 2f) {
            val cx = (x0 + x1) * 0.5f
            val cy = (y0 + y1) * 0.5f
            RectF(cx - radius, cy - radius, cx + radius, cy + radius)
        } else RectF(left, top, right, bottom)

        val normalized = shape.buildPath(1f, Path())
        val bounds = RectF()
        normalized.computeBounds(bounds, true)
        val matrix = Matrix().apply {
            setRectToRect(bounds, rect, Matrix.ScaleToFit.FILL)
        }
        normalized.transform(matrix)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = if (settingsShapeMode == EraserShapeMode.FILL) Paint.Style.FILL else Paint.Style.STROKE
            strokeWidth = (diameter * (sx + sy) * 0.5f).coerceAtLeast(1f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(normalized, p)
    }

    // ---- algorithms ---------------------------------------------------------

    /** Hard / Grain / Texture: a stroked line (optionally through a texture shader). */
    private fun lineSegment(x0: Float, y0: Float, x1: Float, y1: Float) {
        canvas.save()
        canvas.scale(sx, sy)

        when (type) {
            EraserType.GRAIN -> {
                outerGrainPaint?.let { canvas.drawLine(x0, y0, x1, y1, it) }
                coreGrainPaint?.let { canvas.drawLine(x0, y0, x1, y1, it) }
            }

            EraserType.TEXTURE -> {
                // Randomly narrow each piece of the stroke so its edge wobbles.
                val p = coreGrainPaint ?: linePaint
                val jitter = 0.08f + 0.32f * tex
                p.strokeWidth = diameter * (1f - jitter * rnd.nextFloat())
                canvas.drawLine(x0, y0, x1, y1, p)
            }

            else -> canvas.drawLine(x0, y0, x1, y1, linePaint)
        }

        canvas.restore()
    }

    private inline fun stampAlong(
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        stamp: (Float, Float) -> Unit
    ) {
        val dx = x1 - x0
        val dy = y1 - y0
        val len = hypot(dx, dy)
        if (len < 1e-4f) return

        // Safety net: never emit an unbounded number of stamps for one segment.
        val step = max(spacing, len / 600f)

        var d = step - carry
        while (d <= len) {
            val t = d / len
            stamp(x0 + dx * t, y0 + dy * t)
            d += step
        }
        carry = len - (d - step)
    }

    private fun softStamp(x: Float, y: Float) {
        val p = softPaint ?: return
        canvas.save()
        canvas.scale(sx, sy)
        canvas.translate(x, y)
        canvas.drawCircle(0f, 0f, radius, p)
        canvas.restore()
    }

    private fun sprayStamp(x: Float, y: Float) {
        val p = sprayPaint ?: return
        canvas.save()
        canvas.scale(sx, sy)

        for (i in 0 until sprayDotsPerStamp) {
            val angle = rnd.nextFloat() * (2.0 * PI).toFloat()
            val dist = radius * rnd.nextFloat().pow(sprayExponent)
            val r = sprayDotRadius * (0.6f + 0.8f * rnd.nextFloat())
            canvas.drawCircle(
                x + cos(angle) * dist,
                y + sin(angle) * dist,
                r,
                p
            )
        }

        canvas.restore()
    }

    private fun pixelSegment(x0: Float, y0: Float, x1: Float, y1: Float) {
        val p = pixelPaint ?: return

        val i0 = floor((min(x0, x1) - radius) / cell).toInt()
        val i1 = floor((max(x0, x1) + radius) / cell).toInt()
        val j0 = floor((min(y0, y1) - radius) / cell).toInt()
        val j1 = floor((max(y0, y1) + radius) / cell).toInt()

        canvas.save()
        canvas.scale(sx, sy)

        for (j in j0..j1) {
            val cy = (j + 0.5f) * cell
            for (i in i0..i1) {
                val cx = (i + 0.5f) * cell
                if (distanceToSegment(cx, cy, x0, y0, x1, y1) <= radius) {
                    val key = (i.toLong() shl 32) xor (j.toLong() and 0xFFFFFFFFL)
                    if (visitedCells.add(key)) {
                        canvas.drawRect(
                            i * cell,
                            j * cell,
                            (i + 1) * cell,
                            (j + 1) * cell,
                            p
                        )
                    }
                }
            }
        }

        canvas.restore()
    }

    private fun shapeStamp(x: Float, y: Float) {
        val base = shapePath ?: return
        val p = shapePaint ?: return

        shapeMatrix.reset()
        shapeMatrix.setScale(sx, sy)
        shapeMatrix.postTranslate(x * sx, y * sy)

        shapeScratch.set(base)
        shapeScratch.transform(shapeMatrix)
        canvas.drawPath(shapeScratch, p)
    }

    private fun distanceToSegment(
        px: Float,
        py: Float,
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float
    ): Float {
        val dx = x1 - x0
        val dy = y1 - y0
        val len2 = dx * dx + dy * dy
        if (len2 < 1e-6f) return hypot(px - x0, py - y0)
        val t = (((px - x0) * dx + (py - y0) * dy) / len2).coerceIn(0f, 1f)
        return hypot(px - (x0 + dx * t), py - (y0 + dy * t))
    }
}

/** Renders the thumbnail previews by running the real [EraserStroker]. */
object EraserPreview {

    /**
     * A small "photo" with a sample S-curve stroke erased from it, over a
     * transparency checkerboard. [density] scales sizes so the thumbnail
     * looks the same on every screen.
     */
    fun render(
        settings: EraserSettings,
        widthPx: Int,
        heightPx: Int,
        density: Float
    ): Bitmap {
        val w = max(widthPx, 8)
        val h = max(heightPx, 8)

        val photo = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val pc = Canvas(photo)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(
                    Color.parseColor("#FF7A59"),
                    Color.parseColor("#6366F1"),
                    Color.parseColor("#3B82F6")
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }
        pc.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)

        val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val mc = Canvas(mask)

        // Preview diameter: a fixed fraction of the thumbnail so every preset
        // is comparable, using the preset's own hardness/texture/shape.
        val diameter = (h * 0.27f / density).coerceIn(8f, 40f)
        val stroker = EraserStroker(
            mc,
            settings.copy(size = diameter).sanitized(),
            density,
            density,
            seed = 1234
        )

        val pts = sCurve(w.toFloat(), h.toFloat())
        stroker.begin(pts[0].first, pts[0].second)
        for (i in 1 until pts.size) {
            stroker.lineTo(pts[i - 1].first, pts[i - 1].second, pts[i].first, pts[i].second)
        }

        val cut = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT)
            alpha = (settings.opacity.coerceIn(1, 100) * 255) / 100
        }
        pc.drawBitmap(mask, 0f, 0f, cut)
        mask.recycle()

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val oc = Canvas(out)
        val tile = max(4f, 5f * density)
        val light = Paint().apply { color = Color.parseColor("#E9ECF5") }
        val dark = Paint().apply { color = Color.parseColor("#C9CEDD") }
        var ty = 0
        var y = 0f
        while (y < h) {
            var tx = 0
            var x = 0f
            while (x < w) {
                oc.drawRect(x, y, x + tile, y + tile, if ((tx + ty) % 2 == 0) light else dark)
                x += tile
                tx++
            }
            y += tile
            ty++
        }
        oc.drawBitmap(photo, 0f, 0f, null)
        photo.recycle()
        return out
    }

    private fun sCurve(w: Float, h: Float): List<Pair<Float, Float>> {
        val out = ArrayList<Pair<Float, Float>>()
        val steps = 28
        val x0 = w * 0.14f
        val x1 = w * 0.86f
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val x = x0 + (x1 - x0) * t
            val y = h * 0.5f + sin(t * 2.0 * PI).toFloat() * h * 0.17f
            out.add(x to y)
        }
        return out
    }

    /** Silhouette of a shape for the shape picker chips. */
    fun shapeIconPath(shape: EraserShape, sizePx: Float): Path {
        val p = shape.buildPath(sizePx / 2f * 0.9f)
        p.offset(sizePx / 2f, sizePx / 2f)
        return p
    }
}
