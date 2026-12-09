# Quantanium

[![Chromium Engine Verification](https://github.com/Imanagnator/Quantanium/actions/workflows/engine-verify.yml/badge.svg)](https://github.com/Imanagnator/Quantanium/actions/workflows/engine-verify.yml)
[![Chromium Upstream Watch](https://github.com/Imanagnator/Quantanium/actions/workflows/chromium-upstream-watch.yml/badge.svg)](https://github.com/Imanagnator/Quantanium/actions/workflows/chromium-upstream-watch.yml)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

**Quantanium** is a privacy-first Chromium-for-Android browser maintained by **Tamal Mitra**, built with full desktop Chrome extension support on phones and an Opera Mobile-style Material Design 3 bottom dock UI (`engine/`).

---

## Key Capabilities

- **Full Desktop Chrome Extensions on Phones**: Enables `is_desktop_android = true`, installs CRX extensions from the Chrome Web Store / Opera Add-ons / Microsoft Edge Add-ons, loads `.crx` and unpacked `.zip` / device storage extensions via zero-permission SAF picker, shows extension toolbar/popups on narrow phone screens, keeps extension workers alive, and enables DevTools on phones.
- **Opera Mobile-Style Material 3 UI (`engine/ui/`)**: Compiled directly inside Chromium (`quantanium_ui_java = "//quantanium/ui:ui_java"`), providing a floating bottom navigation dock (`Back`, `Forward`, `Search / Speed Dial`, live `Tabs` counter & switcher sheet, and `Desktop Extensions` drawer) wired to real Chromium `TabModelSelector`, `Tab`, `ToolbarManager`, and JNI extension APIs.
- **24-Stage Checkpointed Chromium CI (`chromium-build.yml`)**: Compiles real Chromium Android (`chrome_public_apk` / `chrome_public_bundle`) on GitHub Actions using alternating two-slot POSIX-mtime-preserving `zstd` checkpoints (`checkpoint-slot.sh`, `pack-checkpoint.sh`), dynamic reserve budgeting, a background disk/RAM watchdog, graceful Siso `SIGINT` flush handling, and optional `QUANTANIUM_CHECKPOINT_KEY` AES-256-CTR encryption.
- **Auto-Upgrade From Upstream Chromium (`chromium-upstream-watch.yml`)**: Checks Chromium Android Stable daily via `chromiumdash.appspot.com`, tests all Quantanium patches against the new upstream tag in seconds using Gitiles (`engine/tools/check_patches.py`), opens an upgrade Pull Request bumping `engine/chromium.pin` and `version.properties`, and automatically triggers a build on the upgrade branch when all patches apply cleanly.
- **Auto-Resume & Provenance Publishing**: Automatically recovers from transient runner timeouts or failed packaging (`chromium-auto-resume.yml`, with 6h schedule fallback) while halting on deterministic compile errors, and publishes verified GitHub Releases / Pre-releases with SLSA build provenance (`chromium-publish.yml`).

---

## Project Structure

```text
Quantanium/
├── engine/
│   ├── api/                     # UI-facing interfaces (QuantaniumCore, Tabs, Extensions, Nav)
│   ├── bridge/                  # Real Java + JNI bridge wired into Chromium Tabs & Extensions
│   ├── ui/                      # Opera Mobile-style Material 3 bottom dock, Speed Dial, Tabs, Extensions sheets
│   ├── defaults/                # Feature & pref overrides (privacy defaults, phone DevTools)
│   ├── patches/                 # Verified Chromium 159.0.8154.58 patches
│   ├── tools/                   # check_patches.py, google_scan.py & license_audit.py
│   ├── args.gn / args.debug.gn  # GN configs (com.quantanium.browser & .debug)
│   ├── chromium.pin             # Pinned Chromium Android Stable version tag
│   ├── build.sh                 # Checkpointed Chromium checkout, patch, siso, & sign script
│   └── refresh.py / apply.sh    # Pristine upstream snapshots & safe incremental refresh
├── docs/
│   ├── AERIUM_CORE_ANALYSIS.md  # Deep study of chromium build & engine techniques
│   └── KEYSTORE_SETUP.md        # Beginner-friendly first-time keystore setup guide
└── .github/
    ├── actions/chromium-stage/  # Reusable 24-stage composite Chromium build step
    ├── scripts/                 # checkpoint-slot.sh & pack-checkpoint.sh
    └── workflows/               # Chromium Engine build, verify, auto-resume, upstream watch, publish
```

---

## How to Build & Release the Real Browser APK

Compiling full Chromium takes multiple hours across GitHub Actions stages (not seconds like a template Gradle app). Every build produces a versioned APK named `Quantanium-v<version>-b<code>-Chromium-<pin>-<arch>-<mode>.apk` plus `SHA256SUMS.txt` and build provenance:

1. **Tag-Triggered Versioned Releases (Recommended):**
   - Push a tag ending in **`-debug`** (e.g. `v1.0.0-debug`) to automatically compile a Debug browser APK and publish a GitHub Pre-release (zero secrets needed).
   - First add `UPLOAD_KEYSTORE_BASE64`, `STORE_PASSWORD`, and `KEY_PASSWORD` in **Settings → Secrets and variables → Actions** (see **[docs/KEYSTORE_SETUP.md](docs/KEYSTORE_SETUP.md)**), then push a release tag (e.g. `v1.0.0`) to automatically compile and publish a permanently signed Release APK.
2. **Manual Run (`workflow_dispatch`):**
   - Open GitHub **Actions** → **Chromium Engine Build** → **Run workflow** and select `debug` or `release`, `arm64` or `x64`, `apk` or `bundle`.

---

## License, Mandatory Attribution & Trademark Notice

Copyright © 2026 **Tamal Mitra**. Quantanium is licensed under the **GNU General Public License v3.0 only (`GPL-3.0-only`)** with **Section 7 Additional Attribution, Non-Misrepresentation, and Trademark Terms**:

- **No closed-source reuse:** Anyone who copies, modifies, or distributes Quantanium code or APKs must release the complete source code under `GPL-3.0-only`.
- **Credit cannot be removed:** All source copyright headers, [NOTICE](NOTICE), [CREDITS.md](CREDITS.md), and in-app attribution notices crediting **Tamal Mitra** (`https://github.com/Imanagnator/Quantanium`) must be kept intact (GPLv3 § 7(b)–(c)).
- **Brand protection:** Forks must rename their app, icons, and package IDs (`com.quantanium.browser` is not licensed under GPLv3 § 7(e)).

See [LICENSE](LICENSE), [NOTICE](NOTICE), and [CREDITS.md](CREDITS.md) for full enforceable terms.
