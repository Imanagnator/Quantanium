# Quantanium — Secret Project Memory Vault

**Maintainer:** Tamal Mitra (`t.9883693046@gmail.com`)
**Primary Repo:** `https://github.com/Imanagnator/Quantanium`
**Android App Application ID:** `com.aistudio.quantanium.qxtrmv` *(immutable after initial setup)*
**Chromium Engine Release Package:** `com.quantanium.browser` (`com.quantanium.browser.debug` for debug)
**Pinned Chromium Tag:** `159.0.8154.58` (`engine/chromium.pin`)
**Kotlin/Android Namespace:** `com.example`
**Current App Version:** `1.0.0` (`VERSION_CODE=1` in `version.properties`)
**License:** GNU GPLv3 (`LICENSE`, `NOTICE`)

## Non-Negotiable Continuity Rules
1. **No Feature Downgrades:** Every capability listed in `FEATURE_LOCK.json` and `FEATURE_LOCK.md` MUST remain present or be upgraded in all future versions.
2. **Consistent Signing Key:** NEVER use random keys for release APKs. Both `app/` and Release Chromium Engine (`engine/`) require `UPLOAD_KEYSTORE_BASE64`, `STORE_PASSWORD`, and `KEY_PASSWORD` (`alias: upload`). Debug builds use `DEBUG_KEYSTORE_BASE64` or standard debug keystore.
3. **Dual APK Support:** App CI (`build.yml`) builds both Debug and Release APKs; Chromium Engine CI (`chromium-build.yml`) supports both `release` and `debug` modes across `arm64` and `x64`.
4. **Desktop Chrome Extensions + Decoupled Opera Mobile M3 UI:** All 7 Chromium patches (desktop extensions on Android, CWS/Opera/Edge store installs, unpacked storage load, phone toolbar/popups, foreground extension priority, phone DevTools, Google/telemetry stripping) plus `engine/api/` + `engine/bridge/` must be preserved and built upon.
5. **Version Control Discipline:** Bump `VERSION_CODE` and `VERSION_NAME` in `version.properties` and update `CHANGELOG.md` before every app release tag `vX.Y.Z`.
6. **Secret Hygiene:** NEVER commit `.jks`, `.keystore`, `.env`, PATs, or `public/assets/aistudio/` into any branch.
7. **Git Push Cooldown:** Wait 20–30 seconds between consecutive `git push` commands.
8. **No Long Build Polling:** Do not run multi-hour wait loops polling Chromium CI runs; setup/trigger cleanly and hand control back to the maintainer.
