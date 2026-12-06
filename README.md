# Quantanium

[![Build APKs](https://github.com/Imanagnator/Quantanium/actions/workflows/build.yml/badge.svg)](https://github.com/Imanagnator/Quantanium/actions/workflows/build.yml)
[![CI Checks](https://github.com/Imanagnator/Quantanium/actions/workflows/checks.yml/badge.svg)](https://github.com/Imanagnator/Quantanium/actions/workflows/checks.yml)
[![Chromium Upstream Watch](https://github.com/Imanagnator/Quantanium/actions/workflows/chromium-upstream-watch.yml/badge.svg)](https://github.com/Imanagnator/Quantanium/actions/workflows/chromium-upstream-watch.yml)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

**Quantanium** is a privacy-first Android browser and engineering project maintained by **Tamal Mitra**. It combines:
1. A decoupled **Chromium Engine (`engine/`)** with full desktop Chrome extension support on Android phones, phone DevTools, strict Google/telemetry stripping, and a clean Java/JNI **API + Bridge** layer ready for an Opera Mobile-style Material Design 3 UI.
2. A **Jetpack Compose Material 3 companion & UI workspace (`app/`)** with automated Debug/Release signing, semantic versioning, and build checks.

---

## Key Capabilities

- **Full Desktop Chrome Extensions on Phones**: Enables `is_desktop_android = true`, installs CRX extensions from the Chrome Web Store / Opera Add-ons / Microsoft Edge Add-ons, loads unpacked `.zip` / directories from phone storage, shows extension toolbar/popups on narrow phone screens, and keeps extension background workers alive on Android.
- **24-Stage Checkpointed Chromium CI (`chromium-build.yml`)**: Compiles Chromium inside GitHub Actions using alternating two-slot POSIX-mtime-preserving `zstd` checkpoints (`checkpoint-slot.sh`, `pack-checkpoint.sh`), dynamic reserve budgeting, a background disk/RAM watchdog, graceful Siso `SIGINT` flush handling, and optional `QUANTANIUM_CHECKPOINT_KEY` AES-256-CTR encryption.
- **Auto-Upgrade From Upstream Chromium (`chromium-upstream-watch.yml`)**: Checks Chromium Android Stable daily via `chromiumdash.appspot.com`, tests all Quantanium patches against the new upstream tag in ~5 seconds using Gitiles (`engine/tools/check_patches.py`), and automatically opens an upgrade Pull Request updating `engine/chromium.pin` (and optionally triggers a fresh build if repository variable `AUTO_UPGRADE_BUILD=true`).
- **Auto-Resume & Provenance Publishing**: Automatically recovers from runner timeouts (`chromium-auto-resume.yml`) while halting on deterministic compile errors, and publishes verified Draft Releases with SLSA build provenance (`chromium-publish.yml`).
- **Persistent Keystore Signing**: Uses a single permanent upload key via GitHub Actions Secrets (`UPLOAD_KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`) across both the Android shell (`app/`) and Release Chromium Engine (`engine/`) builds.

---

## Project Structure

```text
Quantanium/
├── app/                         # Android Kotlin + Jetpack Compose Material 3 shell
├── engine/
│   ├── api/                     # UI-facing interfaces (QuantaniumCore, Tabs, Extensions, Nav)
│   ├── bridge/                  # Java + JNI bridge wired into Chromium C++ extensions stack
│   ├── defaults/                # Feature & pref overrides (privacy defaults, phone DevTools)
│   ├── patches/                 # 7 verified Chromium 159.0.8154.58 patches
│   ├── tools/                   # check_patches.py (Gitiles) & google_scan.py telemetry auditor
│   ├── args.gn / args.debug.gn  # GN configs (Release package & Debug package)
│   ├── chromium.pin             # Pinned Chromium Android Stable version tag
│   ├── build.sh                 # Checkpointed Chromium checkout, patch, siso, & sign script
│   └── refresh.py / apply.sh    # Pristine upstream snapshots & safe incremental refresh
├── docs/
│   ├── AERIUM_CORE_ANALYSIS.md  # Deep study of chromium build & engine techniques
│   └── KEYSTORE_SETUP.md        # Beginner-friendly first-time keystore setup guide
└── .github/
    ├── actions/chromium-stage/  # Reusable 24-stage composite Chromium build step
    ├── scripts/                 # checkpoint-slot.sh & pack-checkpoint.sh
    └── workflows/               # App + Chromium Engine CI, auto-resume, upstream watch, publish
```

---

## First-Time Setup (For Maintainers)

1. **Signing Secrets (Required for Release APKs):** Follow **[docs/KEYSTORE_SETUP.md](docs/KEYSTORE_SETUP.md)** to generate **one permanent upload keystore** and add `UPLOAD_KEYSTORE_BASE64`, `STORE_PASSWORD`, and `KEY_PASSWORD` in GitHub **Settings → Secrets and variables → Actions**.
2. **Optional Engine Variables/Secrets:**
   - Secret `DEBUG_KEYSTORE_BASE64`: share one consistent debug signing key across GitHub & local machines.
   - Secret `QUANTANIUM_CHECKPOINT_KEY`: passphrase to AES-256 encrypt intermediate Chromium build checkpoints.
   - Variable `AUTO_UPGRADE_BUILD=true`: automatically start a Release ARM64 Chromium build whenever daily upstream watch finds a clean new Chromium Stable release.
3. **Run Chromium Engine Build:** Open the **Actions** tab → **Chromium Engine Build** → **Run workflow** (choose `release` or `debug`, `arm64` or `x64`, `apk` or `bundle`).

---

## License

Quantanium is free software licensed under the **GNU General Public License v3.0 (GPL-3.0)**. See [LICENSE](LICENSE) and [NOTICE](NOTICE) for details.
