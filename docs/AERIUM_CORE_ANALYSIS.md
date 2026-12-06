# Engineering Analysis: `aerium-browser/aerium-browser-core`

This document records the core engineering techniques, CI/CD mechanisms, Chromium patching strategies, and privacy hardening patterns analyzed from `aerium-browser/aerium-browser-core`.

---

## 1. Multi-Stage Checkpointed Chromium Builds on Free GitHub Runners

GitHub-hosted runners (`ubuntu-24.04`) cap individual jobs at **6 hours (360 minutes)** and provide limited root disk and RAM—far below what a full official Chromium for Android build normally requires. Aerium solves this with a 24-stage resumable state machine:

1. **24-Stage Daisy Chain (`.github/workflows/build.yml`, `.github/actions/stage/action.yml`)**:
   - Chains `build-1` through `build-24` (`timeout-minutes: 350`, `continue-on-error: true`).
   - Measures how long artifact download/unpack took (`RESTORE_MIN`) and dynamically computes `CHECKPOINT_RESERVE_MIN` (clamped between 15 and 90 minutes) so the build always stops cleanly before the 350-minute hard cutoff.
   - Splits compilation time into two slices per stage using `timeout -s INT -k 5m`.

2. **Preserving Siso Incremental State (`pack-checkpoint.sh`, `build.sh`)**:
   - Modern Chromium builds with **Siso** (`use_siso = true`), which records completed build steps in `.siso_fs_state` and `.siso_fs_state.journal` keyed on **nanosecond-precision file modification times (`mtime`)**.
   - **Critical Tar Trick**: GNU `tar`'s default `gnu` archive format truncates `mtime` to whole seconds (`.000000000`), causing Siso to invalidate every cached `.o` file and recompile ~28,300 objects on every stage. Aerium packs with:
     ```bash
     tar --format=posix --pax-option='delete=atime,delete=ctime'
     ```
     preserving nanosecond `mtime` without wasting header overhead on `atime`/`ctime`.
   - **Critical Siso Shutdown Trick**: `timeout` returns exit code `124` as soon as the `autoninja` wrapper exits, while the `siso` grandchild is still flushing `.siso_fs_state`. `build.sh` polls `pgrep -x siso` for up to 4 minutes before `pkill -9` and never excludes `.siso_fs_state.journal`.

3. **Two-Slot Alternating Checkpoints (`checkpoint-slot.sh`)**:
   - Alternates uploads between `build-artifact-...` and `build-artifact-...-b` and deletes the previous slot **only after** the new upload finishes, preventing a mid-upload failure from destroying the last valid build tree.
   - Supports optional `zstd -T0 -3` + `openssl enc -aes-256-ctr -pbkdf2` checkpoint encryption (`AERIUM_CHECKPOINT_KEY`).

4. **Aggressive Runner Disk & ThinLTO Memory Watchdog**:
   - Uses `easimon/maximize-build-space` (`root-reserve-mb: 16384`, `swap-size-mb: 6144` for ThinLTO linking, `build-mount-path: chromium`).
   - Reclaims `/opt/hostedtoolcache`, PowerShell, Swift, `third_party/angle/third_party/VK-GL-CTS/`, and `chromium/src/.git` after checkout.
   - Moves `VPYTHON_VIRTUALENV_ROOT`, `CIPD_CACHE_DIR`, `TMPDIR`, `XDG_CACHE_HOME`, and `depot_tools` onto the large `chromium/` mount outside `chromium/src`.
   - A background loop (`aerium_sample_resources`) polls `/` every 120s: below 4 GB it cleans apt/toolcache; below 2 GB it interrupts `timeout` with `SIGINT` so the stage checkpoints cleanly instead of getting killed silently with zero logs.

5. **Tail-Only CI Log Survival & Auto-Resume (`auto-resume.yml`)**:
   - Since GitHub Actions logs only expose the tail (~400 KB), early diagnostics are written to `stage-diag.txt` and printed at the very end, with `out/Default/siso_output` printed dead last so exact compiler errors are never truncated.
   - `auto-resume.yml` distinguishes deterministic failures (`build-error-...` artifact) from runner timeouts/cancellations and automatically re-dispatches `build.yml` with `resume_run_id`.

---

## 2. Clean Core vs. UI Decoupling (`api/` + `bridge/`)

Rather than mixing custom UI directly into Chromium's `chrome/android/` tree:

- **`api/`**: Pure Java interface contracts (`AeriumCore`, `UiProvider`, `TabsApi`, `NavigationApi`, `ExtensionsApi`, `SettingsApi`, `PrefsApi`, `SitesApi`, `BrowsingDataApi`, `WebAppsApi`, `SurfaceHost`, `MenuHost`, `ThemeTokens`).
- **`bridge/`**: Chromium-side implementations (`CoreImpl`, `ExtensionsImpl`, JNI `bridge/native/extensions_bridge.cc`) compiled into `chrome_java` and `//chrome/browser`.
- **Benefit**: The UI layer can evolve rapidly against stable Java contracts while Chromium patches stay minimal and isolated.

---

## 3. Patch Lifecycle & Incremental Upstream Bumps (`apply.sh`, `refresh.py`)

- Stores 45 cleanly scoped `git am -3` patches in `patches/` (plus submodule patches under `patches/third_party/...`).
- `refresh.py` caches pristine upstream files in `out/aerium-pristine`, refreshes patch stacks without dirtying the tree, and supports incremental `upstream` version bumps (`chromium.pin`) by fetching only tag diffs and moving changed DEPS submodules without re-cloning the entire Chromium history.

---

## 4. Chromium GN Optimization & Android Unlocks (`args.gn` + `patches/`)

- **Desktop Extensions on Phones**: `is_desktop_android = true` in `args.gn` combined with patches `0008`–`0011`, `0013`, and `0022` enables extension toolbar/popups on phones, unpacked extensions from device storage, foreground extension process retention, and off-store CRX installation from trusted catalogues (Edge, Opera, GitHub).
- **Phone DevTools**: Patch `0012` removes the tablet-only gate in `DevToolsWindowAndroid.java` and enables `AndroidDevToolsFrontend`.
- **Lean Official Build**: `is_official_build = true`, `chrome_pgo_phase = 2` (`checkout_pgo_profiles = True`), `symbol_level = 0`, `proprietary_codecs = true`, `ffmpeg_branding = "Chrome"`, while VR/ARCore/OpenXR/Cardboard/Remoting/ContextualSearch are compiled out.
- **Separate Crash Symbols**: Archives `R8 .mapping` and `zstd -9` compressed `lib.unstripped/libchrome.so` in private CI artifacts instead of bloating public APKs.

---

## 5. Privacy Hardening & Automated Verification (`defaults/`, `tools/`)

- **C++ Defaults (`defaults/aerium_defaults.cc`)**:
  - Disables Google promos, sign-in prompts, Topics, ConversionMeasurement, OptimizationHints, Autofill server communication, Feed, and Reporting.
  - Enforces `SitePerProcess`, `OriginKeyedProcessesByDefault`, `StrictOriginIsolation`, and network-isolated HTTP/code caches.
- **Anti-Fingerprinting Patches**: Reduced client hints, steady battery reporting (`0005`), canvas readback & layout noise (`0015`), cross-site `window.name` clearing (`0043`), trimmed language lists (`0044`, `0045`), and URL tracking parameter stripping on copy/share (`0023`).
- **Automated Audits (`checks.yml`, `upstream-watch.yml`, `publish.yml`)**:
  - `tools/google_scan.py` flags newly introduced Google/Gemini/Telemetry strings or enabled-by-default features across Chromium upgrades.
  - `tools/exodus_scan.py` and VirusTotal verify zero trackers in built APKs and update SVG badges on a `badges` branch.
  - `upstream-watch.yml` monitors Android Stable releases via ChromiumDash and opens an issue whenever `chromium.pin` falls behind.
  - `publish.yml` creates deterministic `versionCode` values, `SHA256SUMS.txt`, and build provenance attestations.
