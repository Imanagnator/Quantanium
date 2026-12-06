# Quantanium — Secret Project Memory Vault

**Maintainer:** Tamal Mitra (`t.9883693046@gmail.com`)
**Primary Repo:** `https://github.com/Imanagnator/Quantanium`
**Android Application ID:** `com.aistudio.quantanium.qxtrmv` *(immutable after initial setup)*
**Kotlin/Android Namespace:** `com.example`
**Current Version:** `1.0.0` (`VERSION_CODE=1` in `version.properties`)
**License:** GNU GPLv3 (`LICENSE`, `NOTICE`)

## Non-Negotiable Continuity Rules
1. **No Feature Downgrades:** Every capability listed in `FEATURE_LOCK.json` and `FEATURE_LOCK.md` MUST remain present or be upgraded in all future versions.
2. **Consistent Signing Key:** NEVER use random keys for release APKs. Release builds always sign via `UPLOAD_KEYSTORE_BASE64`, `STORE_PASSWORD`, and `KEY_PASSWORD` (`alias: upload`) in `app/build.gradle.kts`.
3. **Dual APK Builds:** CI (`build.yml`) always builds BOTH Debug (`assembleDebug`) and Release (`assembleRelease`) APKs with `SHA256SUMS.txt`.
4. **Version Control Discipline:** Bump `VERSION_CODE` and `VERSION_NAME` in `version.properties` and update `CHANGELOG.md` before every release tag `vX.Y.Z`.
5. **Secret Hygiene:** NEVER commit `.jks`, `.keystore`, `.env`, PATs, or `public/assets/aistudio/` into any branch.
6. **Git Push Cooldown:** Wait 20-30 seconds between consecutive `git push` commands.
