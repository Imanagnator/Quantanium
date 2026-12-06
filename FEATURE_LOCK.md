# Quantanium Feature Lock Registry

## 1. Real Quantanium Browser Engine (`engine/` — Pinned `159.0.8154.58`)
- **GN Configs**: `engine/args.gn` (`is_desktop_android = true`, `chrome_public_manifest_package = "com.quantanium.browser"`, `is_official_build = true`, PGO phase 2, `use_siso = true`, proprietary codecs, VR/AR/Remoting stripped) + `engine/args.debug.gn` (`com.quantanium.browser.debug`, PGO phase 0, `is_java_debug = true`).
- **API & Real JNI/Tab Bridge (`engine/api/`, `engine/bridge/`)**:
  - `CoreImpl` wired directly to Chromium `ApplicationStatus`, `ChromeActivity`, `TabModelSelector`, `TabModelObserver`, `Tab`, `TabModelUtils`, `TabClosureParams`, `LoadUrlParams` (`list`, `openNew`, `activate`, `close`, `observe`, `loadUrl`, `back`, `forward`, `reload`, `stop`, `canGoBack`, `canGoForward`, `currentUrl`, `currentTitle`).
  - `ExtensionsImpl` + `extensions_bridge.cc` JNI for listing, toggling, pinning, incognito access, options page, popup launch, CRX & ZIP unpacked install with real Chromium permission dialog.
- **Opera Mobile-Style Material 3 UI (`engine/ui/`, compiled into `chrome_java` via `quantanium_ui_java`)**:
  - `QuantaniumUiProvider`: Floating Material 3 bottom dock capsule (`Back`, `Forward`, `Q Search / Dial`, live `Tabs` count badge, `Ext` extensions drawer) with edge-to-edge WindowInsetsCompat handling.
  - `QuickJumpDialog`: Address/search bar, reload, new regular/private tab, and Speed Dial shortcuts (Chrome Store, Opera Add-ons, Edge Add-ons, DuckDuckGo, Wikipedia, GitHub).
  - `TabSwitcherDialog`: Live regular & private tab list, active indicator, tap to switch, close tab, create tab.
  - `ExtensionsSheetDialog` + `ExtensionFilePickerFragment`: Live extensions manager with popup trigger, enable switch, pin/incognito/options/uninstall controls, store shortcuts, and zero-permission SAF `.crx`/`.zip` package picker.
- **Privacy & Feature Defaults (`engine/defaults/`)**: Zero-telemetry prefs/switches and phone DevTools enabled.
- **8 Verified Chromium 159.0.8154.58 Patches (`engine/patches/`)**:
  1. `0001-Add-Quantanium-core-build-targets.patch`
  2. `0002-Apply-Quantanium-feature-and-pref-defaults.patch`
  3. `0003-Install-extensions-from-trusted-catalogues.patch`
  4. `0004-Show-extensions-toolbar-and-popups-on-phones.patch`
  5. `0005-Keep-extension-processes-in-the-foreground.patch`
  6. `0006-Load-unpacked-extensions-from-device-storage.patch`
  7. `0007-Bring-DevTools-to-phones.patch`
  8. `0008-Attach-Quantanium-UI-lifecycle.patch`

## 2. CI/CD, Verification, Checkpointing & Auto-Upgrade
- `engine-verify.yml`: Shell/Python syntax checks + `check_patches.py` (with retry backoff) against pinned tag on every push/PR (zero dummy APKs).
- `chromium-build.yml` + `.github/actions/chromium-stage/action.yml` + `.github/scripts/{checkpoint-slot.sh,pack-checkpoint.sh}`: 24-stage dual-slot POSIX-mtime `zstd` checkpointed Chromium compiler.
- `chromium-auto-resume.yml`: Auto-resumes runner timeouts; halts on deterministic errors.
- `chromium-upstream-watch.yml`: Daily Android Stable check + 5s Gitiles patch test + auto upgrade PR (+ optional `AUTO_UPGRADE_BUILD`).
- `chromium-publish.yml`: SHA256 check, SLSA provenance attestation, Draft GitHub Release.
