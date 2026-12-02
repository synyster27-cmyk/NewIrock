# Crop Canvas Overlay Upgrade

- Replaced the small crop bottom-sheet preview with a crop mode displayed directly over the full editor canvas.
- Added an X button to cancel crop mode, a rotate button to rotate the artwork clockwise in 90-degree steps, aspect-ratio presets, and Apply Crop.
- Added larger, independently draggable crop handles at all four corners; dragging inside the crop area moves the frame.
- Crop controls are editor UI only and are not included in exported artwork.
- Applying the crop remains undoable through the editor history.

The Android build should be verified with the repository's GitHub Actions workflow; a local Gradle build was not available in this environment.
