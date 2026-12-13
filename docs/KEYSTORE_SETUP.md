# Release Signing Setup (Beginner Friendly)

Android requires every **Stable Release APK** to be signed with a private
digital key (a keystore file). Debug builds use a public key that is committed
to the repository on purpose; stable builds must use a **private** key that
only you hold.

> **CRITICAL RULE:** The release keystore is created **once** and never
> replaced. If a future stable APK were signed with a different key, Android
> would refuse to install it as an update. The Quantanium release keystore is
> already generated — the folder `quantanium-release-keystore/` (in the
> delivery bundle) holds it together with everything you need. **Back that
> folder up safely (password manager or encrypted drive) and never lose it.**

---

## Current signing identity

| Channel | Package | Key | APK name contains | GitHub shows |
| --- | --- | --- | --- | --- |
| Debug preview | `com.quantanium.browser.debug` | Chromium public debug key (`f69df813…`, delivered via the `DEBUG_KEYSTORE_BASE64` secret; see the key history below) | `-debug` | orange **Pre-release** badge |
| Stable release | `com.quantanium.browser` | private release keystore (GitHub secrets) | `-release` | full release, can take **Latest** |

The two packages are different apps: a stable release installs **alongside**
the debug preview — no conflict, no uninstall needed.

Release keystore facts: PKCS12, RSA 4096, validity 10,950 days (30 years),
alias `quantanium`, certificate SHA-256
`09dd6c1baeb564f14c92617bcdc1acd8cc0e0156822a9d73d0157d6a36800caf`.

---

## Step 1 — Add the three GitHub Secrets (one time, ~3 minutes)

1. Open `https://github.com/Imanagnator/Quantanium`
2. Click **Settings** → left sidebar **Secrets and variables** → **Actions**.
3. Click **New repository secret**, and add the three secrets named inside
   `SECRETS_TO_ADD.txt` (in the `quantanium-release-keystore/` folder):

| Secret Name | Value (copy exactly after the `=`) |
| --- | --- |
| `UPLOAD_KEYSTORE_BASE64` | the one very long Base64 line |
| `STORE_PASSWORD` | the 40-character password |
| `KEY_PASSWORD` | the same 40-character password |

The build workflow already reads exactly these names
(`.github/actions/chromium-stage/action.yml` fast-fails with a summary if they
are missing), so nothing else needs wiring.

## Step 2 — Build a stable release

Either run workflow **Chromium Engine Build** with `mode: release` (arch
`arm64`, format `apk`), or push a tag without the `-debug` suffix. The first
release-mode build compiles Chromium's release binaries from scratch (its own
checkpoint slot), so expect several staged hours; later builds resume from the
release checkpoint. On success the Publisher signs with the private key and
publishes a **Stable** release — no Pre-release badge.

The release notes then include the APK's signing-certificate fingerprint so
every future build can be verified against the identity above.

## Step 3 — Verify any signed APK anytime

```bash
apksigner verify --print-certs Quantanium-vX.Y.Z-bN-arm64-release.apk
```

Every stable release of Quantanium shows the same certificate SHA-256 listed
above; every debug build shows the Chromium public debug key's (`f69df813…`,
see the history below).

### Signing-identity gate (added after the v1.1.5 install reports)

Both packaging (`engine/lib.sh`, `assert_apk_identity`) and publishing
(`engine/tools/validate_release_apk.py`) verify the APK's certificate against
the expected identity for its mode and **fail the build loudly** on any
drift. Reason: Android refuses an in-place update signed by a different key,
so a silently drifted identity ships an APK that every existing user sees as
"App not installed". The committed `engine/keys/quantanium-debug.keystore`
(`1259a881…`) is a different identity from the shipped one — if the
`DEBUG_KEYSTORE_BASE64` secret is ever removed and the fallback keystore
would take over, the gate stops the release instead of shipping it.

### Debug APK certificate history (for install-conflict diagnosis)

Android refuses an in-place update when the new APK is signed with a different
key. Quantanium debug builds have used exactly two keys:

| Builds from | Certificate SHA-256 |
| --- | --- |
| 2026-12-09 onward (`f69df813…`) | `f69df813250726beb5f621905e35c37f1ec5826749cb9d4e6857f5e4de430f2f` |
| up to 2026-12-08 (`4f37da41…`) | `4f37da4110cc45696b8e779ed8cd977a7c3d868b7ed93b2b4601f19a2e3e58af` |
| committed fallback keystore (only if the secret is ever removed) | `1259a88174cd8a88b075029e81fcdbc30c248e00bdd2faa1436df0137f3f8460` |

If installing a new APK reports a signature conflict and your installed build
predates 2026-12-09, uninstall the old app **once**; every build after that
installs cleanly over the previous one.

---

## If you ever need to recreate the secrets from the backup folder

`SECRETS_TO_ADD.txt` already contains everything. To recompute the Base64 by
hand (e.g. after moving the keystore to another machine):

```bash
base64 -w 0 quantanium-release.keystore        # Linux / Git Bash
[Convert]::ToBase64String([IO.File]::ReadAllBytes("quantanium-release.keystore"))  # PowerShell
```

**Never commit the keystore or either password to any repository** —
`.gitignore` blocks `*.jks` / `*.keystore`, keep it that way.
