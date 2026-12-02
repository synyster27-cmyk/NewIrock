# Shapes tool upgrade

- Added a Shapes toolbar button beside Crop.
- Added a dark, scrollable shape picker with 20 presets: Line, Arrow, Square, Rounded, Circle, Triangle, Diamond, Star, Pentagon, Hexagon, Burst, Lightning, Heart, Flower, Cloud, Speech, Chevron, Ring, Cross, Plus.
- Shape dialog includes Scale, Opacity, Fill/Stroke mode, curated color swatches, and HEX entry.
- Applying a shape adds it as a transparent image layer; it can be selected, moved, rotated, and resized using the existing image-layer transform gestures and layer controls. Undo restores the previous state.
- Shapes are rasterized when added, so their individual geometry is not editable after insertion (but the image-layer transform remains editable).
- Android Gradle build/device test not run in this environment.

## Object selection corner controls
- Image-based objects (photos and rasterized shapes) now show three distinct selection controls: delete at top-left, rotate at top-right, and proportional resize at bottom-right.
- The controls have larger touch targets for phone use and follow the object's rotation.
- Dragging the object body still moves it; dragging rotate/resize controls applies the corresponding transform.
- The controls are selection guides only and are excluded from exported artwork.

## Movable Shape Eraser preview
- Shape Eraser now opens as a non-destructive preview centered on the canvas.
- The thin rectangular preview frame can be dragged to reposition; the top-right handle rotates it and the bottom-right handle resizes it proportionally.
- The top-left X cancels the preview. Apply and Cancel controls are shown in the Eraser settings strip.
- Apply renders the selected eraser geometry into a temporary mask for the active/underlying unlocked layer, then commits it through the existing undoable eraser pipeline. Preview guides/handles are not part of exported artwork.
- Build/device testing not run in this environment.

## Shape Studio UI refresh (2026-12-02)
- Reworked the shape sheet into a live Shape Studio layout with a large rendered preview.
- Added a horizontally browsable Shapes drawer with clear selected-state styling.
- Added a Color drawer with a prominent live color chip, HEX entry, palette swatches, and full color picker entry point.
- Shape preview refreshes immediately when shape, palette color, Fill/Stroke mode, opacity, stroke width, or scale changes.
- Kept existing Add Shape / Save Changes behavior, shape eraser configuration, and Fill canvas background action.
- Android Gradle build not run: Gradle executable is unavailable in this environment.
