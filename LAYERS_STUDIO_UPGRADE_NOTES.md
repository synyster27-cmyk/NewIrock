# MemeLab Layers Studio Upgrade

Implemented in the existing editor layer stack (not a separate demo):
- Layer labels can be renamed for image, drawing, and text layers.
- Layer lock/unlock state is stored on the actual CanvasElement and prevents direct canvas selection/manipulation and brush/eraser use on a locked active layer.
- Duplicate selected layers with cloned bitmap/mask data; text/image duplicates receive a small positional offset.
- Reorder layers using the panel's Up/Down actions; this changes the actual canvas element order.
- Existing visibility and opacity controls are retained.
- Layer list shows type, opacity, lock state, and thumbnails; text thumbnails include a text sample.

Not included in this round: blend modes, multi-select, merge, gesture-based drag reorder, persistent project serialization, and device testing. These require additional architecture work and are not represented as completed.

Build status: no Gradle executable or Gradle wrapper was available in the working environment. Kotlin parsing was checked with a direct `kotlinc` attempt, but full compilation was blocked by missing Android/Compose dependencies.
