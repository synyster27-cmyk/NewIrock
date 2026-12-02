# MemeLab bundled typography picker

The new popup picker uses genuine font files bundled in `app/src/main/assets/fonts/` and copies them to app-private storage on first use. The selected file path remains in the existing `CaptionItem.fontFamily` field, so the existing Canvas renderer loads the same font file when rendering, exporting, editing, or resizing text layers.

Bundled typefaces in this offline implementation: Cabin, Comic Neue, GFS Didot, FreeSans, FreeSerif, FreeMono, Amiri, and Cantarell.

**Important limitation:** The environment could not resolve external hosts, and the project ZIP contained no font assets. Therefore the requested exact files for Impact, Anton, Bebas Neue, Oswald, Montserrat, Poppins, Roboto, Playfair Display, Permanent Marker, and Bangers could not be obtained or included. This implementation does not falsely rename other typefaces to those names; it uses the actual bundled font file names instead. Replace/add those exact font files when network access is available.

The font files were copied from the build environment's installed font packages. Their original license files were not available alongside those files in this environment; please review and include the appropriate upstream license notices before distributing the app.
