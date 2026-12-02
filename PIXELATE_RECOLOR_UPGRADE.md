# Pixelate / Mosaic recoloring upgrade

The Mosaic tool now supports two recoloring workflows after an area has been selected:

- **Edit Blocks:** choose a color, then tap individual mosaic squares to recolor them independently. The Color Opacity slider controls the strength of the recolor. Each square edit is tracked by the Mosaic Undo/Redo controls.
- **Color All:** tint every pixelated block in the selected area together. Choose a color and adjust Color Opacity from natural mosaic to a full solid-color treatment. Color and opacity changes are included in the Mosaic Undo/Redo history.

Brush, Rectangle, and Circle selection modes remain available. Pixel Size and Brush Size remain adjustable. Clear removes the current preview; Apply commits the result as an editable Paint layer, so the main editor's Undo/Redo history can also undo the applied effect.

The color edits are clipped to the original selected mask, and the mosaic preview is not included outside the selected area.
