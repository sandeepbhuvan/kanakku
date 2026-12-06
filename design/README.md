# Design

Source files for Kanakku's look, exported from Claude Design.

- **`system/`: the Kanakku design system.**
  - `tokens.json` holds the colours (light and dark), type, spacing and radii.
  - `README.md` explains how each colour is used.
  - The app's `ui/theme` and `DefaultCategories` palette follow these values.
- **`screens/`: the 1.0 screens** as 390×844 phone artboards.
  - `canvas.json` sets their layout on the canvas, in three rows: everyday use; adding, splitting and settings; credit cards and EMIs.
  - Each `.dc.html` file is a Claude Design artboard. It loads `support.js` from the Claude Design runtime, so it won't render fully when opened on its own.

The app is the source of truth when the two differ. Travel, for example, is part of Transport since 1.0.1.
