# Changelog

All notable changes to **Quantanium** are documented in this file.
Versioning follows [Semantic Versioning](https://semver.org/) and is sourced from `version.properties`.

## [1.1.0-dev] - 2026-12-06

### Added
- **Opera Mobile-Style Material 3 UI (`engine/ui/`)** compiled directly into Chromium (`quantanium_ui_java = "//quantanium/ui:ui_java"`), adding a floating bottom dock capsule (`Back`, `Forward`, `Search / Speed Dial`, live `Tabs` badge switcher, and `Desktop Extensions` drawer with zero-permission `.crx`/`.zip` SAF installer).
- **Real Tab & Navigation Bridge (`engine/bridge/CoreImpl.java`)** wired to Chromium `ChromeActivity`, `TabModelSelector`, `TabModelObserver`, `Tab`, `TabModelUtils`, `TabClosureParams`, and `LoadUrlParams` (zero stubs).
- **Patch `0008-Attach-Quantanium-UI-lifecycle.patch`** attaching `QuantaniumUiProvider` in `ChromeApplicationImpl.onCreate()` and `ChromeTabbedActivity.onStartWithNative()`.
- Complete **Quantanium Chromium Engine (`engine/`)** build system pinned to verified Android Stable `159.0.8154.58`, with retry-hardened `engine/tools/check_patches.py`, 24-stage Siso checkpointed CI (`chromium-build.yml`), `engine-verify.yml`, `chromium-auto-resume.yml`, `chromium-upstream-watch.yml`, and `chromium-publish.yml`.

### Removed
- Removed the misleading dummy Kotlin showcase screens (`ArchitectureInsights.kt`) and the Gradle `Build APKs` (`build.yml`) / `checks.yml` CI workflows that were building the non-browser placeholder APK on push.

## [1.0.0] - 2026-12-06

### Added
- Initial repository setup, custom adaptive quantum-shield launcher icon, bundled typography, keystore guide (`docs/KEYSTORE_SETUP.md`), `docs/AERIUM_CORE_ANALYSIS.md`, and `project-memory` branch.
