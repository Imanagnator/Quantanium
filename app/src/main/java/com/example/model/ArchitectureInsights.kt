package com.example.model

enum class InsightCategory(val label: String) {
  ALL("All"),
  CI("CI / Builds"),
  ENGINE("Engine"),
  PRIVACY("Privacy"),
}

data class ArchitectureInsight(
  val id: String,
  val title: String,
  val category: InsightCategory,
  val summary: String,
  val technicalDetails: List<String>,
)

object QuantaniumKnowledgeBase {
  val insights: List<ArchitectureInsight> = listOf(
    ArchitectureInsight(
      id = "siso_checkpoint",
      title = "24-Stage Siso Checkpointed CI",
      category = InsightCategory.CI,
      summary = "Splits massive multi-hour Chromium compiles across 350-minute GitHub runner stages without losing incremental progress.",
      technicalDetails = listOf(
        "Packs artifacts with tar --format=posix and --pax-option='delete=atime,delete=ctime' to preserve nanosecond mtimes required by .siso_fs_state.",
        "Preserves .siso_fs_state.journal and waits up to 4 minutes after SIGINT so siso flushes incremental state cleanly.",
        "Alternates two checkpoint artifact slots (slot & slot-b) and retires the older slot only after upload succeeds.",
      ),
    ),
    ArchitectureInsight(
      id = "runner_watchdog",
      title = "Disk & ThinLTO Memory Watchdog",
      category = InsightCategory.CI,
      summary = "Prevents silent GitHub runner kills caused by root disk exhaustion or ThinLTO linker memory spikes.",
      technicalDetails = listOf(
        "Reserves 16 GB root + 6 GB swap via maximize-build-space and moves vpython/cipd/tmpdir caches onto the large build mount.",
        "Polls root disk every 120s; below 4 GB cleans apt/toolcache, below 2 GB sends SIGINT to trigger an early clean checkpoint.",
        "Dumps early diagnostics and siso_output at the very end of the job so tail-only CI logs capture exact compiler errors.",
      ),
    ),
    ArchitectureInsight(
      id = "api_bridge",
      title = "Core / UI API-Bridge Decoupling",
      category = InsightCategory.ENGINE,
      summary = "Separates Chromium patches & JNI bridges from the Android UI layer via explicit Java API contracts.",
      technicalDetails = listOf(
        "Defines pure Java contracts (TabsApi, NavigationApi, ExtensionsApi, SettingsApi, UiProvider) in api/.",
        "Wires native Chromium hooks (bridge/native/extensions_bridge.cc) and Java implementations behind CoreImpl.",
        "Uses refresh.py pristine caching and git am -3 patches so upstream Chromium versions upgrade cleanly.",
      ),
    ),
    ArchitectureInsight(
      id = "desktop_ext_devtools",
      title = "Desktop Extensions & DevTools on Phones",
      category = InsightCategory.ENGINE,
      summary = "Unlocks desktop Chrome extensions and full DevTools directly on Android phone form factors.",
      technicalDetails = listOf(
        "Enables is_desktop_android = true in args.gn plus patches keeping extension processes alive in foreground.",
        "Allows off-store CRX installs from trusted catalogues (Edge, Opera, GitHub) and unpacked device storage loading.",
        "Removes tablet-only gate in DevToolsWindowAndroid and enables AndroidDevToolsFrontend by default.",
      ),
    ),
    ArchitectureInsight(
      id = "privacy_defaults",
      title = "Zero-Google & Anti-Fingerprinting Defaults",
      category = InsightCategory.PRIVACY,
      summary = "Hardens Chromium flags, prefs, and build outputs against telemetry, promos, and browser fingerprinting.",
      technicalDetails = listOf(
        "Enables strict site isolation, origin-keyed processes, and network-partitioned HTTP/code caches.",
        "Disables Google promos, Topics, ConversionMeasurement, OptimizationHints, Autofill server calls, and reporting.",
        "Adds canvas readback/layout noise, clears window.name cross-site, strips link tracking params, and runs Exodus/Google scans in CI.",
      ),
    ),
    ArchitectureInsight(
      id = "deterministic_release",
      title = "Deterministic Signing & Debug Symbols",
      category = InsightCategory.CI,
      summary = "Produces reproducible signed APKs/AABs while keeping crash symbolication artifacts separate.",
      technicalDetails = listOf(
        "Derives monotonically increasing versionCode from build number and CI run number.",
        "Archives R8 mapping and zstd-compressed unstripped libchrome.so separately from public release APKs.",
        "Computes SHA256SUMS.txt and SLSA build provenance attestations during release publishing.",
      ),
    ),
  )
}
