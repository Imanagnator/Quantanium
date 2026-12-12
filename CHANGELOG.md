# Changelog

All notable changes to **Quantanium** are documented in this file.
Versioning follows [Semantic Versioning](https://semver.org/) and is sourced from `version.properties`.

## [1.1.3] - 2026-12-12

### Fixed
- **Bottom navigation bar rebuilt natively (v1.1.2 user report: "bottom UI looking so bad")**: the v1.1.0 bar was built in `ui_java`, below the Chromium resource layer, so it could not use a single Chromium asset — it drew Unicode text glyphs (`←`, `→`, `⋮`, a bare bold `1`) on decorated circles inside a floating rounded card with a heavy shadow, and force-hid the OS navigation bar on every focus change. It could never look native by construction. The bar now lives in `engine/bridge` (compiled inside chrome_java, where Chromium's resources are reachable) as `QuantaniumBottomBar`: real toolbar icons (`btn_back`, `btn_forward`, `ic_home_24dp`, `ic_more_vert_24dp`), the real `TabSwitcherDrawable` with the live tab-count badge (the exact drawable the top toolbar uses), Chromium's own surface color (`ChromeColors.getDefaultThemeColor`) and icon tint (`getPrimaryIconTint`) switching with incognito, the exact toolbar height (`toolbar_height_no_shadow`), borderless ripple touch targets, and Chromium's own accessibility strings. The system navigation bar is never hidden anymore — the bar absorbs its inset as bottom padding with the same surface color behind the system buttons, like a native bottom toolbar.
- **v1.1.2 release was never published**: build run `48973551068` succeeded (and produced the `quantanium-engine-debug-arm64-apk` artifact), but the `workflow_run`-triggered publisher never fired. Publishing is now deterministic: the build workflow ends with a *Publish dispatcher* job that verifies the finished artifact exists and explicitly dispatches *Chromium Publish Release* with the run id; the publisher's unreliable `workflow_run` trigger is removed. v1.1.2's artifact was retro-published manually.

## [1.1.2] - 2026-12-12

### Fixed
- **Run `48952914273` root cause confirmed**: the dispatched build ran commit `0294042`, which predates the `androidx_core_core_java` dependency fix (`7d378b8`) — so it reproduced the already-fixed `symbol not found androidx.core.view.WindowInsetsCompat` turbine failure. The fix was already on main and CI-green (`48965357740`); the gap was that plain commits never trigger a build, so fixed code sat unbuilt while failures were still being reported. The auto-release dispatcher below closes exactly that gap.
- **`View.getOnTouchListener()` never existed (runs `48965532337`, `48970082219`)**: with the androidx fix in place the build advanced past `ui_java` and reached the full `chrome_java` compile, where v1.1.0's `CoreImpl.showAppMenu()` failed with `cannot find symbol: method getOnTouchListener()` — the Android SDK has no read-back for a view's touch listener, so the menu button's `AppMenuButtonHelper` (stored in a private `MenuButton` field) was unreachable. New engine patch **0020** adds `MenuButton#getAppMenuButtonHelper()` and `showAppMenu()` now calls the helper through it (with the `performClick()` fallback kept for when no helper is installed). The app-menu behaviour itself is unchanged; only the access path is now real.
- **Dispatcher "Invalid request"**: the first auto-dispatch attempt (verify run `48972553379`) failed because `gh api -f` sends fields at the top level, while the `dispatches` endpoint expects them nested under `inputs`. The dispatcher now posts the same JSON body the (already-proven) auto-resume bot uses.

### Added
- **CI Doctor — automatic build-failure autopsy (`engine/tools/ci_doctor.py` + `engine/ci/failure_patterns.json`)**: the build workflow gained an *Autopsy* job that runs whenever any stage fails. It downloads the failed jobs' logs, extracts the failure signals, matches them against the recorded failure-pattern knowledge base and writes a plain-language diagnosis (root cause, exact fix, prevention) straight into the run summary, plus an `autopsy-report` artifact. The knowledge base currently records 9 real failure classes from this project's history (turbine missing-androidx-dep from runs `48956811583`/`48952914273`, javac incompatible-types from the v1.1.0 dp() runs, release-secrets guard, patch conflicts, GN errors, install signature conflicts from the Dec 8→9 cert drift, generic ninja terminal). Failures with no recorded pattern are emitted as pattern skeletons (`autopsy-new-patterns.json`) so each new failure class is diagnosed once, recorded, and never from scratch again. Regression-tested: the doctor correctly diagnoses run `48952914273`'s actual Stage 01 log, naming the missing dep and the fix, with the failing line number.
- **Auto-release dispatcher**: *Chromium Engine Verification* now ends with a version-bump watch — when a push to `main` changes `version.properties` and every gate passes, it dispatches the engine build automatically (debug / arm64 / apk, publish=true). The permanent release path is now simply: bump `VERSION_CODE`/`VERSION_NAME`, commit, push — the APK and its GitHub Release appear without any manual dispatch or tag. Verified in-engine: `workflow_dispatch` via `GITHUB_TOKEN` does create runs (the documented exception, already relied upon by the auto-resume bot).
- **Knowledge-base self-check**: the verify workflow now compiles `ci_doctor.py` and validates `failure_patterns.json` on every push, so a broken autopsy can never ship silently.

## [1.1.1] - 2026-12-12

### Fixed
- **v1.1.0 build failure (`QuantaniumUiProvider.java:343`)**: the bottom-bar insets helper passed `bar.getContext()` (a `Context`) into `dp()`, which declared an `Activity` parameter — javac failed with `incompatible types: Context cannot be converted to Activity` and Stage 01 died at `[8/33704]` on every run (`48929084010`, `48931088887`, `48939047389`). `dp()` now takes a `Context` (a superclass of `Activity`), so all eight existing call sites compile unchanged and the insets path is valid.
- **Turbine header failure (`ui_java__header`)**: after the `dp()` fix, the header-compile pass failed with `symbol not found androidx.core.view.WindowInsetsCompat` (run `48956811583`) because `ui_java` imported `androidx.core` without declaring it — full javac resolves androidx transitively, but turbine only sees the interface jars of *declared* deps. `//third_party/androidx:androidx_core_core_java` is now an explicit dependency of `ui_java`.
- **Signature-conflict hardening**: the debug signing key is now deterministic at every layer. `prepare_debug_keys()` prefers the `DEBUG_KEYSTORE_BASE64` secret, falls back to a newly committed dedicated keystore (`engine/keys/quantanium-debug.keystore`, password `android`, alias `androiddebugkey`, 30-year validity) instead of generating a random per-runner key, and only then warns loudly. The no-`apksigner` path in `sign_apk_debug()` (which would ship Chromium's public debug signature and break in-place updates) now prints an explicit conflict warning instead of pretending it is safe. Verified from CI logs: builds since 2026-12-09 all carry certificate SHA-256 `f69df813250726beb5f621905e35c37f1ec5826749cb9d4e6857f5e4de430f2f`; builds up to 2026-12-08 used `4f37da4110cc45696b8e779ed8cd977a7c3d868b7ed93b2b4601f19a2e3e58af`, so an install of a pre-Dec-9 APK must be uninstalled once before updating — after that every build installs cleanly over the previous one.

### Added
- **Permanent pre-build Java import gate (`engine/tools/check_java_imports.py`)**: runs in *Chromium Engine Verification* on every push and fails in minutes — not hours into the staged build — when Quantanium Java imports something it cannot resolve. For standalone targets (`ui_java`, `api_java`) every androidx import must map to a declared GN dependency (the exact turbine failure mode fixed above; the gate was regression-tested to catch it); for bridge sources every `org.chromium` import is verified against three evidence sources — the upstream tree at the engine pin (Gitiles, `.java` then `.kt`), classes added by Quantanium patches, and imports proven by the last fully green CI build (`9eef18a`, run `48840561490`). Network trouble degrades to warnings, never false failures.

## [1.1.0] - 2026-12-12

### Added
- **Proper bottom navigation bar**: Quantanium now carries its own full-width, theme-aware bottom navigation bar (Back, Forward, **Home**, live tab counter, native app menu), evenly distributed and flush with the screen bottom. The Home control loads the user's configured homepage via a new `NavigationApi.home()` bridge action (`HomepageManager.getHomepageGurl()` with NTP fallback); the tab and menu buttons drive Chromium's real toolbar controls, so they behave exactly like the originals. The OS navigation bar stays hidden while the browser is in focus and the bar keeps itself above any visible system chrome via window-root insets.
- **Full Quantanium branding (patch 0017)**: the browser now presents itself as **Quantanium** everywhere. `chrome/app/theme/chromium/BRANDING` product names, the launcher label (`app_name`) and the bookmarks/search widget titles are renamed, and the launcher icon set — legacy `app_icon.png`, the adaptive `layered_app_icon.png` foreground/background pair at all five densities, plus the Android 13+ themed (monochrome) glyph — is replaced with the Quantanium "Q" brand mark (teal-to-blue ribbon Q on a dark navy square, generated from the official logo artwork). Adaptive `ic_launcher` layers the Q over the navy background; round launchers get the same mark.
- **Quantanium version scheme (patch 0018)**: `version.properties` now also drives the APK's `android:versionName` through a new `quantanium_version_name` GN argument, so Settings > About shows the Quantanium release version. Release tags (`v1.1.0-bN-r<run>-<mode>`), APK asset names and release titles no longer embed the Chromium version; the engine version stays in the release notes table and on `chrome://version`.
- **Toolbar home button retired (patch 0019)**: with Home living on the bottom navigation bar, the duplicate top-toolbar home button is gone; the omnibox sits at the leading edge as usual. Homepage settings, policy handling and NTP behaviour are untouched.

### Changed
- **Pure Native Chromium UI**: Removed the custom floating bottom dock overlay (`QuickJumpDialog`, `TabSwitcherDialog`, `ExtensionsSheetDialog`, `BrowserMenuDialog`, `BookmarksDialog`, `BookmarkStore`, `UiPrefs`) so Quantanium renders native Chromium Android UI cleanly without overlapping the system navigation bar.
- **Native CRX / ZIP Extension Picker (`0014`)**: Added **Install CRX / ZIP** directly inside Chromium's native Extensions toolbar popup footer (`extensions_menu_footer.xml`) and `⋮ → Extensions` submenu, backed by `QuantaniumHooks` (`engine/api/`) and `ExtensionFilePickerFragment` (`engine/ui/`).
- **Native About & Legal Attribution (`0015`)**: Added Quantanium copyright and GNU `GPL-3.0-only` Section 7 attribution to Tamal Mitra inside Chromium's native **Settings → About** and **Settings → About → Legal information** screens, verified by `engine/tools/license_audit.py`.

## [1.0.1] - 2026-12-07

### Fixed
- **Stage 01 checkpoint disk crash (run #47675841846)**: the pack step wrote the ~20 GB compressed checkpoint onto the same 86 GB volume that already held the Chromium tree, and zstd died with `No space left on device` after 5 h 32 m of otherwise successful work. The checkpoint packer now packs only `chromium/src` + gclient metadata (never depot_tools/caches), measures free space on the build volume before writing, drops re-creatable caches when short, and refuses cleanly instead of dying inside zstd when space is still insufficient.
- **Watchdog blindness**: the resource watchdog only monitored the small root filesystem while the build volume filled up. It now samples both filesystems and gracefully stops the compile when build-volume free space approaches the checkpoint reserve (default 27 GB), so packing always has room.
- **Build volume size**: `easimon/maximize-build-space` now removes the preinstalled Android SDK and Docker images, growing the build volume from 86 GB to ~96 GB (matching Aerium).
- **Silent upgrade bug**: resuming a tree built from an older `chromium.pin` silently kept building the old Chromium version. A pin marker inside `src/` now detects the mismatch and rebuilds fresh for the new pin.
- **Resume-stage host deps**: `install-build-deps.sh` now runs on every stage (each stage gets a fresh runner), with apt residue cleaned off the root reserve immediately.
- **Auto-resume dead end**: after a post-compile pack failure no checkpoint existed in the failed run and auto-resume gave up silently. It now falls back to the newest checkpoint artifact anywhere in the repository and resumes from that run.

### Added
- **Mid-stage checkpoints**: each stage now saves progress between its two compile slices (pack → upload → drop archive → continue), so a runner death or job timeout in the second half costs only that half instead of the whole stage.
- Checkpoint slot retirement now guarantees exactly one checkpoint artifact per run, preventing `upload-artifact@v4` duplicate-name collisions between the mid and end uploads.
- Chromium clone retry (3 attempts) for flaky networks.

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
