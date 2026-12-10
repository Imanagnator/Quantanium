# Quantanium Privacy Policy (UI shell)

Zero telemetry. The app contains:

- No analytics SDKs
- No crash reporting SDKs
- No tracking pixels, no advertising SDKs
- No account, no sync, no servers of our own

## Network requests the app can make, and why

| Request | When | Default |
| --- | --- | --- |
| Pages you navigate to | Only when you browse | On (that is what a browser does) |
| `https://<site>/favicon.ico` | Speed dial tile rendering | On, cached locally on the device |
| DuckDuckGo autocomplete (`duckduckgo.com/ac`) | Only while typing, only if enabled | **Off** (Settings > Search) |
| StevenBlack hosts file (raw.githubusercontent.com) | Only on "Update filter lists" | **Off** (user-triggered) |

## What is stored, and where

- History: SQLite database in app-private storage. Clearable (Settings or History screen).
- Bookmarks / speed dial: JSON in app-private storage.
- Downloads: system Downloads folder via the platform DownloadManager (or
  `Downloads/Quantanium` on Android 10+, or app storage on Android 8-9 for blob files).
- Cookies/site data: standard WebView storage, clearable in Settings.
- Nothing leaves the device except the requests listed in the table above.
