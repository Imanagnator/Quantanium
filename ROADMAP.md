# Quantanium Roadmap

- **Phase 1 — Foundation, Docs, CI/CD & Memory Vault (COMPLETED - v1.0.0)**
  - Project identity, custom adaptive icon, M3 dark theme, bundled typography.
  - Full GitHub repo scaffolding, GPLv3 + NOTICE, contributor/security docs, keystore guide.
  - App GitHub Actions workflows for Debug + signed Release APKs + Unit/Lint checks.

- **Phase 2 — Chromium Engine, Desktop Extensions & Auto-Upgrade CI (COMPLETED)**
  - Pinned Chromium Android Stable `159.0.8154.58` with verified 7-patch stack (`engine/patches/`).
  - Full desktop Chrome extensions on Android phones (`is_desktop_android = true`, store installs, unpacked ZIP/folder loading, phone toolbar/popups, foreground worker priority, phone DevTools).
  - Decoupled Java API (`engine/api/`) + C++/JNI Bridge (`engine/bridge/`).
  - 24-stage Siso checkpointed CI (`chromium-build.yml`), auto-resume, daily upstream auto-upgrade PR watch (`chromium-upstream-watch.yml`), and provenance release publisher (`chromium-publish.yml`).

- **Phase 3 — Opera Mobile-Style Material Design 3 Browser UI (NEXT)**
  - Implement `UiProvider` inside a dedicated UI module plugged into `quantanium_ui_java` on top of `engine/api/`.
  - Bottom action bar (Back/Forward, AI/Quick Menu, Tab Switcher pill with live count, Speed Dial home, Bottom Omnibox), visual grid Tab Switcher, Extension Drawer & Extension Popup sheets, Downloads, Bookmarks, History, and Quantanium Settings.

- **Phase 4 — First Full Chromium Engine Build & Release**
  - Configure permanent upload keystore secrets (`UPLOAD_KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`), optionally enable `AUTO_UPGRADE_BUILD=true`, trigger **Chromium Engine Build**, and publish the first signed ARM64 APK release.
