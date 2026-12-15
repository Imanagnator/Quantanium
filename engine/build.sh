#!/usr/bin/env bash
# Copyright (C) 2026 Tamal Mitra
# SPDX-License-Identifier: GPL-3.0-only
#
# Quantanium Chromium Engine build driver.
# Designed for multi-stage checkpointed CI runners as well as local builds.

set -euo pipefail

SCRIPT_DIR=$(realpath "$(dirname "$0")")
export SCRIPT_DIR

# shellcheck disable=SC1091
source "$SCRIPT_DIR/lib.sh"

trap cleanup_keys EXIT

ENGINE_BUILD_MODE="${ENGINE_BUILD_MODE:-release}"
QUANTANIUM_TARGET_CPU="${QUANTANIUM_TARGET_CPU:-arm64}"
QUANTANIUM_KIND="${QUANTANIUM_KIND:-apk}"
QUANTANIUM_CHECKPOINT_BUDGET_MIN="${QUANTANIUM_CHECKPOINT_BUDGET_MIN:-250}"
QUANTANIUM_SLICE_RATIO="${QUANTANIUM_SLICE_RATIO:-50}"

case "$ENGINE_BUILD_MODE" in
    release) prepare_release_keys ;;
    debug)   prepare_debug_keys ;;
    *)
        echo "[quantanium] FATAL: invalid ENGINE_BUILD_MODE=$ENGINE_BUILD_MODE (expected release|debug)" >&2
        exit 1
        ;;
esac

case "$QUANTANIUM_TARGET_CPU" in
    arm64) ABI_DIGIT="1" ;;
    x64)   ABI_DIGIT="2" ;;
    *)
        echo "[quantanium] FATAL: invalid QUANTANIUM_TARGET_CPU=$QUANTANIUM_TARGET_CPU (expected arm64|x64)" >&2
        exit 1
        ;;
esac

case "$QUANTANIUM_KIND" in
    apk)    GN_TARGET="chrome_public_apk" ; ARTIFACT_EXT="apk" ;;
    bundle) GN_TARGET="chrome_public_bundle" ; ARTIFACT_EXT="aab" ;;
    *)
        echo "[quantanium] FATAL: invalid QUANTANIUM_KIND=$QUANTANIUM_KIND (expected apk|bundle)" >&2
        exit 1
        ;;
esac

CHROMIUM_PIN=$(tr -d '[:space:]' < "$SCRIPT_DIR/chromium.pin")
if [ -z "$CHROMIUM_PIN" ]; then
    echo "[quantanium] FATAL: engine/chromium.pin is empty" >&2
    exit 1
fi

CHROMIUM_ROOT="${QUANTANIUM_CHROMIUM_ROOT:-$SCRIPT_DIR/chromium}"
SRC_DIR="$CHROMIUM_ROOT/src"
CACHE_DIR="$CHROMIUM_ROOT/.quantanium-pristine"
RELEASE_DIR="$CHROMIUM_ROOT/release"
DIAG_DIR="$CHROMIUM_ROOT/diag"
DEPOT_TOOLS_DIR="$CHROMIUM_ROOT/depot_tools"

mkdir -p "$CHROMIUM_ROOT" "$CHROMIUM_ROOT/.vpython" "$CHROMIUM_ROOT/.cipd" \
         "$CHROMIUM_ROOT/.tmp" "$CHROMIUM_ROOT/.cache" "$RELEASE_DIR" "$DIAG_DIR"

# Remove any compile-ok.mark carried over inside a restored checkpoint BEFORE
# patch refresh / gn gen / compilation so an early deterministic failure can
# never be misclassified by Auto-Resume as a packaging failure.
rm -f "$DIAG_DIR/compile-ok.mark"

export VPYTHON_VIRTUALENV_ROOT="$CHROMIUM_ROOT/.vpython"
export CIPD_CACHE_DIR="$CHROMIUM_ROOT/.cipd"
export TMPDIR="$CHROMIUM_ROOT/.tmp"
export XDG_CACHE_HOME="$CHROMIUM_ROOT/.cache"
export DEPOT_TOOLS_UPDATE=0
export GCLIENT_PY3=1

ensure_depot_tools() {
    if [ ! -d "$DEPOT_TOOLS_DIR" ]; then
        echo "[quantanium] cloning depot_tools into $DEPOT_TOOLS_DIR"
        git clone --depth 1 https://chromium.googlesource.com/chromium/tools/depot_tools.git "$DEPOT_TOOLS_DIR"
    fi
    export PATH="$DEPOT_TOOLS_DIR:$PATH"
    "$DEPOT_TOOLS_DIR/ensure_bootstrap"
}

load_quantanium_version() {
    local vfile="$SCRIPT_DIR/../version.properties"
    QUANTANIUM_BUILD_CODE=1
    local prop_name="1.0.0"
    if [ -f "$vfile" ]; then
        # shellcheck disable=SC1090
        source "$vfile"
        QUANTANIUM_BUILD_CODE="${VERSION_CODE:-1}"
        prop_name="${VERSION_NAME:-1.0.0}"
    fi
    QUANTANIUM_VERSION="${QUANTANIUM_VERSION:-$prop_name}"
}

load_quantanium_version

compute_apk_version_code() {
    # Advances monotonically above Chromium's 159.0.8154.58 default (815405874)
    # whenever QUANTANIUM_BUILD_CODE, GITHUB_RUN_NUMBER, or CHROMIUM_PIN changes,
    # ensuring Android/HyperOS package installers perform clean in-place updates.
    local major minor build patch seq run_num abi_offset base
    IFS='.' read -r major minor build patch <<< "$CHROMIUM_PIN"
    build=$((10#${build:-8154}))
    patch=$((10#${patch:-0}))
    run_num=$((10#${GITHUB_RUN_NUMBER:-0}))
    seq=$(( QUANTANIUM_BUILD_CODE + run_num ))
    if [ "$seq" -gt 499 ]; then
        seq=499
    fi
    abi_offset=$(( ABI_DIGIT - 1 ))
    base=$(( 900000000 + (build - 8000) * 250000 + patch * 1000 ))
    echo $(( base + seq * 2 + abi_offset ))
}

QUANTANIUM_APK_VERSION_CODE=$(compute_apk_version_code)

# Stamp the Quantanium build tag into the Settings > About attribution string.
# The APK manifest versionName MUST stay the exact upstream engine version:
# on Android version_info::GetVersion() parses it with base::Version, and the
# User-Agent product token ("Chrome/<versionName>"), the reduced-UA major
# version and the UA-CH brand versions all derive from it. b12/b13 shipped
# versionName "1.1.5 (b13)", which base::Version rejects - every launch then
# CHECK-aborted inside initializeFeatureList before any UI existed (see
# patch 0023). The per-build tag therefore lives ONLY in this Java-side
# attribution row (patch 0015 adds it). The substitution is idempotent across
# resumed builds and never touches version plumbing.
stamp_quantanium_build_tag() {
    local grd="$SRC_DIR/chrome/browser/ui/android/strings/android_chrome_strings.grd"
    if [ ! -f "$grd" ]; then
        echo "[quantanium] WARNING: about strings missing, build tag not stamped: $grd" >&2
        return 0
    fi
    QUANTANIUM_BUILD_TAG="$QUANTANIUM_VERSION (b$QUANTANIUM_BUILD_CODE)" \
    python3 - "$grd" <<'PYEOF'
import os, re, sys

grd = sys.argv[1]
tag = os.environ["QUANTANIUM_BUILD_TAG"]
text = open(grd, encoding="utf-8").read()
new_line = ("        Created by Tamal Mitra \u2022 Quantanium " + tag
            + " \u2022 Licensed under GNU GPL-3.0-only (Section 7 attribution preserved)")
pattern = re.compile(
    r'(<message name="IDS_QUANTANIUM_ABOUT_SUMMARY"[^>]*>)\n(.*?)\n( *</message>)',
    re.S,
)
new_text, n = pattern.subn(
    lambda m: m.group(1) + "\n" + new_line + "\n" + m.group(3), text)
if n != 1:
    sys.exit(f"FATAL: IDS_QUANTANIUM_ABOUT_SUMMARY matched {n} times in {grd}")
open(grd, "w", encoding="utf-8").write(new_text)
print(f"[quantanium] stamped build tag {tag!r} into the About attribution string")
PYEOF
}

write_gn_args() {
    local out_args="$SRC_DIR/out/Default/args.gn"
    local tmp_args="$CHROMIUM_ROOT/.tmp/args.gn.new"

    mkdir -p "$SRC_DIR/out/Default"
    cp "$SCRIPT_DIR/args.gn" "$tmp_args"

    if [ "$ENGINE_BUILD_MODE" = "debug" ]; then
        echo "" >> "$tmp_args"
        cat "$SCRIPT_DIR/args.debug.gn" >> "$tmp_args"
    fi

    sed -i "s/^target_cpu = .*/target_cpu = \"$QUANTANIUM_TARGET_CPU\"/" "$tmp_args"
    {
        echo ""
        echo "# Generated per-build metadata (Quantanium v${QUANTANIUM_VERSION} b${QUANTANIUM_BUILD_CODE})"
        echo "android_channel = \"$([ "$ENGINE_BUILD_MODE" = "debug" ] && echo dev || echo stable)\""
        echo "quantanium_version_code = \"${QUANTANIUM_APK_VERSION_CODE}\""
        # Patch 0024 decouples version_info::GetVersionNumber() (which now
        # returns Chromium's compiled PRODUCT_VERSION = 159.0.8154.58) from
        # apk_info::package_version_name(), while AboutSettingsBridge reads
        # package_version_name() directly. Setting quantanium_version_name to
        # the clean 3-part SemVer QUANTANIUM_VERSION lets Android App Info and
        # Settings > About display Quantanium 1.1.6 while User-Agent,
        # Sec-CH-UA, chrome://version, and Extensions see 159.0.8154.58.
        echo "quantanium_version_name = \"${QUANTANIUM_VERSION}\""
    } >> "$tmp_args"

    if [ ! -f "$out_args" ] || ! cmp -s "$tmp_args" "$out_args"; then
        cp "$tmp_args" "$out_args"
        rm -f "$tmp_args"
        return 0
    fi
    rm -f "$tmp_args"
    return 1
}

ensure_depot_tools

# Guard against silently resuming a tree built from an older Chromium pin:
# src/.git is deleted after the fresh stage (see below), so the only reliable
# record of which pin produced this tree is a marker file inside src/. When
# the pin changes (upgrade watcher bumps chromium.pin), discard the tree and
# take the fresh path instead of building the OLD version with a NEW name.
PIN_FILE="$SRC_DIR/.quantanium-pin"
if [ -f "$SRC_DIR/BUILD.gn" ] && [ -f "$PIN_FILE" ] \
        && [ "$(tr -d '[:space:]' < "$PIN_FILE")" != "$CHROMIUM_PIN" ]; then
    echo "[quantanium] chromium.pin changed to $CHROMIUM_PIN; discarding tree built from $(tr -d '[:space:]' < "$PIN_FILE")"
    rm -rf "$SRC_DIR" "$CACHE_DIR"
fi

if [ ! -f "$SRC_DIR/BUILD.gn" ]; then
    echo "[quantanium] fresh Chromium checkout for tag $CHROMIUM_PIN"
    rm -rf "$SRC_DIR"
    for clone_attempt in 1 2 3; do
        if git clone --depth 1 --branch "$CHROMIUM_PIN" \
            https://chromium.googlesource.com/chromium/src.git "$SRC_DIR"; then
            break
        fi
        rm -rf "$SRC_DIR"
        if [ "$clone_attempt" -ge 3 ]; then
            echo "[quantanium] FATAL: chromium clone failed after 3 attempts" >&2
            exit 1
        fi
        echo "[quantanium] chromium clone failed (attempt $clone_attempt); retrying in 30s"
        sleep 30
    done
    echo "$CHROMIUM_PIN" > "$PIN_FILE"

    cat > "$CHROMIUM_ROOT/.gclient" <<'EOF'
solutions = [
  {
    "name": "src",
    "url": "https://chromium.googlesource.com/chromium/src.git",
    "managed": False,
    "custom_deps": {},
    "custom_vars": {
      "checkout_pgo_profiles": True,
      "checkout_android_prebuilts_build_tools": True,
      "checkout_telemetry_dependencies": False,
    },
  },
]
target_os = ["android"]
EOF

    (
        cd "$CHROMIUM_ROOT"
        gclient sync -D --no-history --nohooks
    )

    (
        cd "$SRC_DIR"
        gclient runhooks
        rm -rf third_party/angle/third_party/VK-GL-CTS/
        # (host build dependencies are installed for EVERY stage further
        # below - not just the fresh path)
        python3 "$SCRIPT_DIR/refresh.py" save \
            --src "$SRC_DIR" --cache "$CACHE_DIR" "$SCRIPT_DIR/patches"

        # Apply Quantanium API, Bridge, Defaults, and Chromium patches
        # shellcheck disable=SC1091
        source "$SCRIPT_DIR/apply.sh"

        python3 "$SCRIPT_DIR/tools/google_scan.py" \
            --src "$SRC_DIR" --known "$SCRIPT_DIR/tools/google_known.txt"
    )

    write_gn_args || true
    stamp_quantanium_build_tag
    (cd "$SRC_DIR" && gn gen out/Default)

    # Drop massive upstream .git history once patches and pristine snapshots are saved
    rm -rf "$SRC_DIR/.git"
else
    echo "[quantanium] resuming Chromium build in $SRC_DIR"
    python3 "$SCRIPT_DIR/refresh.py" copy --label api "$SCRIPT_DIR/api" "$SRC_DIR/quantanium/api"
    python3 "$SCRIPT_DIR/refresh.py" copy --label bridge "$SCRIPT_DIR/bridge" "$SRC_DIR/quantanium/bridge"
    python3 "$SCRIPT_DIR/refresh.py" copy --label defaults "$SCRIPT_DIR/defaults" "$SRC_DIR/quantanium/defaults"
    python3 "$SCRIPT_DIR/refresh.py" copy --label ui "$SCRIPT_DIR/ui" "$SRC_DIR/quantanium/ui"
    # Always use idempotent repair-capable ensure on resume: a checkpoint's
    # .quantanium-pristine cache may predate newly added patches (e.g.
    # 0024-0030 on a b15 checkpoint), in which case cmd_refresh would seed
    # already-patched live files as "pristine" and crash applying them twice.
    python3 "$SCRIPT_DIR/refresh.py" ensure \
        --src "$SRC_DIR" \
        --cache "$CACHE_DIR" \
        --diag-dir "$CHROMIUM_ROOT/diag" \
        --upstream-tag "$(cat "$SCRIPT_DIR/chromium.pin")" \
        "$SCRIPT_DIR/patches"
    stamp_quantanium_build_tag
    if write_gn_args || [ ! -f "$SRC_DIR/out/Default/build.ninja" ]; then
        (cd "$SRC_DIR" && gn gen out/Default)
    fi
fi

# Host build dependencies must exist on EVERY stage: each stage runs on a
# fresh runner, and the resume path used to skip install-build-deps entirely,
# which can fail a resumed compile on a missing host package. Aerium runs
# this unconditionally for the same reason. The apt residue must be removed
# right after - the root filesystem is only a small reserve.
if [ -x "$SRC_DIR/build/install-build-deps.sh" ]; then
    sudo "$SRC_DIR/build/install-build-deps.sh" --no-prompt --unsupported || true
    sudo apt-get clean >/dev/null 2>&1 || true
    sudo rm -rf /var/lib/apt/lists/* 2>/dev/null || true
fi

df -h / "$CHROMIUM_ROOT" || true

# Determine parallel jobs conservatively for memory stability (LTO/Blink links are RAM-heavy)
MEM_GB=$(awk '/MemTotal/ {printf "%d", $2/1024/1024}' /proc/meminfo)
CPU_CORES=$(nproc)
if [ "$MEM_GB" -le 18 ]; then
    JOBS=2
elif [ "$CPU_CORES" -gt 4 ]; then
    JOBS=4
else
    JOBS="$CPU_CORES"
fi
echo "[quantanium] host RAM=${MEM_GB}GB CPU=${CPU_CORES} -> autoninja -j${JOBS} target=${GN_TARGET}"

# Resource watchdog. Run #47675841846 died because the BUILD volume (the LVM
# under $CHROMIUM_ROOT) filled up while the checkpoint archive was being
# written - and this watchdog only ever looked at root /. It now watches BOTH
# filesystems: root still gets cleanup + a graceful stop at 2GB, and the
# build volume stops the compile gracefully once free space approaches what
# the checkpoint archive needs (QUANTANIUM_PACK_RESERVE_MB), so packing always
# has room instead of dying inside zstd.
DISK_STOP_FLAG="$CHROMIUM_ROOT/.tmp/disk_pause.flag"
rm -f "$DISK_STOP_FLAG"
NINJA_PID_FILE="$CHROMIUM_ROOT/.tmp/autoninja.pid"
rm -f "$NINJA_PID_FILE"
# A compile-ok.mark from a PREVIOUS attempt must never leak into this one.
# diag/ lives inside the checkpoint tree, so a restored checkpoint carries the
# mark of the last SUCCESSFUL compile; on a compile failure the stage action
# copies diag/* into the build-error bundle and auto-resume then misreads the
# deterministic compile error as a resumable packaging failure and restarts
# forever (commit 7f32133 looped 3x on runs 49062836897/49065245708/49068386144
# exactly this way). The mark is re-written further below ONLY after THIS
# attempt's autoninja exits 0.
rm -f "$DIAG_DIR/compile-ok.mark"
PACK_RESERVE_MB="${QUANTANIUM_PACK_RESERVE_MB:-27000}"

graceful_compile_stop() {
    touch "$DISK_STOP_FLAG"
    local pid
    pid=$(cat "$NINJA_PID_FILE" 2>/dev/null || true)
    if [ -n "$pid" ] && kill -0 "$pid" 2>/dev/null; then
        kill -INT "-$pid" 2>/dev/null || kill -INT "$pid" 2>/dev/null || true
    fi
}

quantanium_sample_resources() {
    local diag_log="$DIAG_DIR/stage-resources.txt"
    local root_avail_mb build_avail_mb
    while true; do
        root_avail_mb=$(df -Pm / | awk 'NR==2 {print $4}')
        build_avail_mb=$(df -Pm "$CHROMIUM_ROOT" | awk 'NR==2 {print $4}')
        {
            echo "=== $(date -u +%Y-%m-%dT%H:%M:%SZ) root_free=${root_avail_mb}MB build_free=${build_avail_mb}MB ==="
            free -m | head -n 3
        } >> "$diag_log"
        echo "[quantanium] resources: root=${root_avail_mb}MB build=${build_avail_mb}MB free"

        if [ "$root_avail_mb" -lt 4096 ]; then
            echo "[quantanium] WARNING: root free ${root_avail_mb}MB < 4GB, pruning apt/tmp" >> "$diag_log"
            sudo apt-get clean >/dev/null 2>&1 || true
            sudo rm -rf /var/lib/apt/lists/* >/dev/null 2>&1 || true
            rm -rf /tmp/pip-* /root/.cache/pip >/dev/null 2>&1 || true
        fi

        if [ "$build_avail_mb" -lt "$PACK_RESERVE_MB" ] && [ -f "$NINJA_PID_FILE" ]; then
            echo "[quantanium] CRITICAL: build volume free ${build_avail_mb}MB < ${PACK_RESERVE_MB}MB checkpoint reserve" >> "$diag_log"
            echo "[quantanium] CRITICAL: build volume free ${build_avail_mb}MB < ${PACK_RESERVE_MB}MB checkpoint reserve; stopping compile early so the checkpoint fits"
            graceful_compile_stop
            break
        fi

        root_avail_mb=$(df -Pm / | awk 'NR==2 {print $4}')
        if [ "$root_avail_mb" -lt 2048 ] && [ -f "$NINJA_PID_FILE" ]; then
            echo "[quantanium] CRITICAL: root free ${root_avail_mb}MB < 2GB; signaling graceful checkpoint" >> "$diag_log"
            graceful_compile_stop
            break
        fi
        sleep 30
    done
}

quantanium_sample_resources &
WATCHDOG_PID=$!

wait_for_siso_flush() {
    local waited=0
    while pgrep -x siso >/dev/null 2>&1 && [ "$waited" -lt 240 ]; do
        sleep 2
        waited=$((waited + 2))
    done
    if pgrep -x siso >/dev/null 2>&1; then
        echo "[quantanium] WARNING: siso still running after 240s; forcing termination" >&2
        pkill -9 -x siso || true
    fi
}

run_compile_slice() {
    local slice_min="$1"
    local rc=0
    if [ "$slice_min" -le 0 ]; then
        return 124
    fi
    echo "[quantanium] running autoninja slice (${slice_min}m)..."
    set +e
    (
        cd "$SRC_DIR"
        setsid timeout -s INT -k 5m "${slice_min}m" \
            autoninja -C out/Default -j"$JOBS" "$GN_TARGET" &
        local child=$!
        echo "$child" > "$NINJA_PID_FILE"
        wait "$child"
    )
    rc=$?
    set -e
    rm -f "$NINJA_PID_FILE"
    wait_for_siso_flush
    return "$rc"
}

# QUANTANIUM_SLICE_MIN (set by the stage action) makes build.sh run exactly
# one slice of the given length: the action packs and uploads a mid-stage
# checkpoint between the two slices, so a runner death in the second half
# only costs that half instead of the whole stage.
if [ -n "${QUANTANIUM_SLICE_MIN:-}" ]; then
    SLICE1_MIN="$QUANTANIUM_SLICE_MIN"
    SLICE2_MIN=0
else
    SLICE1_MIN=$(( QUANTANIUM_CHECKPOINT_BUDGET_MIN * QUANTANIUM_SLICE_RATIO / 100 ))
    SLICE2_MIN=$(( QUANTANIUM_CHECKPOINT_BUDGET_MIN - SLICE1_MIN ))
fi

RC=0
if run_compile_slice "$SLICE1_MIN"; then
    RC=0
else
    RC=$?
    if [ "$RC" -eq 124 ] && [ ! -f "$DISK_STOP_FLAG" ] \
            && [ "${QUANTANIUM_MID_STOP:-0}" = "1" ]; then
        echo "[quantanium] mid-stage boundary reached; handing a checkpoint opportunity back to the stage action"
    elif [ "$RC" -eq 124 ] && [ ! -f "$DISK_STOP_FLAG" ] && [ "$SLICE2_MIN" -gt 10 ]; then
        echo "[quantanium] slice 1 reached checkpoint boundary; starting slice 2 (${SLICE2_MIN}m)"
        if run_compile_slice "$SLICE2_MIN"; then
            RC=0
        else
            RC=$?
        fi
    fi
fi

kill "$WATCHDOG_PID" >/dev/null 2>&1 || true
wait "$WATCHDOG_PID" >/dev/null 2>&1 || true

df -h / "$CHROMIUM_ROOT" || true

# Copy Siso output diagnostics for CI summary
if [ -f "$SRC_DIR/out/Default/siso_output" ]; then
    tail -n 200 "$SRC_DIR/out/Default/siso_output" > "$DIAG_DIR/siso_output_tail.txt" || true
fi

if [ -f "$DISK_STOP_FLAG" ] || [ "$RC" -eq 124 ]; then
    echo "[quantanium] graceful checkpoint stop (rc=$RC); build state preserved for next stage."
    exit 0
fi

if [ "$RC" -ne 0 ]; then
    echo "[quantanium] FATAL: autoninja exited with code $RC" >&2
    if [ -f "$DIAG_DIR/siso_output_tail.txt" ]; then
        echo "--- siso_output tail ---" >&2
        cat "$DIAG_DIR/siso_output_tail.txt" >&2
    fi
    exit "$RC"
fi

# Build completed! Verify, sign, archive symbols, and stamp finished.mark
# Mark the compile as clean BEFORE packaging: the stage action copies diag/
# into the build-error bundle and the auto-resume guard uses this file to
# tell a packaging-side failure (resumable) apart from a deterministic
# compile error (not resumable). Run 47978536788 compiled for 53 minutes,
# then died during signing, and was misclassified as deterministic.
touch "$DIAG_DIR/compile-ok.mark"
echo "[quantanium] build target $GN_TARGET finished cleanly; packaging outputs..."
OUT_NAME="Quantanium-v${QUANTANIUM_VERSION}-b${QUANTANIUM_BUILD_CODE}-${QUANTANIUM_TARGET_CPU}-${ENGINE_BUILD_MODE}.${ARTIFACT_EXT}"
OUT_PATH="$RELEASE_DIR/$OUT_NAME"

if [ "$QUANTANIUM_KIND" = "apk" ]; then
    RAW_OUT="$SRC_DIR/out/Default/apks/ChromePublic.apk"
    if [ ! -f "$RAW_OUT" ]; then
        echo "[quantanium] FATAL: expected APK missing at $RAW_OUT" >&2
        exit 1
    fi
    export ANDROID_HOME="${ANDROID_HOME:-$SRC_DIR/third_party/android_sdk/public}"
    AAPT2=$(ls -d "$ANDROID_HOME"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -n1 || true)
    if [ -z "$AAPT2" ]; then
        AAPT2=$(find_aapt2 || true)
    fi
    if [ -n "$AAPT2" ] && [ -x "$AAPT2" ]; then
        "$AAPT2" dump badging "$RAW_OUT" | head -n 5 | tee "$DIAG_DIR/badging.txt" || true
    fi
    # Strip the native library inside the APK (debug engine only).
    #
    # The debug overlay (engine/args.debug.gn) builds with
    # is_official_build=false, and for that configuration Chromium embeds the
    # UNSTRIPPED libchrome.so (~500 MB, symbol_level=1) directly in the APK.
    # A half-gigabyte install payload is exactly what phone UI installers
    # struggle with: b15/b16/b17 were all rejected by HyperOS with
    # "App not installed as package appears to be invalid" while the SAME
    # bytes installed cleanly through PackageManager on a clean Android 16
    # emulator (run 49602674911: prev-clean, upgrade-over-prev and
    # clean-install all PASS). Every other Chromium fork (Cromite, Bromite,
    # Thorium, Vanadium) ships a stripped APK for exactly this reason.
    # The lib is therefore stripped HERE, at packaging time, before signing.
    # The UNSTRIPPED copy keeps shipping separately as the
    # libchrome-*.so.zst symbols asset (see below), so tombstone
    # symbolization — the reason symbol_level=1 exists — is untouched.
    if [ "$ENGINE_BUILD_MODE" = "debug" ]; then
        LIB_ENTRY="lib/${QUANTANIUM_TARGET_CPU}/libchrome.so"
        STRIP_BIN="$SRC_DIR/third_party/llvm-build/Release+Asserts/bin/llvm-strip"
        if [ ! -x "$STRIP_BIN" ]; then
            STRIP_BIN=$(ls "$ANDROID_HOME"/ndk/*/toolchains/llvm/prebuilt/*/bin/llvm-strip 2>/dev/null | sort -V | tail -n1 || true)
        fi
        if [ ! -x "$STRIP_BIN" ]; then
            echo "[quantanium] FATAL: no llvm-strip available (looked in third_party/llvm-build" >&2
            echo "[quantanium] and the NDK). An APK carrying the unstripped ~500 MB libchrome.so" >&2
            echo "[quantanium] is the exact install-failure mode this step exists to prevent." >&2
            exit 1
        fi
        BEFORE_BYTES=$(stat -c%s "$RAW_OUT")
        python3 - "$RAW_OUT" "$LIB_ENTRY" "$STRIP_BIN" <<'PYEOF_STRIP'
import os, shutil, subprocess, sys, tempfile, zipfile

apk_path, lib_entry, strip_bin = sys.argv[1], sys.argv[2], sys.argv[3]

with zipfile.ZipFile(apk_path) as z:
    if lib_entry not in z.namelist():
        print(f"[quantanium] {lib_entry} not present in APK; nothing to strip", flush=True)
        raise SystemExit(0)
    info = z.getinfo(lib_entry)
    if info.compress_type != zipfile.ZIP_STORED:
        print("[quantanium] libchrome.so is not stored uncompressed; skipping strip", flush=True)
        raise SystemExit(0)
    with z.open(lib_entry) as src, tempfile.NamedTemporaryFile(delete=False) as tf:
        shutil.copyfileobj(src, tf)
        raw_lib = tf.name

stripped_lib = raw_lib + ".stripped"
try:
    rc = subprocess.call([strip_bin, "--strip-all", "-o", stripped_lib, raw_lib])
    if rc != 0:
        print(f"[quantanium] FATAL: strip failed (rc={rc})", flush=True)
        raise SystemExit(1)
    raw_size = os.path.getsize(raw_lib)
    new_size = os.path.getsize(stripped_lib)
    if new_size >= raw_size:
        print(f"[quantanium] FATAL: strip did not shrink libchrome.so "
              f"({raw_size} -> {new_size}); refusing to ship a ~500 MB APK", flush=True)
        raise SystemExit(1)
    tmp_apk = apk_path + ".stripped-tmp"
    with zipfile.ZipFile(apk_path) as zin, zipfile.ZipFile(tmp_apk, "w") as zout:
        for item in zin.infolist():
            if item.filename == lib_entry:
                zi = zipfile.ZipInfo(item.filename, date_time=item.date_time)
                zi.compress_type = zipfile.ZIP_STORED  # keep extractNativeLibs=false valid
                zi.external_attr = item.external_attr
                zi.internal_attr = item.internal_attr
                zi.create_system = item.create_system
                with open(stripped_lib, "rb") as lf:
                    zout.writestr(zi, lf.read())
            else:
                with zin.open(item) as src:
                    zout.writestr(item, src.read())
    os.replace(tmp_apk, apk_path)
    print(f"[quantanium] libchrome.so stripped: {raw_size} -> {new_size} bytes "
          f"({raw_size - new_size} saved)", flush=True)
finally:
    for p in (raw_lib, stripped_lib):
        if os.path.exists(p):
            os.unlink(p)
PYEOF_STRIP
        AFTER_BYTES=$(stat -c%s "$RAW_OUT")
        echo "[quantanium] APK payload: $BEFORE_BYTES -> $AFTER_BYTES bytes (unstripped lib preserved in the symbols asset)"
    fi
    if [ "$ENGINE_BUILD_MODE" = "release" ]; then
        sign_apk_release "$RAW_OUT" "$OUT_PATH"
    else
        sign_apk_debug "$RAW_OUT" "$OUT_PATH"
    fi
    rm -f "${RELEASE_DIR}"/*.apk.idsig
    if [ -n "$AAPT2" ] && [ -x "$AAPT2" ]; then
        "$AAPT2" dump badging "$OUT_PATH" | head -n 5 | tee "$DIAG_DIR/badging.txt" || true
    fi
    ZIPALIGN=$(find_zipalign || true)
    if [ -z "$ZIPALIGN" ] || [ ! -x "$ZIPALIGN" ]; then
        echo "[quantanium] FATAL: zipalign unavailable; an APK whose alignment was" >&2
        echo "[quantanium] never verified is not shippable (b16 installability contract)." >&2
        exit 1
    fi
    if ! "$ZIPALIGN" -c -P 16 4 "$OUT_PATH" >/dev/null; then
        echo "[quantanium] FATAL: signed APK failed 'zipalign -c -P 16 4' — 4-byte entry" >&2
        echo "[quantanium] alignment and 16 KB page alignment of native libs are install" >&2
        echo "[quantanium] requirements. The masking '-c 4' fallback is removed on purpose." >&2
        exit 1
    fi
    APKSIGNER=$(find_apksigner || true)
    if [ -n "$APKSIGNER" ]; then
        run_apksigner "$APKSIGNER" verify --min-sdk-version 29 --print-certs "$OUT_PATH" | tee "$DIAG_DIR/cert.txt"
    else
        echo "[quantanium] FATAL: apksigner unavailable for post-sign cryptographic verification." >&2
        exit 1
    fi
else
    RAW_OUT="$SRC_DIR/out/Default/apks/ChromePublic.aab"
    if [ ! -f "$RAW_OUT" ]; then
        echo "[quantanium] FATAL: expected AAB missing at $RAW_OUT" >&2
        exit 1
    fi
    if [ "$ENGINE_BUILD_MODE" = "release" ]; then
        sign_bundle_release "$RAW_OUT" "$OUT_PATH"
    else
        echo "[quantanium] FATAL: debug mode only supports apk output; select release for bundle" >&2
        exit 1
    fi
fi

(
    cd "$RELEASE_DIR"
    sha256sum "$OUT_NAME" > SHA256SUMS.txt
)

# metadata.json — machine-readable identity of exactly what was packaged,
# shipped as a release asset and enforced by the publish gate
# (engine/tools/validate_release_apk.py). It carries the values Android
# actually checks at install time (certificate digest, version code) so the
# publisher — and the user reading the release page — can prove an APK is
# installable without downloading 500 MB first. Written with python3 so the
# JSON is always valid; a broken metadata file fails the build here rather
# than confusing the publish gate later.
python3 - "$RELEASE_DIR" "$OUT_NAME" "$ENGINE_BUILD_MODE" "$QUANTANIUM_TARGET_CPU" \
    "$QUANTANIUM_KIND" "$QUANTANIUM_VERSION" "$QUANTANIUM_APK_VERSION_CODE" \
    "$CHROMIUM_PIN" "$DIAG_DIR" "$QUANTANIUM_BUILD_CODE" <<'PYEOF'
import hashlib, json, os, re, sys

(release_dir, out_name, mode, arch, kind, version, version_code,
 chromium_pin, diag_dir, build_code) = sys.argv[1:11]
apk = os.path.join(release_dir, out_name)

def sha256_file(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(4 * 1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()

cert = ""
cert_txt = os.path.join(diag_dir, "cert.txt") if diag_dir else ""
if os.path.isfile(cert_txt):
    m = re.search(r"certificate SHA-256 digest:\s*([0-9a-fA-F]{64})",
                  open(cert_txt, encoding="utf-8", errors="replace").read())
    if m:
        cert = m.group(1).lower()

# The manifest versionName is read back from the packaged artifact itself
# (aapt2 dump badging of the signed APK), so metadata.json can never drift
# from what Android actually reads. Patch 0024 decouples engine version
# reporting (User-Agent, Sec-CH-UA, chrome://version, Extensions) from
# android:versionName so the manifest can carry clean SemVer 1.1.x.
version_name = ""
badging_txt = os.path.join(diag_dir, "badging.txt") if diag_dir else ""
if os.path.isfile(badging_txt):
    m = re.search(r"versionName='([^']*)'",
                  open(badging_txt, encoding="utf-8", errors="replace").read())
    if m:
        version_name = m.group(1)
if not version_name:
    version_name = chromium_pin
    print("[quantanium] WARNING: badging.txt missing or versionless; "
          f"falling back to chromium pin {chromium_pin}", file=sys.stderr)

from datetime import datetime, timezone
meta = {
    "schema": "quantanium-release-metadata/1",
    "package": "com.quantanium.browser.debug" if mode == "debug" else "com.quantanium.browser",
    # Byte-matches the manifest versionName by construction: parsed from the
    # aapt2 badging dump of the signed APK above.
    "version_name": version_name,
    "version_code": int(version_code or 0),
    "mode": mode,
    "arch": arch,
    "kind": kind,
    "chromium_pin": chromium_pin,
    "apk_file": os.path.basename(apk),
    "apk_size_bytes": os.path.getsize(apk) if os.path.isfile(apk) else 0,
    "apk_sha256": sha256_file(apk) if os.path.isfile(apk) else "",
    "signing_cert_sha256": cert,
    "created_at_utc": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
}
with open(os.path.join(release_dir, "metadata.json"), "w", encoding="utf-8") as f:
    json.dump(meta, f, indent=2)
    f.write("\n")
print(f"[quantanium] wrote metadata.json (version_code={meta['version_code']}, "
      f"size={meta['apk_size_bytes']}, cert={meta['signing_cert_sha256'][:16] or 'unknown'})")
PYEOF

# Installability & signing gate — the same validator the publisher runs, executed
# at packaging time alongside zipalign -c -P 16 4 and apksigner verify so an
# unaligned or improperly signed APK fails the build instead of shipping.
python3 "$SCRIPT_DIR/tools/validate_release_apk.py" \
    --apk "$OUT_PATH" \
    --mode "$ENGINE_BUILD_MODE" \
    --metadata "$RELEASE_DIR/metadata.json"

mkdir -p "$RELEASE_DIR/symbols"
if [ -f "$SRC_DIR/out/Default/apks/ChromePublic.apk.mapping" ]; then
    cp "$SRC_DIR/out/Default/apks/ChromePublic.apk.mapping" \
       "$RELEASE_DIR/symbols/Quantanium-v${QUANTANIUM_VERSION}-${QUANTANIUM_TARGET_CPU}-${ENGINE_BUILD_MODE}.mapping"
fi
if [ -f "$SRC_DIR/out/Default/lib.unstripped/libchrome.so" ]; then
    zstd -T0 -9 -f "$SRC_DIR/out/Default/lib.unstripped/libchrome.so" \
        -o "$RELEASE_DIR/symbols/libchrome-${CHROMIUM_PIN}-${QUANTANIUM_TARGET_CPU}-${ENGINE_BUILD_MODE}.so.zst"
fi

echo "$CHROMIUM_PIN" > "$RELEASE_DIR/version.txt"
echo "$QUANTANIUM_VERSION" > "$RELEASE_DIR/quantanium-version.txt"
echo "${QUANTANIUM_PUBLISH_MODE:-public}" > "$RELEASE_DIR/publish-mode.txt"
if [ -n "${QUANTANIUM_RELEASE_TAG:-}" ]; then
    echo "$QUANTANIUM_RELEASE_TAG" > "$RELEASE_DIR/release-tag.txt"
fi
cat > "$RELEASE_DIR/build-meta.env" <<EOF
QUANTANIUM_MODE=${ENGINE_BUILD_MODE}
QUANTANIUM_ARCH=${QUANTANIUM_TARGET_CPU}
QUANTANIUM_KIND=${QUANTANIUM_KIND}
QUANTANIUM_VERSION=${QUANTANIUM_VERSION}
QUANTANIUM_BUILD_CODE=${QUANTANIUM_BUILD_CODE}
CHROMIUM_PIN=${CHROMIUM_PIN}
APP_PACKAGE=$([ "$ENGINE_BUILD_MODE" = "debug" ] && echo "com.quantanium.browser.debug" || echo "com.quantanium.browser")
ARTIFACT_NAME=${OUT_NAME}
EOF
mkdir -p "$CHROMIUM_ROOT/sdk"
STUBS_OUT="$CHROMIUM_ROOT/sdk/quantanium-java-stubs-${CHROMIUM_PIN}.tar.zst"
python3 "$SCRIPT_DIR/tools/export_java_stubs.py" \
    --out-dir "$SRC_DIR/out/Default" \
    --pin "$CHROMIUM_PIN" \
    --output "$STUBS_OUT" || \
    echo "[quantanium] WARN: Java stub export failed (non-fatal)" >&2
date -u +%Y-%m-%dT%H:%M:%SZ > "$RELEASE_DIR/finished.mark"
echo "[quantanium] release packaged at $OUT_PATH"
