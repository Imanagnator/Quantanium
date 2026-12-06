# Changelog

All notable changes to **Quantanium** are documented in this file.
Versioning follows [Semantic Versioning](https://semver.org/) and is sourced from `version.properties`.

## [1.0.0] - 2026-12-06

### Added
- Initial Quantanium Android (Kotlin + Jetpack Compose Material 3) foundation with custom adaptive quantum-shield launcher icon and bundled Space Grotesk / Inter / JetBrains Mono typography.
- Centralized version control via `version.properties` (`VERSION_CODE=1`, `VERSION_NAME=1.0.0`).
- Dual-APK GitHub Actions CI workflow (`build.yml`) producing both Debug and consistently signed Release APKs with `SHA256SUMS.txt` and automated GitHub Releases on version tags.
- Automated verification workflow (`checks.yml`) running unit tests and Android Lint.
- Comprehensive technical analysis of `aerium-browser-core` (`docs/AERIUM_CORE_ANALYSIS.md`) and step-by-step first-time keystore setup guide (`docs/KEYSTORE_SETUP.md`).
- Secret project memory & feature-lock vault on the `project-memory` branch to preserve continuity across versions.
