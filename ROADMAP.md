# Quantanium Roadmap

- **Phase 1 — Foundation, Docs, CI/CD & Memory Vault (COMPLETED - v1.0.0)**
  - Project identity, custom adaptive icon, M3 dark theme, bundled typography.
  - Full GitHub repo scaffolding, GPLv3 + NOTICE, contributor/security docs, keystore guide.
  - GitHub Actions workflows for Debug + consistently signed Release APKs + Unit/Lint checks.
  - Deep engineering study of `aerium-browser-core`.
- **Phase 2 — Core Browser Engine & API/Bridge Contract (NEXT)**
  - Introduce clean API/Bridge interfaces inspired by `aerium-browser-core` (`TabsApi`, `NavigationApi`, `PrefsApi`, `SitesApi`, `BrowsingDataApi`).
  - Implement Android browser shell (multi-tab management, address/omnibox bar, progress indicator, downloads, bookmarks/history).
- **Phase 3 — Privacy Shield & Hardening**
  - URL tracking parameter cleaner on share/copy, strict cookie/site isolation controls, anti-fingerprinting toggles, zero-telemetry defaults.
- **Phase 4 — Release Automation & Verification**
  - Configure Tamal Mitra permanent upload keystore in GitHub Secrets, tag `v1.0.0`, add automated APK scanner & release checksum verification.
