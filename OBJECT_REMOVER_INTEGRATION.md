# Object Remover integration

Object Remover is integrated into the existing i-RŐck☆ editor toolbar immediately beside Crop. It operates over the same canvas area as Crop (no separate activity or project), using the current flattened canvas preview.

## Interaction
- Tap **Remove** beside Crop to enter the in-place removal mode.
- Brush over unwanted areas with a soft white cloudy preview.
- Use two fingers to pan and pinch-zoom; one finger paints the mask.
- Adjust brush size with the custom 2dp hairline slider and 14dp thumb. A live diameter ring appears while adjusting.
- Undo, Redo, and Reset affect the current mask.
- **Apply** runs local OpenCV Telea inpainting and leaves the cleaned preview active so another area can be brushed.
- Hold **Before** to compare with the original canvas preview.
- **Done** commits the cleaned composition back into the editor as an editable image layer. The top-left X cancels the mode.

## Engine
- Dependency: `org.opencv:opencv:4.9.0`
- Startup: `OpenCVLoader.initLocal()`
- Mask: full-size ARGB bitmap, black background and white brush strokes; dilated by a 5x5 elliptical kernel before inpainting.
- Engine: `Photo.inpaint(..., 5.0, Photo.INPAINT_TELEA)` on a background executor.
- Alpha is retained from the source image.
- No `INTERNET` permission was added. Processing is on-device and offline at runtime.

The project uses the existing View-based i-RŐck☆ editor architecture; the separate Compose proof-of-concept app was not merged as a second application.
