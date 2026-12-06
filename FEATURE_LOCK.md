# Quantanium Feature Lock Registry

Every implemented feature from minor to major is locked below so no future change downgrades the app or engine:

## 1. App Identity, Branding & Adaptive Icon
- App Name: `Quantanium` (`strings.xml`, `metadata.json`, `settings.gradle.kts`)
- Unique Application ID: `com.aistudio.quantanium.qxtrmv`
- Custom full-bleed adaptive launcher icon (`ic_quantanium_mark_1796564823391.jpg`, `#0B1023` background, 66dp foreground safe zone, all 5 mipmap PNG densities square + round, `.webp` templates removed).

## 2. Design System & Typography
- Cosmic Obsidian & Quantum Cyan Material 3 theme (`Color.kt`, `Theme.kt`)
- Locally bundled Google Fonts (`Space Grotesk`, `Inter`, `JetBrains Mono` in `res/font/` via `Type.kt`)
- Edge-to-edge (`enableEdgeToEdge()`), adaptive `NavigationBar` / `NavigationRail`, `BackHandler`, 48dp minimum touch targets, `testTag`s, and `contentDescription`s.

## 3. In-App Architecture & Build Readiness Screens
- **Architecture Tab (`ArchitectureOverviewScreen`)**: Hero header + filter chips (`All`, `CI / Builds`, `Engine`, `Privacy`) + 6 expandable `ArchitectureInsight` cards.
- **Build & Keys Tab (`BuildAndSigningScreen`)**: Live `BuildConfig` readout + persistent keystore & project memory notices.

## 4. Quantanium Chromium Engine (`engine/` — Pinned `159.0.8154.58`)
- **GN Configs**: `engine/args.gn` (`is_desktop_android = true`, `chrome_public_manifest_package = "com.quantanium.browser"`, `is_official_build = true`, PGO phase 2, `use_siso = true`, proprietary codecs, VR/AR/Remoting stripped) + `engine/args.debug.gn` (`com.quantanium.browser.debug`, PGO phase 0, `is_java_debug = true`).
- **API & JNI Bridge (`engine/api/`, `engine/bridge/`)**: Clean Java interfaces (`QuantaniumCore`, `UiProvider`, `TabsApi`, `NavigationApi`, `ExtensionsApi`, `TabInfo`, `ExtensionInfo`, `Subscription`) wired into `chrome_java` + `libchrome.so` JNI (`extensions_bridge.cc`, `ExtensionsImpl.java`, `CoreImpl.java`, `Quantanium.java`).
- **Privacy & Feature Defaults (`engine/defaults/`)**: Strips metrics/UMA/crash/autofill/SafeBrowsing/network predictions/topics/FLEDGE telemetry and activates desktop-style extensions & phone DevTools defaults.
- **7 Verified Upstream Patches (`engine/patches/`)**:
  1. `0001-Add-Quantanium-core-build-targets.patch`
  2. `0002-Apply-Quantanium-feature-and-pref-defaults.patch`
  3. `0003-Install-extensions-from-trusted-catalogues.patch`
  4. `0004-Show-extensions-toolbar-and-popups-on-phones.patch`
  5. `0005-Keep-extension-processes-in-the-foreground.patch`
  6. `0006-Load-unpacked-extensions-from-device-storage.patch`
  7. `0007-Bring-DevTools-to-phones.patch`
- **Tooling**: `engine/build.sh` (shallow tag checkout, two-slice Siso compile, disk watchdog, R8 mapping & zstd `libchrome.so` symbol archiving), `engine/apply.sh`, `engine/lib.sh`, `engine/refresh.py`, `engine/tools/google_scan.py` + `google_known.txt`, `engine/tools/check_patches.py` (5s Gitiles verifier).

## 5. CI/CD, Checkpointing & Auto-Upgrade Automation
- **App CI**: `build.yml` (Debug + signed Release APKs + GitHub Releases on `v*`), `checks.yml` (unit tests + Android Lint).
- **Chromium 24-Stage CI**: `chromium-build.yml` + `.github/actions/chromium-stage/action.yml` + `.github/scripts/{checkpoint-slot.sh,pack-checkpoint.sh}` (POSIX-mtime zstd + optional AES-256-CTR checkpoints, two-slot rotation, dynamic reserve budget, disk maximization & swap).
- **Auto-Resume**: `chromium-auto-resume.yml` (recovers transient timeouts, stops on deterministic `build-error-*`).
- **Upstream Auto-Upgrade**: `chromium-upstream-watch.yml` (daily check vs `chromiumdash.appspot.com`, Gitiles patch test, auto PR updating `engine/chromium.pin`, optional auto-build via `vars.AUTO_UPGRADE_BUILD`).
- **Provenance Publishing**: `chromium-publish.yml` (SHA256 verification, SLSA provenance attestation, Draft GitHub Release).
