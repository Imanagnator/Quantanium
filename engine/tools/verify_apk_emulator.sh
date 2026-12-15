#!/usr/bin/env bash
# Copyright (C) 2026 Tamal Mitra
# SPDX-License-Identifier: GPL-3.0-only
#
# Install and launch-verify a Quantanium APK on a booted Android device/emulator.
# Captures PackageManager / AndroidRuntime logcat diagnostics on failure so
# uninstallable APKs are blocked before a GitHub Release is published.

set -euo pipefail

APK="${TARGET_APK:-}"
PACKAGE="${TARGET_PACKAGE:-}"
PREV_APK="${PREV_APK:-}"
LOG_OUT="${LOG_OUT:-emulator-verify-logs}"
SKIP_LAUNCH="${SKIP_LAUNCH:-0}"
STRICT_LAUNCH="${STRICT_LAUNCH:-0}"

while [ "$#" -gt 0 ]; do
    case "$1" in
        --apk)           APK="${2:-}"; shift 2 ;;
        --package)       PACKAGE="${2:-}"; shift 2 ;;
        --prev-apk)      PREV_APK="${2:-}"; shift 2 ;;
        --log-out)       LOG_OUT="${2:-}"; shift 2 ;;
        --skip-launch)   SKIP_LAUNCH=1; shift ;;
        --strict-launch) STRICT_LAUNCH=1; shift ;;
        *)
            echo "[verify-emulator] FATAL: unknown option: $1" >&2
            exit 2
            ;;
    esac
done

if [ -z "$APK" ] || [ ! -f "$APK" ]; then
    echo "[verify-emulator] FATAL: APK file not found: '$APK'" >&2
    exit 1
fi

mkdir -p "$LOG_OUT"

dump_diagnostics() {
    local tag="$1"
    adb logcat -d -v threadtime > "$LOG_OUT/${tag}-logcat-full.txt" 2>&1 || true
    grep -iE 'PackageManager|PackageInstaller|ParsingPackage|ApkSignature|NativeHelper|ApkAssets|installd|AndroidRuntime|FATAL|quantanium' \
        "$LOG_OUT/${tag}-logcat-full.txt" | tail -n 200 > "$LOG_OUT/${tag}-logcat-filtered.txt" || true
    if [ -s "$LOG_OUT/${tag}-logcat-filtered.txt" ]; then
        echo "--- filtered logcat ($tag) ---" >&2
        cat "$LOG_OUT/${tag}-logcat-filtered.txt" >&2
    fi
}

echo "[verify-emulator] Waiting for Android device/emulator..."
adb wait-for-device
for _ in $(seq 1 90); do
    booted=$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r\n' || true)
    [ "$booted" = "1" ] && break
    sleep 2
done

ABILIST=$(adb shell getprop ro.product.cpu.abilist 2>/dev/null | tr -d '\r\n' || true)
ANDROID_REL=$(adb shell getprop ro.build.version.release 2>/dev/null | tr -d '\r\n' || true)
ANDROID_SDK=$(adb shell getprop ro.build.version.sdk 2>/dev/null | tr -d '\r\n' || true)
echo "[verify-emulator] Device: Android $ANDROID_REL (API $ANDROID_SDK) abilist=$ABILIST"
adb shell df -h /data 2>&1 | tee "$LOG_OUT/device-storage.txt" || true

# Resolve package name from APK if not passed explicitly.
if [ -z "$PACKAGE" ]; then
    AAPT2=$(ls -d "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -n1 || true)
    if [ -n "$AAPT2" ] && [ -x "$AAPT2" ]; then
        PACKAGE=$("$AAPT2" dump badging "$APK" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" | head -n1 || true)
    fi
fi
if [ -z "$PACKAGE" ]; then
    echo "[verify-emulator] FATAL: could not determine package name for $APK" >&2
    exit 1
fi
echo "[verify-emulator] Target package: $PACKAGE"
echo "[verify-emulator] Target APK: $APK ($(stat -c%s "$APK") bytes)"

# Verify device ABI list overlaps APK native libs before blaming PackageManager.
APK_ABIS=$(python3 -c '
import zipfile, sys
with zipfile.ZipFile(sys.argv[1]) as z:
    abis = sorted({n.split("/")[1] for n in z.namelist() if n.startswith("lib/") and n.count("/") >= 2})
print(",".join(abis))
' "$APK")
echo "[verify-emulator] APK native ABIs: ${APK_ABIS:-none}"
if [ -n "$APK_ABIS" ]; then
    abi_ok=0
    IFS=',' read -ra dev_arr <<< "$ABILIST"
    IFS=',' read -ra apk_arr <<< "$APK_ABIS"
    for a in "${apk_arr[@]}"; do
        for d in "${dev_arr[@]}"; do
            if [ "$a" = "$d" ]; then
                abi_ok=1
            fi
        done
    done
    if [ "$abi_ok" -eq 0 ]; then
        echo "[verify-emulator] FATAL: emulator abilist ($ABILIST) does not support APK ABIs ($APK_ABIS)" >&2
        exit 1
    fi
fi

install_and_check() {
    local apk_path="$1"
    local label="$2"
    local flags="${3:-}"
    echo "[verify-emulator] Installing ($label): $apk_path"
    adb logcat -c || true
    local out rc=0
    # shellcheck disable=SC2086
    out=$(adb install $flags "$apk_path" 2>&1) || rc=$?
    echo "$out" | tee "$LOG_OUT/${label}-install.txt"
    if [ "$rc" -ne 0 ] || ! echo "$out" | grep -q "Success"; then
        echo "[verify-emulator] FAIL ($label): adb install failed (rc=$rc)" >&2
        dump_diagnostics "$label"
        return 1
    fi
    adb shell pm path "$PACKAGE" | tee "$LOG_OUT/${label}-pm-path.txt"
    adb shell dumpsys package "$PACKAGE" | grep -E "versionCode=|versionName=|signatures=|pkgFlags=" \
        | head -n 20 | tee "$LOG_OUT/${label}-dumpsys.txt" || true
    echo "[verify-emulator] PASS ($label): PackageManager installed $PACKAGE cleanly"
}

if [ -n "$PREV_APK" ]; then
    if [ ! -f "$PREV_APK" ]; then
        echo "[verify-emulator] FATAL: --prev-apk not found: $PREV_APK" >&2
        exit 1
    fi
    adb uninstall "$PACKAGE" >/dev/null 2>&1 || true
    install_and_check "$PREV_APK" "prev-clean" ""
    install_and_check "$APK" "upgrade-over-prev" "-r"
    adb uninstall "$PACKAGE" >/dev/null 2>&1 || true
fi

adb uninstall "$PACKAGE" >/dev/null 2>&1 || true
install_and_check "$APK" "clean-install" ""

if [ "$SKIP_LAUNCH" -eq 0 ]; then
    echo "[verify-emulator] Launching $PACKAGE to verify runtime startup..."
    adb logcat -c || true
    adb shell monkey -p "$PACKAGE" -c android.intent.category.LAUNCHER 1 2>&1 | tee "$LOG_OUT/launch.txt" || true
    sleep 8
    PID=$(adb shell pidof "$PACKAGE" 2>/dev/null | tr -d '\r\n' || true)
    echo "[verify-emulator] Running PID after 8s: ${PID:-NONE}"
    dump_diagnostics "launch"
    if grep -qE "FATAL EXCEPTION|Fatal signal|Check failed:" "$LOG_OUT/launch-logcat-full.txt"; then
        echo "[verify-emulator] WARN: crash detected during startup!" >&2
        grep -n -C 5 -E "FATAL EXCEPTION|Fatal signal|Check failed:" "$LOG_OUT/launch-logcat-full.txt" >&2 || true
        if [ "$STRICT_LAUNCH" -eq 1 ]; then
            echo "[verify-emulator] FAIL: --strict-launch is active; failing on startup crash." >&2
            exit 1
        fi
    fi
    if [ -z "$PID" ]; then
        echo "[verify-emulator] WARN: process $PACKAGE not running after 8s (check launch-logcat)" >&2
    fi
fi

echo "[verify-emulator] ALL CHECKS PASSED for $APK"
