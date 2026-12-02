# Text Tool – Google Fonts Upgrade

- Added 20 Google Fonts across Modern Sans, Editorial Serif, Handwriting & Script, Bold Display & Retro, and Tech & Monospace.
- Added a category selector and horizontal swipeable font-preview rail. Each tile uses its actual Compose Google Font family for live previews.
- Added the Google Fonts provider certificate arrays and `ui-text-google-fonts` dependency.
- Added native downloadable-font requests through AndroidX `FontsContractCompat` so the canvas renderer can use the selected typeface as well as the Compose preview.
- Google Play services caches downloaded fonts. If a font cannot be fetched (including offline), Compose uses a bundled Cabin fallback and the canvas uses its system typeface fallback.
- Existing local font assets and saved font file paths remain supported under “Classic & Local”.

Google Fonts require a network connection the first time they are fetched. Previously downloaded fonts are cached by the provider; the bundled/system fallback keeps the editor usable offline.
