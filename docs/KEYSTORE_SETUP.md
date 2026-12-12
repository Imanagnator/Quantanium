# First-Time Keystore Setup Guide (Beginner Friendly)

Android requires every **Release APK** to be signed with a digital key (a `.jks` keystore file).

> **CRITICAL RULE:** Create **one** keystore once, back it up safely (for example in a password manager or encrypted drive), and **never lose or replace it**. If a future Release APK uses a different key, Android will refuse to install updates over an older version of Quantanium.

---

## Step 1 — Create Your Permanent Keystore (One Time Only)

Open a terminal (on Windows you can use **Git Bash** or **PowerShell** with Java installed; on Mac/Linux use **Terminal**) and run this exact command:

```bash
keytool -genkeypair -v \
  -keystore my-upload-key.jks \
  -alias upload \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000
```

It will ask you:
1. **Enter keystore password:** Choose a strong password and save it (this is your `STORE_PASSWORD`).
2. **Name / Organization / City / Country:** Enter `Tamal Mitra` for your name (the rest can be your city/country or `Quantanium`).
3. **Enter key password for `<upload>`:** You can press **Enter** to use the same password, or type a separate password (this is your `KEY_PASSWORD`).

> **Never commit `my-upload-key.jks` to GitHub!** It is already ignored in `.gitignore`.

---

## Step 2 — Convert the Keystore to Base64 Text

GitHub Secrets only store text, so convert `my-upload-key.jks` into a single Base64 string:

- **Linux / macOS / Git Bash:**
  ```bash
  base64 -w 0 my-upload-key.jks
  ```
  *(On macOS, omit `-w 0` and use `base64 -i my-upload-key.jks | tr -d '\n'`)*

- **Windows PowerShell:**
  ```powershell
  [Convert]::ToBase64String([IO.File]::ReadAllBytes("my-upload-key.jks"))
  ```

Copy the entire long text string output to your clipboard.

---

## Step 3 — Add Secrets to Your GitHub Repository

1. Open your repository on GitHub: `https://github.com/Imanagnator/Quantanium`
2. Click **Settings** (top tab).
3. In the left sidebar, open **Secrets and variables → Actions**.
4. Click **New repository secret** and add these **3 required secrets**:

| Secret Name | Value |
| --- | --- |
| `UPLOAD_KEYSTORE_BASE64` | The Base64 text from Step 2 |
| `STORE_PASSWORD` | Your keystore password from Step 1 |
| `KEY_PASSWORD` | Your key password from Step 1 (same if you pressed Enter) |

### Optional: Consistent Debug Key Across Machines
Debug APKs are signed deterministically at every layer, in this order:

1. **`DEBUG_KEYSTORE_BASE64` secret** (if set) — always wins.
2. **Committed fallback keystore** `engine/keys/quantanium-debug.keystore` (password `android`, alias `androiddebugkey`, 30-year validity). This file is public on purpose: it is a *debug* key for the `com.quantanium.browser.debug` package only, and committing it guarantees debug APKs stay installable over each other even when the secret is missing. The **release** keystore must never be committed.
3. Random per-runner generation — last resort; the build log prints a loud warning when this happens.

If you already set `DEBUG_KEYSTORE_BASE64` (the repository does), step 1 applies and nothing changes.

---

## Step 4 — Verify Your Signed APK Anytime

To check the SHA-256 fingerprint of any signed APK:

```bash
apksigner verify --print-certs Quantanium-release.apk
```

Every future release of Quantanium will show the exact same SHA-256 certificate digest!

### Debug APK certificate history (for install-conflict diagnosis)

Android refuses an in-place update when the new APK is signed with a different key. Quantanium debug builds have used exactly two keys:

| Builds from | Certificate SHA-256 |
| --- | --- |
| 2026-12-09 onward (`f69df813…`) | `f69df813250726beb5f621905e35c37f1ec5826749cb9d4e6857f5e4de430f2f` |
| up to 2026-12-08 (`4f37da41…`) | `4f37da4110cc45696b8e779ed8cd977a7c3d868b7ed93b2b4601f19a2e3e58af` |
| committed fallback keystore (only if the secret is ever removed) | `1259a88174cd8a88b075029e81fddbc30c248e00bdd2faa1436df0137f3f8460` |

If installing a new APK reports a signature conflict and your installed build predates 2026-12-09, uninstall the old app **once**; every build after that installs cleanly over the previous one.
