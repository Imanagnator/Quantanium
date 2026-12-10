# Quantanium UI Design (Opera-Inspired, Chromium Native)

**Quantanium** compiles its Opera-inspired Material Design 3 mobile UI directly inside **Chromium (`engine/ui/`, GN target `//quantanium/ui:ui_java`)** — there is **no separate WebView shell APK**.

## Floating Bottom Dock (`QuantaniumUiProvider`)

Docked edge-to-edge above system navigation bars via `WindowInsetsCompat.Type.systemBars()`:

- **Back (`←`) & Forward (`→`)** — `48dp` touch targets wired directly to Chromium `NavigationApi`.
- **Search / Speed Dial Pill (`Q Search / Dial`)** — opens `QuickJumpDialog` with:
  - Smart URL/Search input with **Clipboard `Paste & Go`** chip and one-tap **Search Engine switcher** (`DuckDuckGo`, `Google`, `Brave`, `Startpage`, `Bing`, `Wikipedia`, `GitHub`).
  - Quick navigation chips (`Go`, `Reload`, `+ Tab`, `+ Private`, `☆ Save` bookmark).
  - Customizable **Speed Dial** grid (add custom tiles, long-press to remove, restore defaults) persisted locally in `SharedPreferences`.
- **Tabs Counter (`1`)** — live tab count via `TabModelObserver`, opening `TabSwitcherDialog` with:
  - Segmented filter pills: **All**, **Regular**, **Private**.
  - `+ New Tab` and `+ Private` actions, active highlight border, and per-tab close button.
- **Desktop Extensions (`Ext`)** — opens `ExtensionsSheetDialog` with:
  - One-tap access to **Chrome Web Store**, **Opera Add-ons**, and **Microsoft Edge Add-ons**.
  - `+ Install CRX / ZIP` via zero-permission Android SAF picker (`ExtensionFilePickerFragment`).
  - Live enable/disable toggle, pin/unpin, incognito permission, extension options, and one-tap popup launcher.
- **Quantanium Hub (`☰`)** — opens `BrowserMenuDialog` with:
  - Current page security badge (`HTTPS Verified` / `HTTP (Unencrypted)`), one-tap Bookmark toggle, Android `Share Page`, `+ Private Tab`, and quick links to **Bookmarks** (`BookmarksDialog` with Netscape HTML export via SAF), **History** (`chrome://history`), **Downloads** (`chrome://downloads`), and **Chrome Settings** (`chrome://settings`).
  - Live appearance theme switcher: **Dark**, **AMOLED**, and **Light** (repaints dock and sheets immediately).
  - Default search engine selector.

## License & Attribution

All UI source files in `engine/ui/` carry `Copyright (C) 2026 Tamal Mitra` and `SPDX-License-Identifier: GPL-3.0-only`, and render visible in-app author attribution (`Quantanium • © 2026 Tamal Mitra • GPL-3.0-only`) enforced by `engine/tools/license_audit.py`.
