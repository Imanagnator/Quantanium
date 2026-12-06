# Quantanium

[![Build APKs](https://github.com/Imanagnator/Quantanium/actions/workflows/build.yml/badge.svg)](https://github.com/Imanagnator/Quantanium/actions/workflows/build.yml)
[![CI Checks](https://github.com/Imanagnator/Quantanium/actions/workflows/checks.yml/badge.svg)](https://github.com/Imanagnator/Quantanium/actions/workflows/checks.yml)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

**Quantanium** is a privacy-first Android application and browser-engineering foundation maintained by **Tamal Mitra**. It combines a Jetpack Compose Material 3 Android shell with production CI/CD automation, deterministic APK signing, semantic version control, and documented Chromium build & hardening architecture inspired by `aerium-browser-core`.

---

## Key Capabilities

- **Dual APK CI Pipeline**: Every build produces both a **Debug APK** (`assembleDebug`) and a consistently signed **Release APK** (`assembleRelease`), complete with `SHA256SUMS.txt` checksums.
- **Persistent Keystore Signing**: Uses a single permanent upload key via GitHub Actions Secrets (`UPLOAD_KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`) so updates always install cleanly without signature mismatches.
- **Centralized Version Control**: App `versionCode` and `versionName` are managed in [`version.properties`](version.properties) and reflected in [`CHANGELOG.md`](CHANGELOG.md).
- **Aerium Core Architecture Knowledge Base**: Built-in and documented breakdown of `aerium-browser-core` engineering patterns (24-stage Siso checkpointed builds, POSIX mtime preservation, disk/ThinLTO watchdogs, API/Bridge separation, phone DevTools, desktop extensions, and zero-Google privacy defaults).

---

## Project Structure

```text
Quantanium/
├── app/                         # Android Kotlin + Jetpack Compose application
├── docs/
│   ├── AERIUM_CORE_ANALYSIS.md  # Deep study of aerium-browser-core build & engine tricks
│   └── KEYSTORE_SETUP.md        # Beginner-friendly first-time keystore setup guide
├── .github/
│   ├── ISSUE_TEMPLATE/          # Bug report and feature request forms
│   ├── PULL_REQUEST_TEMPLATE.md # Pull request checklist
│   └── workflows/
│       ├── build.yml            # Builds Debug & Release APKs + GitHub Releases
│       └── checks.yml           # Runs unit tests and Android Lint checks
├── version.properties           # Single source of truth for VERSION_CODE & VERSION_NAME
├── CHANGELOG.md                 # Release history
├── CONTRIBUTING.md              # Contribution and versioning workflow
├── CODE_OF_CONDUCT.md           # Community standards
├── SECURITY.md                  # Vulnerability reporting & APK verification
├── NOTICE                       # Copyright & attribution notice
└── LICENSE                      # GNU General Public License v3.0
```

---

## First-Time Setup (For Maintainers)

If you are setting up **Quantanium** on GitHub for the first time:

1. Follow **[docs/KEYSTORE_SETUP.md](docs/KEYSTORE_SETUP.md)** to generate your **one permanent upload keystore** and add the 3 secrets to GitHub (**Settings → Secrets and variables → Actions**).
2. Open the **Actions** tab in GitHub and run **Build APKs** (or push to `main`).
3. Download your **Debug APK** and **Release APK** from the workflow run's **Artifacts** section, or publish a version tag like `v1.0.0` to create a GitHub Release automatically.

---

## Versioning Rules

Versions are controlled centrally in `version.properties`:

```properties
VERSION_CODE=1
VERSION_NAME=1.0.0
```

- Increment `VERSION_CODE` by `1` for every release.
- Follow Semantic Versioning (`MAJOR.MINOR.PATCH`) for `VERSION_NAME`.
- Document every change under [`CHANGELOG.md`](CHANGELOG.md) before tagging `vX.Y.Z`.

---

## License

Quantanium is free software licensed under the **GNU General Public License v3.0 (GPL-3.0)**. See [LICENSE](LICENSE) and [NOTICE](NOTICE) for details.
