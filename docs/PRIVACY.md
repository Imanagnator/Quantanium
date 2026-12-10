# Quantanium Privacy Policy

Quantanium ships **zero telemetry**:

- No analytics SDKs
- No crash reporting SDKs
- No advertising SDKs or tracking pixels
- No proprietary account or custom sync servers

## Network Requests

Quantanium only performs network requests initiated by your browsing or installed extensions:

- Pages and media you visit inside Chromium tabs.
- Search queries submitted to your selected search engine (`DuckDuckGo` by default; configurable to `Google`, `Brave`, `Startpage`, `Bing`, `Wikipedia`, or `GitHub`).
- Extension store installations or updates you trigger from Chrome Web Store, Opera Add-ons, or Microsoft Edge Add-ons.

## On-Device Storage

- **Browser profiles, history, cookies, and downloads:** Managed natively by Chromium 159 (`com.quantanium.browser` / `com.quantanium.browser.debug`) and clearable via `chrome://settings`, `chrome://history`, and `chrome://downloads`.
- **Speed Dial, Bookmarks, Theme & Search Preference (`UiPrefs` / `BookmarkStore`):** Stored strictly on-device in app-private `SharedPreferences` (`quantanium_ui_prefs`) and optionally exported by you as standard Netscape HTML via Android's Storage Access Framework picker.
