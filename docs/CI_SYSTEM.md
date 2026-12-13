# Quantanium CI System — the bot crew

Quantanium is built end-to-end by seven cooperating GitHub Actions bots in
this repository. There is deliberately **no second "bot" repository**: the
failure knowledge and the build recipes must be versioned next to the code
they fix, or they drift out of sync and become a second thing to maintain.

| # | Bot (workflow) | Trigger | What it does |
| --- | --- | --- | --- |
| 1 | **Preflight** (`engine-verify.yml`) | every push / PR | ~3-minute gate: workflow YAML + script syntax, license audit, **Java import gate** (catches missing AndroidX GN deps), cached Chromium **`javac` compile gate** (`compile_check_java.py`), and all 21 engine patches re-applied against the pinned tag. Blocks broken code before any long build. |
| 2 | **Dispatcher** (inside `engine-verify.yml`, final step) | newest release behind `version.properties` | Compares HEAD's `VERSION_CODE` against the build code (`-bNN-`) of the newest published release (scanned from the releases list — never `/releases/latest`, because Quantanium debug releases are prereleases and that endpoint excludes them). If the release is behind and all gates passed, the engine build dispatches automatically — **unless a build for the same head SHA is already queued/running** (race guard against duplicate serial builds; builds of older SHAs never block a newer dispatch). **The release path is: bump version → commit → push. Nothing else.** The comparison — not a push-range diff — is what makes it cancel-proof: if the bumping push's verify run is superseded and cancelled, the next verify run still sees the release behind and self-heals. (The original push-diff design silently dropped the v1.1.5 b12 build this way.) |
| 3 | **Builder** (`chromium-build.yml`) | dispatcher above, `v*` tags, manual | 24-stage checkpointed build. Every stage saves a `quantanium-ckpt-*` artifact, so interruptions cost at most one stage. Publishes a GitHub Release on success. |
| 4 | **Auto-Resume** (`chromium-auto-resume.yml`) | failed build / every 6 h | Resumes interrupted builds from the newest valid checkpoint (cap: 6 bot resumes per commit). Refuses to loop on deterministic compile errors. **When no checkpoint exists at all** — the signature of an infrastructure crash before Stage 01 finished (run `49108409837`: "hosted runner lost communication", zero logs, zero artifacts) — it dispatches a fresh build instead of exiting dead, still under the same cap; the build's resolve job re-finds any surviving checkpoint itself. |
| 5 | **Autopsy / CI Doctor** (`autopsy` job in `chromium-build.yml`) | any failed stage | Downloads failed job logs, matches them against the failure-pattern knowledge base (`engine/ci/failure_patterns.json`) and writes root cause + fix into the run summary and an `autopsy-report` artifact. |
| 6 | **Publisher** (`chromium-publish.yml`) | successful build | Verifies checksums, attests build provenance, publishes the Release with clean Quantanium versioning (`vX.Y.Z-bN-r<run>-<mode>`). Notes are rendered by `engine/tools/render_release_notes.py`: the matching CHANGELOG section, a plain explanation of the signing mode (and why debug builds are marked Pre-release), and the APK's certificate fingerprint. |
| 7 | **Upstream Watch** (`chromium-upstream-watch.yml`) | daily | Tests the patch set against the newest engine stable and reports feasibility **before** anyone bumps the pin. |

## The failure-memory loop ("record working patterns and apply them")

1. A build fails. The **Autopsy** job diagnoses it automatically against
   `engine/ci/failure_patterns.json` — every entry is a *real* recorded
   failure with the run id it came from.
2. If the failure matches a recorded pattern, the run summary shows the
   known root cause, the exact fix and the prevention — no manual log
   fishing, no repeat diagnosis.
3. If nothing matches, the doctor emits pattern skeletons in
   `autopsy-new-patterns.json`. Diagnose the new failure once, add the
   pattern (with its run id), commit. The same failure is then automatic
   forever after.
4. Preflight gate rules grow the same way: e.g. the turbine missing-dep
   class is now impossible to reintroduce because
   `engine/tools/check_java_imports.py` fails the *push* in minutes, and
   `engine/tools/export_java_stubs.py` + `engine/tools/compile_check_java.py`
   catch broken Chromium Java overrides or method signatures in seconds.

## Why upgrades stopped being a nightmare

Earlier, every compile mistake was discovered ~40+ minutes into a staged
build, one error per run, and fixes could sit unbuilt because builds did
not start themselves. Now the failure classes that consumed the
v1.0.x → v1.1.x cycles are gated *before* ninja runs:

- missing AndroidX/GN deps → Java import gate (minutes),
- broken Chromium/Bridge Java signatures → cached `javac` compile gate (seconds),
- broken workflow/build scripts → YAML + syntax gate (minutes),
- patch drift against the engine pin → patch gate (minutes),
- forgotten builds → dispatcher starts them whenever the newest release is behind `version.properties` (also heals bumps whose verify run was cancelled).

Everything else that still fails mid-build is diagnosed by the Autopsy
job instead of sitting as an unexplained red X.

## Stable vs Pre-release: the two signing modes

- **debug** (default): signed with the Chromium public debug key
  (`f69df813…`, delivered via the `DEBUG_KEYSTORE_BASE64` secret), package
  `com.quantanium.browser.debug`. The Publisher marks it **Pre-release** so it
  never takes the *Latest stable* slot — that badge is deliberate, not a
  failure state.
- **release**: requires the `UPLOAD_KEYSTORE_BASE64` / `STORE_PASSWORD` /
  `KEY_PASSWORD` secrets (see `docs/KEYSTORE_SETUP.md`). Signed with the
  private release keystore, package `com.quantanium.browser`, published as a
  full release. Until the secrets exist, a release-mode build fast-fails at
  Stage 01 with instructions instead of shipping an unsigned APK.

## The installability gates (added after the v1.1.5 "can't install" reports)

A 500 MB APK can be perfect on the server and still fail to install on a
phone: a truncated download, a signing identity that drifted from what is
already installed, or a version-code downgrade all produce nothing but a
bare "App not installed" on the device. Three guards now close each of those
paths:

1. **Signing-identity gate** (`engine/lib.sh`, `assert_apk_identity`, run
   right after both APK signing paths): reads the certificate digest the way
   Android does and compares it to the shipped identity for the mode
   (`f69df813…` debug / `09dd6c1b…` release). Any drift — e.g. the
   `DEBUG_KEYSTORE_BASE64` secret disappearing so the committed fallback
   keystore (a different identity, `1259a881…`) would take over — fails the
   build with the exact fix in the message instead of shipping an APK that
   cannot update any existing install.
2. **Publish gate** (`engine/tools/validate_release_apk.py`, run by the
   Publisher before a release is created): ZIP CRC integrity, uncompressed
   4-byte-aligned `resources.arsc`, uncompressed page-aligned
   `lib/<abi>/libchrome.so`, v1+v2+v3 signature presence, certificate
   identity, metadata sanity, and version-code monotonicity against the
   previous release's `metadata.json`. On top of that it parses the APK's
   **binary AndroidManifest.xml** and cross-checks the values Android's
   installer actually reads — package, versionCode, versionName against
   `metadata.json` (a drift here is exactly the refused-downgrade "App not
   installed" loop), targetSdkVersion against the Android 14+ install floor,
   and `extractNativeLibs=false` against the real zip storage of
   `lib/*.so`. The check list is printed to the publish log; any FAIL stops
   the release.
3. **Release-notes delivery** (`chromium-publish.yml`): the notes are written
   to an absolute workspace path and asserted non-empty before publishing.
   Run 49098912612 (v1.1.5 b11) published a bare release page because a
   relative `body_path` resolved from the workspace root (ENOENT) and
   `action-gh-release` silently fell back to an empty body — the notes are
   also where the per-release install decision tree lives (exact APK size,
   only-the-`.apk`-asset warning, HyperOS/Play Protect handling, the
   uninstall-once fallback), so losing them loses the user's
   troubleshooting instructions.

Every release ships a small `metadata.json` asset (written by the packaging
stage, `quantanium-release-metadata/1` schema) recording package, version
name/code, APK size, SHA-256 and signing-certificate digest — the publish
gate cross-checks the APK against it, so a future "can't install" report can
be answered by comparing one small file instead of downloading 500 MB.

## The compile gate's JDK rule

Chromium's pinned JDK emits the stub interface jars at its own class-file
version (pin 159 → major 69 → needs **javac 25+**). The stub manifest records
`required_java_major`, `compile_check_java.py` refuses with an actionable
error when the gate's javac is older, and the verify workflow installs JDK 25
(`actions/setup-java@v4`) before running the gate. When a future engine pin
needs a newer JDK, the gate prints the required version — bump the
`java-version:` in `engine-verify.yml` then.

## Testing the whole crew locally

```sh
python3 engine/tools/check_java_imports.py
python3 engine/tools/check_patches.py --version "$(cat engine/chromium.pin)" --patches engine/patches
python3 engine/tools/license_audit.py
python3 engine/tools/ci_doctor.py --log <job.log> --report /tmp/autopsy.md
```
