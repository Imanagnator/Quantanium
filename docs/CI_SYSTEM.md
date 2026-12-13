# Quantanium CI System — the bot crew

Quantanium is built end-to-end by seven cooperating GitHub Actions bots in
this repository. There is deliberately **no second "bot" repository**: the
failure knowledge and the build recipes must be versioned next to the code
they fix, or they drift out of sync and become a second thing to maintain.

| # | Bot (workflow) | Trigger | What it does |
| --- | --- | --- | --- |
| 1 | **Preflight** (`engine-verify.yml`) | every push / PR | ~3-minute gate: workflow YAML + script syntax, license audit, **Java import gate** (catches missing AndroidX GN deps), cached Chromium **`javac` compile gate** (`compile_check_java.py`), and all 21 engine patches re-applied against the pinned tag. Blocks broken code before any long build. |
| 2 | **Dispatcher** (inside `engine-verify.yml`, final step) | version bump on `main` | If `version.properties` changed and all gates passed, dispatches the engine build automatically. **The release path is: bump version → commit → push. Nothing else.** |
| 3 | **Builder** (`chromium-build.yml`) | dispatcher above, `v*` tags, manual | 24-stage checkpointed build. Every stage saves a `quantanium-ckpt-*` artifact, so interruptions cost at most one stage. Publishes a GitHub Release on success. |
| 4 | **Auto-Resume** (`chromium-auto-resume.yml`) | failed build / every 6 h | Resumes interrupted builds from the newest valid checkpoint (cap: 6 bot resumes per commit). Refuses to loop on deterministic compile errors. |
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
- forgotten builds → dispatcher starts them on version bumps.

Everything else that still fails mid-build is diagnosed by the Autopsy
job instead of sitting as an unexplained red X.

## Stable vs Pre-release: the two signing modes

- **debug** (default): signed with the committed public debug key, package
  `com.quantanium.browser.debug`. The Publisher marks it **Pre-release** so it
  never takes the *Latest stable* slot — that badge is deliberate, not a
  failure state.
- **release**: requires the `UPLOAD_KEYSTORE_BASE64` / `STORE_PASSWORD` /
  `KEY_PASSWORD` secrets (see `docs/KEYSTORE_SETUP.md`). Signed with the
  private release keystore, package `com.quantanium.browser`, published as a
  full release. Until the secrets exist, a release-mode build fast-fails at
  Stage 01 with instructions instead of shipping an unsigned APK.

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
