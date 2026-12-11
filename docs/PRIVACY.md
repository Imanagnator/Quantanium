# Quantanium Privacy Policy

Quantanium ships **zero telemetry**:

- No analytics SDKs
- No crash reporting SDKs
- No advertising SDKs or tracking pixels
- No proprietary account or custom sync servers

## Network Requests

Quantanium only performs network requests initiated by your browsing or installed extensions:

- Pages and media you visit inside Chromium tabs.
- Search queries submitted to your selected search engine inside Chromium Settings.
- Extension store installations or updates you trigger from Chrome Web Store, Opera Add-ons, or Microsoft Edge Add-ons.

## On-Device Storage

- **Browser profiles, history, bookmarks, settings, cookies, and downloads:** Managed natively by Chromium 159 (`com.quantanium.browser` / `com.quantanium.browser.debug`) and clearable via `chrome://settings`, `chrome://history`, and `chrome://downloads`.
- **Manual `.crx` / `.zip` extension packages (`ExtensionFilePickerFragment`):** Picked via Android's zero-permission Storage Access Framework (`Intent.ACTION_OPEN_DOCUMENT`), copied briefly to app cache for Chromium's installer, and deleted immediately once installation finishes or cancels.
