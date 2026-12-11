# Quantanium UI Design (Native Chromium UI + Quantanium Tools)

**Quantanium** uses **pure native Chromium Android Material 3 UI** compiled directly from Chromium 159 (`engine/`), without a custom floating dock overlay or custom edge-to-edge inset overrides.

## Native Extensions Integration (`0014` + `engine/ui/`)

Quantanium integrates its `.crx` / `.zip` package installer directly inside Chromium's native Extensions surfaces via `QuantaniumHooks` (`engine/api/`) and `QuantaniumUiProvider` + `ExtensionFilePickerFragment` (`engine/ui/`):

- **Extensions Toolbar Menu (`extensions_menu_footer.xml` → `ExtensionsMenuCoordinator`):**
  - Adds a native **Install CRX / ZIP** control row using `@style/ExtensionsMenuControlRow` alongside *Discover more extensions* and *Manage extensions* (visible in both zero-state and active-state).
- **3-Dot App Menu (`AppMenuPropertiesDelegateImpl` → `⋮ → Extensions`):**
  - Adds **Install CRX / ZIP** directly inside Chromium's native Extensions submenu (`ChromeTabbedActivity`).
- **Zero-Permission SAF Picker & Installer:**
  - Selecting **Install CRX / ZIP** opens Android's Storage Access Framework document picker (`Intent.ACTION_OPEN_DOCUMENT` filtered for `.crx` and `.zip`), stages the package in app cache, installs it through Chromium's JNI `ExtensionsImpl` / `extensions_bridge.cc` confirmation dialog, deletes the temporary file immediately afterward, and preserves operation even across `Activity` recreation.

## Native License & Author Attribution (`0015`)

- **Settings → About (`about_chrome_preferences.xml`):** Displays a `LongClickCopySummaryPreference` row showing `Quantanium Browser` / `Created by Tamal Mitra • Licensed under GNU GPL-3.0-only (Section 7 attribution preserved)`.
- **Settings → About → Legal information (`legal_information_preferences.xml`):** Displays the full copyright notice (`Copyright (C) 2026 Tamal Mitra`) and a direct `HyperlinkPreference` link to `https://github.com/Imanagnator/Quantanium`.
- Verified in CI by `engine/tools/license_audit.py`.
