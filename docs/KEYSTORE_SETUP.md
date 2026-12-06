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
Debug APKs work out of the box without any secrets. However, if you want **Debug APKs** built on GitHub Actions to also share the exact same key every time (instead of a freshly generated runner `debug.keystore`):

1. Generate a reusable debug keystore once:
   ```bash
   keytool -genkeypair -v -keystore debug.keystore -alias androiddebugkey \
     -storepass android -keypass android -keyalg RSA -keysize 2048 -validity 10000 \
     -dname "CN=Android Debug,O=Android,C=US"
   ```
2. Convert `debug.keystore` to Base64 and add it as an optional GitHub Secret named `DEBUG_KEYSTORE_BASE64`.

---

## Step 4 — Verify Your Signed APK Anytime

To check the SHA-256 fingerprint of any signed APK:

```bash
apksigner verify --print-certs Quantanium-release.apk
```

Every future release of Quantanium will show the exact same SHA-256 certificate digest!
