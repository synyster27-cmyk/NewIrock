# Text Studio Color Picker Redesign

- Replaced the small fixed swatch dropdown for both Fill and Outline with a shared full color picker dialog.
- The dialog provides a saturation/value field, a full hue strip, editable HEX input, preset colors including vivid spectrum and grayscale, current-color preview, Cancel and Apply.
- Fill and Outline remain separate; each popup opens with its own current color and commits only to the selected channel on Apply.
- Picker is styled to the Dark Studio palette with rounded charcoal surfaces and white active accents.
- Existing text fill and outline color state and editor apply callbacks remain unchanged.

Build verification is pending; Gradle is not available in this environment.
