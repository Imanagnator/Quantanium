# Changelog

All notable changes to **Quantanium** are documented in this file.
Versioning follows [Semantic Versioning](https://semver.org/) and is sourced from `version.properties`.

## [1.1.0-dev] - 2026-12-06

### Added
- Complete **Quantanium Chromium Engine (`engine/`)** build system pinned to verified Android Stable `159.0.8154.58`.
- **7 verified Chromium patches** enabling desktop Chrome Web Store / Opera / Edge extension installation, unpacked `.zip` / folder extension loading on phones, phone extension toolbar & popup display, foreground-priority extension workers, phone DevTools, and Google-telemetry-free privacy defaults.
- Clean **API (`engine/api/`)** and **JNI Bridge (`engine/bridge/`)** layer decoupling Chromium from the upcoming Opera Mobile-style Material 3 UI.
- **24-stage Checkpointed CI (`chromium-build.yml` + `.github/actions/chromium-stage`)** featuring alternating dual-slot artifacts, POSIX-mtime `zstd` packing (with optional AES-256-CTR encryption), dynamic time-reserve calculation, and a root disk watchdog.
- **Automated Chromium Upstream Watch (`chromium-upstream-watch.yml`)** with ~5-second Gitiles patch compatibility checking (`engine/tools/check_patches.py`) and automatic upgrade PRs, plus **Auto-Resume (`chromium-auto-resume.yml`)** and SLSA Draft Release **Publishing (`chromium-publish.yml`)**.
- Dual-mode Chromium engine GN configs (`args.gn` + `args.debug.gn`) supporting both Release (permanent upload keystore) and Debug APKs.

## [1.0.0] - 2026-12-06

### Added
- Initial Quantanium Android (Kotlin + Jetpack Compose Material 3) foundation with custom adaptive quantum-shield launcher icon and bundled Space Grotesk / Inter / JetBrains Mono typography.
- Centralized version control via `version.properties` (`VERSION_CODE=1`, `VERSION_NAME=1.0.0`).
- Dual-APK GitHub Actions CI workflow (`build.yml`) producing both Debug and consistently signed Release APKs with `SHA256SUMS.txt` and automated GitHub Releases on version tags.
- Automated verification workflow (`checks.yml`) running unit tests and Android Lint.
- Comprehensive technical analysis of `aerium-browser-core` (`docs/AERIUM_CORE_ANALYSIS.md`) and step-by-step first-time keystore setup guide (`docs/KEYSTORE_SETUP.md`).
- Secret project memory & feature-lock vault on the `project-memory` branch to preserve continuity across versions.
