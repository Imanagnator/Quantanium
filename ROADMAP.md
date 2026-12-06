# Quantanium Roadmap

- **Phase 1 — Clean Slate & Chromium Engine Core (COMPLETED)**
  - Deleted misleading showcase app UI and dummy Gradle APK CI (`build.yml`, `checks.yml`).
  - Wired real Chromium `TabsBridge`, `NavigationBridge`, `ExtensionsImpl`, and `extensions_bridge.cc` (zero stubs).
  - Implemented Opera Mobile-style Material 3 bottom dock, Speed Dial/Quick Address dialog, Tab Switcher, and Desktop Extensions drawer inside `engine/ui/` + `0008-Attach-Quantanium-UI-lifecycle.patch`.

- **Phase 2 — Compile & Test First Real Chromium Browser APK on GitHub Actions (NEXT)**
  - Run **Actions → Chromium Engine Build** (`mode=debug` immediately without secrets, or `mode=release` after setting `UPLOAD_KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`).
  - Test compiled Chromium APK on device: Chrome Web Store / Opera Add-ons / Edge Add-ons install, `.zip` unpacked extension load, extension popups, DevTools, and bottom Opera dock UI.

- **Phase 3 — Deeper Opera UI Polish Inside Chromium (FUTURE)**
  - Optionally hide/collapse Chromium top toolbar into full bottom-only Opera layout, add visual thumbnail cards to Tab Switcher, and add in-page find & download sheet directly in `engine/ui/`.
