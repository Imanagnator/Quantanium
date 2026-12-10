# Quantanium UI Design (Opera-inspired, original implementation)

Version 1.1 - the browser shell phase with live engine hand-off. The shell renders
with Android WebView today; when the compiled Quantanium Chromium 159.0.8154.58
engine APK is installed on the same device, navigations can be handed off to it
through `core/EngineLink` behind the same `Tab`/`TabManager` seam.

## Research: what Opera for Android does (sources consulted)

- Opera press/blog: Opera 89 introduced the full tab-management redesign - tab gallery
  opened from the tab counter in the toolbar, with **carousel, grid and list layouts**
  (blogs.opera.com/mobile/2025/05, press.opera.com 2025-05-06).
- Opera's settings/help pages confirm: bottom toolbar with menu / address field / tab
  counter, Speed Dial start grid, opt-in ad blocker with EasyList-based content filters,
  night mode, download manager, free VPN, cookie-dialog blocker, haptic feedback
  (help.opera.com/en/mobileios/settings).
- Community/forum threads confirm interaction details: swipe the bottom bar to switch
  tabs, "paste and go" in the address field, grid vs list tab-layout debates
  (forums.opera.com).

Design rule (same as the spec): recreate the interaction patterns with original
icons, colors and wording. No Opera marks, assets or text.

## What Quantanium takes (and improves)

| Opera pattern | Quantanium implementation |
| --- | --- |
| Bottom-first toolbar | `[back][forward][omnibox pill][tab count][Q menu]`, 60dp, auto-hides on scroll (toggle in settings) |
| Omnibox pill | Lock/globe security icon, inline reload, "paste and go" chip, local history + bookmark suggestions, opt-in DuckDuckGo suggestions (off by default) |
| Tab gallery | Grid (2-col) and list layouts, live screenshots, swipe-to-close with undo, recently-closed (25), tab search, normal/private segmented switch, tab counter badge |
| Menu | Bottom sheet: 6 quick toggles (ad blocker, night mode, desktop site, text size, find, save page) + 12 actions |
| Speed Dial | 4-column grid, real site favicons fetched directly from each site (cached on device), add/edit/remove tiles |
| Downloads | Real DownloadManager integration with progress UI, open/share/re-download/delete, "download from URL" button, blob/data-URL support via injected fetch bridge |
| Media player | Built-in video player (surface + MediaController, PiP) and audio player (seek, speed 0.5x-2x) for downloaded media |
| Night mode | App theme System/Light/Dark/AMOLED + algorithmic darkening of web content |
| Ad blocker | Host-based blocker (seeded curated list from MIT-licensed StevenBlack hosts), opt-in upstream list update, live blocked counter |
| Private tabs | Separate tab set, no history writes, no session persistence, third-party cookies blocked, session cookies cleared on last private tab close |

## Visual tokens

- Primary "Quantum Violet" `#6C4DFF`, secondary aqua `#19C2D8`
- Light bg `#F7F7FB` / surface `#FFFFFF`; dark bg `#0E0F13` / surface `#1A1C22`; AMOLED `#000000`
- Text `#14151A` (light) / `#F2F3F7` (dark), secondary `#5F6370` / `#A3A8B8`
- Omnibox pill: 42dp, 20dp radius; bottom bar 60dp; cards 16dp radius
- Material 3 components (Material Components 1.11), DayNight themes

## Architecture (Java, engine-decoupled)

```
MainActivity (UI orchestration, Tab.Host callbacks)
   |
TabManager  -- normal/private lists, active tab, LRU suspend (max 6 live WebViews),
   |            recently closed, session persistence (JSON, normal tabs only)
Tab         -- THE ENGINE SEAM: owns the WebView (in-shell rendering);
   |            navigation, UA/zoom/night settings, adblock interception, blob bridge
EngineLink  -- engine APK detection (com.quantanium.browser.debug side-by-side,
   |            com.quantanium.browser release slot) and ACTION_VIEW hand-off;
   |            commitUrl/onNewWindow/handleIntent route through it when the
   |            "Open new tabs in the engine" setting is on, plus an explicit
   |            "Open in engine" O-menu action that bypasses the switch
DownloadHelper / AdblockEngine / HistoryStore / BookmarkStore / SpeedDialStore
```

Every engine-facing call goes through `Tab` methods (`navigate`, `reload`,
`setDesktop`, `applyNight`, `applyZoom`, `suspend`, `resume`). Swapping the WebView
implementation for the Quantanium engine embedder touches exactly one class.

## Honest constraints (unchanged from the spec, Section 0.2)

1. **Desktop Chrome extensions cannot run on Android WebView.** WebView is a reduced
   process model with no extension subsystem. That is why the engine exists: the
   Quantanium Chromium fork compiles `//extensions` + `//chrome/browser/extensions`
   for Android and ships as an APK (debug id `com.quantanium.browser.debug`, release
   id `com.quantanium.browser`). While that APK is installed, the shell routes
   navigations to it (`EngineLink`), and the engine renders with the desktop
   Chromium stack, its extension subsystem and the Quantanium dock injected into
   its own UI (`engine/ui/QuantaniumUiProvider`). What cross-APK integration can
   NOT do: call the engine's in-process `QuantaniumCore` bridge (it lives inside
   the engine's process), share cookies/history with engine tabs, or load the
   Chromium library into the shell's process - a joint embedder build would be
   required for that, and it is honestly out of scope here.
2. Private-tab cookie isolation is limited by the platform WebView (one cookie store
   per app). Quantanium does what is possible: no history, no persistence, blocked
   third-party cookies, session-cookie wipe on private exit.
3. `usesCleartextTraffic="true"` is set because real browsers must open http:// sites;
   mixed content inside pages stays blocked, and the optional HTTPS-only setting
   upgrades plain-http navigations.
