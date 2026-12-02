# Pro Studio UI Redesign

Layout: header (wordmark · undo · redo · Export) → obsidian stage (photo is the hero) → dock
(contextual size strip + labelled tool row). Color, Brush Studio, Layers and Eraser presets are
floating 24dp-radius cards with hairline borders; Shapes, Crop and Rename are slide-up sheets.

## New files
- `ui/Studio.kt` – design system for View screens (tokens, surfaces, tool buttons, swatches, precision
  SliderRow with `tnum` readouts, chips, sheets, toast).
- `ui/StudioCompose.kt` – same tokens + StudioSlider / swatch / icon button for Text Studio.
- `ui/StrokePreviewView.kt` – live stroke sample in Brush Studio.
- 31 stroke-style vector icons (1.75dp, round caps/joins), `anim/studio_sheet_*`, `StudioSheetAnimation`.

## Behaviour notes
- Drawing/brush/text/font/layer/export logic is untouched; only UI construction changed.
- Size strip shows for Brush and Eraser only. Brush Studio's Size slider is now synced with it.
- Layer actions (lock, rename, duplicate, up/down) appear on the active layer only.
- Shapes sheet settings persist, so the "Full color picker" round-trip no longer loses them.
- Color swatches: #FFFFFF #18181B #F43F5E #FB923C #FBBF24 #10B981 #38BDF8 #818CF8 #F472B6. Text Studio presets no longer contain neon primaries.
- Fixed pre-existing compile blockers: forward references to `shapeColor`/`updateColorChips` in the
  Shapes dialog, missing `verticalScroll` import in TextTool, invisible selected eraser-shape glyph.
- Not built here (no Android SDK). Run Gradle Sync/Build in Android Studio.

## Layers: merge (Picsart-style)
- `MemeCanvasView.mergeLayers(indices)` / `mergeLayerDown(index)`: flatten visible, unlocked layers
  (photos, drawings, shapes, text) into one raster layer at the top-most chosen position. One undo step.
- Layers panel: Merge button enters multi-select (round checkboxes, "All" chip, "Merge n layers" pill).
- Active layer shows two rows of actions: lock, rename, duplicate, delete / up, down, merge down, select-to-merge.
- Delete moved from the header into the active layer's actions; panel widened to 252dp.

## Transparent canvas
- The canvas no longer has an implicit white fill. The editor shows a checkerboard (preview only);
  Export saves a PNG with real transparency, and Crop keeps transparency too.
- Backgrounds are layers: Shapes sheet -> "Fill canvas background" adds a full-canvas color layer at the bottom
  (hide, recolor, delete or merge it like any layer).
- Eyedropper samples over white so empty canvas does not read as black.

## Zoom & pan
- Floating pill (top-left of canvas): Hand · − · zoom % (tap = fit) · +. Range 100%–600%.
- Hand tool: one finger pans, pinch zooms (editing paused). Brush/Eraser/Eyedropper: two-finger pinch/pan always zooms.
- Move tool: pinch still scales/rotates the selected photo or text (unchanged); use Hand or the pill to zoom the view.
- Touches are mapped through the inverse view matrix, so all tools work at any zoom. Exports are unaffected.

## Eraser cursor
- While erasing, a thin white ring (with a faint dark underline for light artwork) follows your finger and
  matches the eraser size exactly; it stays crisp at any zoom. Hidden for the Shape eraser (you drag its size).
