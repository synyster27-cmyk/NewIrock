# MemeLab refactoring — current safe extraction

This package is based on the active root Android project (`app/`) from the supplied `memelab-main.zip`. The duplicate `MemeLab-Android/` project is not used.

## Extracted working components

- `app/src/main/java/com/memelab/editor/tools/BrushTool.kt` — owns the existing PEN/MARKER/AIRBRUSH/ERASER stroke-paint configuration. `MemeCanvasView` delegates stroke appearance setup to it.
- `app/src/main/java/com/memelab/editor/text/FontManager.kt` — central default typeface provider for caption rendering.
- `app/src/main/java/com/memelab/editor/text/TextRenderer.kt` — owns caption text sizing, bounds measurement, and canvas drawing. `MemeCanvasView` delegates to it.
- `app/src/main/java/com/memelab/editor/export/ExportManager.kt` — owns PNG MediaStore export. `MainActivity` delegates saving to it.
- `app/src/main/java/com/memelab/editor/ui/SaveIconDrawable.kt` — extracted reusable save icon drawable.
- `app/src/main/java/com/memelab/editor/layers/CanvasElements.kt` — shared layer model types, retained from Stage 2.
- `app/src/main/java/com/memelab/editor/history/EditorHistory.kt` — undo/redo state container, retained from Stage 2.

## Still intentionally coupled

- `MainActivity.kt` still constructs the current screen, tool panels, caption sheet, layer panel, and wires callbacks. These are Android UI responsibilities and need further extraction into controllers/custom views before MainActivity can become genuinely small.
- `MemeCanvasView.kt` still owns canvas touch routing, layer operations, image transforms, stroke lifecycle, and drawing orchestration. `BrushTool` currently isolates stroke-style setup, not the complete gesture/layer drawing pipeline.
- There are no dedicated filter, crop, sticker, or independent image-adjustment implementations in the supplied original source, so this refactor does not invent empty or nonfunctional tool files for them.

## Verification status

- Source-level structural checks and ZIP integrity checks were performed.
- An Android Gradle build could not be run in this environment: the supplied project has no Gradle wrapper, and this environment has no installed Gradle distribution or Android SDK (`ANDROID_HOME` is unset).
- Therefore this package is **not claimed to be build-tested**. Import it into Android Studio or push to the experimental GitHub repository and run the existing GitHub Actions workflow before installing the APK.

No new dependencies or Android permissions were added. Existing layouts and drawable resources were preserved.


## Toolbar change
- Removed the standalone eyedropper button from the main tool row beside Move/Brush/Eraser.
- Kept the eyedropper button inside the color picker preview row; canvas color sampling remains available there.
- Kept the eyedropper icon resource and `EditorTool.EYEDROPPER` because the color-picker eyedropper still uses them.


## Eraser system upgrade

The single hard/soft eraser was replaced by a preset-based eraser engine, integrated into the existing stroke pipeline (stroke buffer -> commit on pointer-up, undo snapshots taken on pointer-down).

### New files
- `tools/EraserTool.kt` — `EraserType`, `EraserShape`, `EraserSettings`, the `EraserStroker` engine (one algorithm per preset), procedural grain/texture tiles, and `EraserPreview` (renders the dropdown thumbnails with the *real* engine, so thumbnails always match behaviour).
- `ui/EraserDropdownPanel.kt` — the dropdown: preset thumbnails, Size / Opacity / Hardness / Texture sliders and the shape picker. Only the controls that affect the selected preset are shown.

### Modified files
- `MemeCanvasView.kt` — owns `EraserSettings`; stroke begin/append/commit dispatch to `EraserStroker` when the eraser tool is active. Existing APIs (`setEraserOpacity`, `setEraserHardness`, `getEraserOpacity`, `getEraserHardness`) are kept; `setEraserSize`, `getEraserSettings`, `setEraserSettings` were added.
- `MainActivity.kt` — eraser button tap/long-press opens the dropdown; compact preset summary row replaces the old opacity/hardness bar; the shared size slider follows the active tool (brush size and eraser size are now independent).
- `text/TextRenderer.kt` — added `maskScale()` so the eraser brush stays round on captions.

### Behaviour fixes made on the way
- Caption erasing used a single uniform scale for a mask that is stretched non-uniformly over the text box, so strokes came out as thin flat ellipses. The engine now works in view-pixel units with a per-axis mask scale.
- Eraser opacity was applied twice in the live preview but once on commit; it is now applied exactly once at composite time (preview == result).
- The live eraser preview cut through layers *below* the target layer; it is now composited in an offscreen layer.
- Erasing on an empty spot no longer creates a blank paint layer.

### Non-destructive behaviour
Erasing only ever modifies `ImageLayer.bitmap`, `PaintLayer.bitmap` or `CaptionItem.eraserMask`. `ImageLayer.originalBitmap` is never written to.
