# Quantanium Feature Lock Registry (v1.0.0)

Every implemented feature from minor to major is locked below so no future change downgrades the app:

## 1. App Identity, Branding & Adaptive Icon
- App Name: `Quantanium` (`strings.xml`, `metadata.json`, `settings.gradle.kts`)
- Unique Application ID: `com.aistudio.quantanium.qxtrmv`
- Custom full-bleed adaptive launcher icon (`ic_quantanium_mark_1796564823391.jpg`, `#0B1023` background, 66dp foreground safe zone, all 5 mipmap PNG densities square + round, `.webp` templates removed).

## 2. Design System & Typography
- Cosmic Obsidian & Quantum Cyan Material 3 theme (`Color.kt`, `Theme.kt`)
- Locally bundled Google Fonts (`Space Grotesk`, `Inter`, `JetBrains Mono` in `res/font/` via `Type.kt`)
- Edge-to-edge (`enableEdgeToEdge()`), adaptive `NavigationBar` (compact) / `NavigationRail` (expanded >= 680dp), `BackHandler`, 48dp minimum touch targets, `testTag`s, and `contentDescription`s.

## 3. In-App Architecture & Build Readiness Screens
- **Architecture Tab (`ArchitectureOverviewScreen`)**:
  - Hero header showing Quantanium emblem, tagline, and live `BuildConfig.VERSION_NAME` / `VERSION_CODE`.
  - Filter chips (`All`, `CI / Builds`, `Engine`, `Privacy`) filtering 6 expandable `ArchitectureInsight` cards distilled from `aerium-browser-core`.
- **Build & Keys Tab (`BuildAndSigningScreen`)**:
  - Live `BuildConfig` readout (`VERSION_NAME`, `VERSION_CODE`, `APPLICATION_ID`, `BUILD_TYPE`, Maintainer, License).
  - Persistent keystore & project memory notices.

## 4. Repository, Docs & CI/CD
- Docs: `README.md`, `LICENSE` (GPLv3), `NOTICE`, `SECURITY.md`, `CONTRIBUTING.md`, `CODE_OF_CONDUCT.md`, `CHANGELOG.md`, `docs/KEYSTORE_SETUP.md`, `docs/AERIUM_CORE_ANALYSIS.md`.
- Templates: `.github/ISSUE_TEMPLATE/{bug_report.yml,feature_request.yml,config.yml}`, `.github/PULL_REQUEST_TEMPLATE.md`.
- Workflows: `.github/workflows/build.yml` (Debug + signed Release APKs + GitHub Releases on `v*` tags), `.github/workflows/checks.yml` (unit tests + Android Lint).
- Version Control: `version.properties` (`VERSION_CODE=1`, `VERSION_NAME=1.0.0`).
