# Quantanium — Secret Project Memory Vault

**Maintainer:** Tamal Mitra (`t.9883693046@gmail.com`)
**Primary Repo:** `https://github.com/Imanagnator/Quantanium`
**Chromium Engine Release Package:** `com.quantanium.browser` (`com.quantanium.browser.debug` for debug)
**Pinned Chromium Tag:** `159.0.8154.58` (`engine/chromium.pin`)
**AI Studio Gradle Host App ID:** `com.aistudio.quantanium.qxtrmv` *(minimal container shell only — NEVER packaged or released on GitHub)*
**License:** GNU GPLv3 (`LICENSE`, `NOTICE`)

## Non-Negotiable Continuity Rules
1. **Never Ship Dummy Wrapper APKs on GitHub:** `.github/workflows/build.yml` and `checks.yml` were deleted permanently. GitHub CI only verifies and builds the real Chromium-based **Quantanium Browser** (`engine/`).
2. **Consistent Signing Key:** NEVER use random keys for release APKs. Release Chromium Engine builds require `UPLOAD_KEYSTORE_BASE64`, `STORE_PASSWORD`, and `KEY_PASSWORD` (`alias: upload`). Debug builds work without secrets via `DEBUG_KEYSTORE_BASE64` or deterministic standard debug keystore.
3. **Desktop Chrome Extensions + Opera M3 UI:** All 8 Chromium patches (desktop extensions on Android, CWS/Opera/Edge store installs, unpacked storage load, phone toolbar/popups, foreground extension priority, phone DevTools, Google/telemetry stripping, Quantanium UI lifecycle hook) plus `engine/api/`, `engine/bridge/` (zero stubs), and `engine/ui/` must be preserved and built upon.
4. **No Stubs / Real Wiring Only:** Every method in `TabsBridge`, `NavigationBridge`, `ExtensionsImpl`, and `engine/ui/` binds directly to Chromium `TabModelSelector`, `Tab`, `ToolbarManager`, and C++ JNI.
5. **Secret Hygiene:** NEVER commit `.jks`, `.keystore`, `.env`, PATs, or `public/assets/aistudio/` into any branch.
6. **Git Push Cooldown:** Wait 20–30 seconds between consecutive `git push` commands.
7. **No Long Build Polling:** Do not sit in multi-hour wait loops polling Chromium CI runs; trigger cleanly or let maintainer run **Chromium Engine Build** in GitHub Actions.

## Tag-Triggered Versioned Release Convention
- `vX.Y.Z-debug` (e.g., `v1.0.0-debug`): automatically builds Debug `arm64` Chromium APK (`com.quantanium.browser.debug`), names output `Quantanium-vX.Y.Z-b<VERSION_CODE>-Chromium-<pin>-arm64-debug.apk`, and publishes a GitHub Pre-release on that tag.
- `vX.Y.Z` (e.g., `v1.0.0`): requires permanent upload keystore secrets (`UPLOAD_KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`), builds Release `arm64` Chromium APK (`com.quantanium.browser`), verifies `apksigner`, attests SLSA provenance, and publishes the full GitHub Release.
