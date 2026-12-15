#!/usr/bin/env bash
# Copyright (C) 2026 Tamal Mitra
# SPDX-License-Identifier: GPL-3.0-only
# engine/ci/install_verify_gate.sh — the permanent installability gate.
#
# Boots a real Android system (KVM emulator), installs the packaged APK
# through the platform's own installer path (adb install -> PackageManager
# ZIP parse, resources.arsc rules, native-library alignment, v1+v2+v3
# signature verification, ABI selection) and then proves the package is
# present and launches. A failure here fails the CI job, which blocks the
# publish dispatcher AND the publisher's backstop gate: an APK that has not
# been proven installable on a live Android system can never reach a release.
#
# This is the hardcoded contract introduced after b16: a build that cannot
# install is a failed build, no matter how green the compile was.
#
# Usage: install_verify_gate.sh [artifact-dir]   (defaults to $GATE_DIR)
# Exit codes: 0 = verified installable (or bundle: no APK), 1 = gate failed.

set -euo pipefail

ART_DIR="${1:-${GATE_DIR:-gate-dist}}"
SUMMARY="${GITHUB_STEP_SUMMARY:-/dev/null}"
OUT_JSON="$ART_DIR/install-verification.json"
OUT_TXT="$ART_DIR/install-verification.txt"
UPGRADE_STATUS="not-run"
UPGRADE_REASON=""

: > "$OUT_TXT"

EMU_PID=""
cleanup() {
    if [ -n "$EMU_PID" ]; then
        "$ADB" -s emulator-5554 emu kill >/dev/null 2>&1 || true
        kill "$EMU_PID" >/dev/null 2>&1 || true
        pkill -f "qemu-system" >/dev/null 2>&1 || true
    fi
}
trap cleanup EXIT

log() { echo "[install-gate] $*" | tee -a "$OUT_TXT"; }
die() { log "FATAL: $*"; exit 1; }

set_output() { # set_output <key> <value>
    if [ -n "${GITHUB_OUTPUT:-}" ]; then
        echo "$1=$2" >> "$GITHUB_OUTPUT"
    fi
}

# ---------------------------------------------------------------- inputs ----
APK_PATH="$(find "$ART_DIR" -maxdepth 2 -name 'Quantanium-*.apk' 2>/dev/null | head -n1 || true)"
if [ -z "$APK_PATH" ]; then
    log "no Quantanium-*.apk in $ART_DIR — bundle (AAB) build; install gate not applicable."
    set_output ran "false"
    set_output installable "skipped"
    python3 - "$OUT_JSON" <<'PY'
import json, sys
json.dump({"verdict": "skipped", "reason": "no APK artifact (bundle build)"}, open(sys.argv[1], "w"))
PY
    exit 0
fi

APK_BASENAME="$(basename "$APK_PATH")"
PKG="com.quantanium.browser"
if [ -f "$ART_DIR/metadata.json" ]; then
    PKG=$(python3 -c "import json;print(json.load(open('$ART_DIR/metadata.json')).get('package','com.quantanium.browser'))")
fi

log "APK under test : $APK_BASENAME"
log "package        : $PKG"

# The bytes under test must be the bytes that will be published.
if [ -f "$ART_DIR/SHA256SUMS.txt" ]; then
    (cd "$ART_DIR" && sha256sum -c SHA256SUMS.txt) | tee -a "$OUT_TXT" \
        || die "artifact failed its own SHA256SUMS.txt — refusing to gate-test corrupted bytes"
fi
APK_SHA="$(sha256sum "$APK_PATH" | awk '{print $1}')"
log "APK SHA-256    : $APK_SHA"

# ------------------------------------------------------------- toolchain ----
ANDROID_HOME="${ANDROID_HOME:-/usr/local/lib/android/sdk}"
SDKM="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
AVDM="$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager"
EMU="$ANDROID_HOME/emulator/emulator"
ADB="$ANDROID_HOME/platform-tools/adb"
export ADB
for t in "$SDKM" "$AVDM" "$EMU" "$ADB"; do
    [ -x "$t" ] || die "missing Android tool at $t — install-gate environment is broken"
done

[ -e /dev/kvm ] || die "/dev/kvm not available on this runner — cannot boot Android; gate refuses to guess"
log "KVM available."

yes | "$SDKM" --licenses >/dev/null 2>&1 || true

# ------------------------------------------------- image chain + install ----
# Prefer the newest Android the chain offers (Android 16 = API 36, closest to
# the target device), fall back downward. Every candidate is booted and
# checked for ARM64 translation before the install attempt: an x86_64 image
# without arm64-v8a in its abilist cannot honestly gate-test an arm64 APK.
BOOT_OK=""
for IMG in "system-images;android-36;google_apis;x86_64" \
           "system-images;android-35;google_apis;x86_64" \
           "system-images;android-34;google_apis;x86_64"; do
    log "checking system image: $IMG"
    if ! "$SDKM" --list 2>/dev/null | grep -qF "$IMG"; then
        log "  not offered by this SDK; skipping"
        continue
    fi
    log "  installing image (may download ~1-2 GB)..."
    yes | "$SDKM" "$IMG" > /dev/null 2>&1 || { log "  sdkmanager failed; skipping"; continue; }

    "$AVDM" create avd -n gate -k "$IMG" --force > /dev/null 2>&1 \
        || { log "  avdmanager failed for $IMG; skipping"; continue; }

    log "  booting emulator..."
    "$EMU" -avd gate -no-window -no-audio -no-boot-anim -no-snapshot \
           -gpu swiftshader_indirect -memory 3072 -cores 4 -accel on \
           > /dev/null 2>&1 &
    EMU_PID=$!

    BOOTED=""
    for _ in $(seq 1 90); do
        B="$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
        if [ "$B" = "1" ]; then BOOTED="1"; break; fi
        sleep 5
    done
    if [ -z "$BOOTED" ]; then
        log "  emulator did not reach boot_completed in 450 s; trying next image"
        "$ADB" -s emulator-5554 emu kill >/dev/null 2>&1 || true
        kill "$EMU_PID" >/dev/null 2>&1 || true
        wait "$EMU_PID" 2>/dev/null || true
        EMU_PID=""
        continue
    fi
    log "  booted."

    ABILIST="$("$ADB" shell getprop ro.product.cpu.abilist 2>/dev/null | tr -d '\r' || true)"
    ANDROID_REL="$("$ADB" shell getprop ro.build.version.release 2>/dev/null | tr -d '\r' || true)"
    log "  guest Android $ANDROID_REL, abilist: $ABILIST"
    case ",$ABILIST," in
        *,arm64-v8a,*) BOOT_OK="$IMG" ;;
        *)
            log "  image lacks ARM64 translation — cannot honestly gate an arm64 APK; next image"
            "$ADB" -s emulator-5554 emu kill >/dev/null 2>&1 || true
            kill "$EMU_PID" >/dev/null 2>&1 || true
            wait "$EMU_PID" 2>/dev/null || true
            EMU_PID=""
            continue
            ;;
    esac
    break
done

[ -n "$BOOT_OK" ] || die "no emulator image with ARM64 translation could be booted — install gate cannot run; the build is NOT marked installable"

log "installing $APK_BASENAME through the real Android PackageManager..."
set +e
INSTALL_OUT="$("$ADB" install -r -t "$APK_PATH" 2>&1)"
INSTALL_RC=$?
set -e
printf '%s\n' "$INSTALL_OUT" >> "$OUT_TXT"
log "adb install exit code: $INSTALL_RC"

VERDICT="INSTALL_FAILED"
REASON="$(printf '%s' "$INSTALL_OUT" | tail -n1)"

if [ "$INSTALL_RC" -eq 0 ]; then
    VERDICT="INSTALL_OK"
    PATH_OUT="$("$ADB" shell pm path "$PKG" 2>/dev/null | tr -d '\r' || true)"
    if [ -z "$PATH_OUT" ]; then
        VERDICT="INSTALL_FAILED"
        REASON="adb install exited 0 but pm path $PKG returned nothing"
    else
        log "package present at: $PATH_OUT"
        "$ADB" shell dumpsys package "$PKG" 2>/dev/null | grep -m1 -E "versionName|versionCode" >> "$OUT_TXT" || true
    fi
fi

# Launch smoke test — REPORTED, not gating: the known variations-startup
# CHECK crash is a separate open defect; this gate is about installability.
LAUNCH="not-run"
ALIVE=""
if [ "$VERDICT" = "INSTALL_OK" ]; then
    "$ADB" shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1 || true
    for _ in $(seq 1 10); do
        ALIVE="$("$ADB" shell pidof "$PKG" 2>/dev/null | tr -d '\r' || true)"
        [ -n "$ALIVE" ] && break
        sleep 2
    done
    if [ -n "$ALIVE" ]; then
        LAUNCH="process-alive"
        log "launch smoke: process alive (pid $ALIVE)"
    else
        LAUNCH="process-died"
        log "launch smoke: process NOT alive 20 s after start (startup crash — see crash buffer)"
        "$ADB" logcat -d -b crash 2>/dev/null | tail -n 60 >> "$OUT_TXT" || true
    fi
fi

# -------------------------------------------------------------- upgrade ----
# The upgrade-path proof: the device-side failure the b16 release hit was an
# in-place UPDATE problem (cross-signature or downgrade refusals), which a
# fresh-install test can never reproduce. So after proving a clean install,
# this gate ALSO installs the previous published release's APK and then
# installs THIS build over it — the exact user path. A failure here is a
# hard gate failure: a build that cannot update over the last release must
# not ship.
if [ "$VERDICT" = "INSTALL_OK" ] && command -v gh >/dev/null 2>&1 && [ -n "${GH_TOKEN:-}" ] && [ -n "${GITHUB_REPOSITORY:-}" ]; then
    export GATE_PKG="$PKG"
    log "upgrade path: searching for the previous published release (package $PKG)..."
    PREV_APK=""
    PREV_TAG=""
    PREV_SELECTION="$(python3 - "$ART_DIR/metadata.json" <<'PY'
import json, os, subprocess, sys

cur_meta_path = sys.argv[1]
cur_meta = {}
if os.path.isfile(cur_meta_path):
    cur_meta = json.load(open(cur_meta_path))
cur_pkg = cur_meta.get("package") or os.environ.get("GATE_PKG", "")
cur_code = int(cur_meta.get("version_code") or 0)

repo = os.environ.get("GITHUB_REPOSITORY", "")
try:
    rel = json.loads(subprocess.check_output(
        ["gh", "api", f"repos/{repo}/releases?per_page=100"], timeout=120))
except Exception as exc:
    print(json.dumps({"skip": f"could not list releases: {exc}"}))
    raise SystemExit

for r in rel:
    if r.get("draft"):
        continue
    meta_asset = next((a for a in r.get("assets", []) if a["name"] == "metadata.json"), None)
    apk_asset = next((a for a in r.get("assets", [])
                      if a["name"].startswith("Quantanium-") and a["name"].endswith(".apk")), None)
    if not meta_asset or not apk_asset:
        continue
    try:
        meta = json.loads(subprocess.check_output(
            ["gh", "api", "-H", "Accept: application/octet-stream", meta_asset["url"]],
            timeout=120))
    except Exception:
        continue
    if meta.get("package") != cur_pkg:
        continue
    if int(meta.get("version_code") or 0) >= cur_code and cur_code > 0:
        continue  # same build re-run or a newer published build; keep looking back
    print(json.dumps({
        "tag": r["tag_name"],
        "apk_url": apk_asset["url"],
        "apk_name": apk_asset["name"],
        "code": meta.get("version_code"),
    }))
    raise SystemExit
print(json.dumps({"skip": "no previous release with matching package and a lower version_code"}))
PY
)"
    PREV_TAG="$(printf '%s' "$PREV_SELECTION" | python3 -c "import json,sys;print(json.load(sys.stdin).get('tag',''))" 2>/dev/null || true)"
    if [ -z "$PREV_TAG" ]; then
        UPGRADE_STATUS="skipped"
        UPGRADE_REASON="$(printf '%s' "$PREV_SELECTION" | python3 -c "import json,sys;print(json.load(sys.stdin).get('skip','no previous release'))" 2>/dev/null || echo "no previous release")"
        log "upgrade path: SKIPPED — $UPGRADE_REASON"
    else
        PREV_APK_URL="$(printf '%s' "$PREV_SELECTION" | python3 -c "import json,sys;print(json.load(sys.stdin)['apk_url'])")"
        PREV_APK_NAME="$(printf '%s' "$PREV_SELECTION" | python3 -c "import json,sys;print(json.load(sys.stdin)['apk_name'])")"
        log "upgrade path: previous release $PREV_TAG ($PREV_APK_NAME); downloading..."
        set +e
        gh api -H "Accept: application/octet-stream" "$PREV_APK_URL" > "$ART_DIR/prev-release.apk" 2>>"$OUT_TXT"
        PREV_DL_RC=$?
        set -e
        if [ "$PREV_DL_RC" -ne 0 ] || [ ! -s "$ART_DIR/prev-release.apk" ]; then
            UPGRADE_STATUS="skipped"
            UPGRADE_REASON="could not download previous release APK (rc=$PREV_DL_RC)"
            log "upgrade path: SKIPPED — $UPGRADE_REASON"
        else
            log "upgrade path: installing previous release $PREV_TAG as the baseline..."
            set +e
            PREV_OUT="$("$ADB" install -r -t "$ART_DIR/prev-release.apk" 2>&1)"
            PREV_RC=$?
            set -e
            printf '%s\n' "$PREV_OUT" >> "$OUT_TXT"
            if [ "$PREV_RC" -ne 0 ]; then
                UPGRADE_STATUS="skipped"
                UPGRADE_REASON="previous release APK itself did not install (rc=$PREV_RC): $(printf '%s' "$PREV_OUT" | tail -n1)"
                log "upgrade path: SKIPPED — $UPGRADE_REASON"
            else
                log "upgrade path: installing THIS build over the previous release (the exact user update path)..."
                set +e
                UP_OUT="$("$ADB" install -r -t "$APK_PATH" 2>&1)"
                UP_RC=$?
                set -e
                printf '%s\n' "$UP_OUT" >> "$OUT_TXT"
                if [ "$UP_RC" -eq 0 ] && [ -n "$("$ADB" shell pm path "$PKG" 2>/dev/null | tr -d '\r' || true)" ]; then
                    UPGRADE_STATUS="passed"
                    UPGRADE_REASON="in-place update over $PREV_TAG succeeded on a live Android system"
                    log "upgrade path: PASSED — $UPGRADE_REASON"
                else
                    UPGRADE_STATUS="failed"
                    UPGRADE_REASON="$(printf '%s' "$UP_OUT" | tail -n1)"
                    log "upgrade path: FAILED — the build refuses to update over the previous release: $UPGRADE_REASON"
                fi
            fi
        fi
    fi
elif [ "$VERDICT" = "INSTALL_OK" ]; then
    UPGRADE_STATUS="skipped"
    UPGRADE_REASON="gh/GITHUB_TOKEN unavailable in this environment"
    log "upgrade path: SKIPPED — $UPGRADE_REASON"
fi

"$ADB" logcat -d 2>/dev/null | tail -n 80 >> "$OUT_TXT" || true

python3 - "$OUT_JSON" "$VERDICT" "$REASON" "$APK_BASENAME" "$APK_SHA" "$PKG" "$BOOT_OK" "$LAUNCH" "$UPGRADE_STATUS" "$UPGRADE_REASON" <<'PY'
import json, sys
out, verdict, reason, apk, sha, pkg, image, launch, upgrade, upgrade_why = sys.argv[1:11]
json.dump({
    "verdict": verdict,
    "reason": reason,
    "apk": apk,
    "apk_sha256": sha,
    "package": pkg,
    "guest_image": image,
    "launch_smoke": launch,
    "upgrade_path": upgrade,
    "upgrade_detail": upgrade_why,
}, open(out, "w"), indent=2)
PY

set_output ran "true"
set_output installable "$([ "$VERDICT" = "INSTALL_OK" ] && echo true || echo false)"

{
    echo ""
    echo "## Install Verification (real Android install)"
    echo ""
    echo "| check | result |"
    echo "| --- | --- |"
    echo "| guest system | \`$BOOT_OK\` |"
    echo "| \`adb install -r -t\` | $( [ "$VERDICT" = "INSTALL_OK" ] && echo "**PASSED**" || echo "**FAILED**" ) |"
    echo "| package registered | \`$PKG\` |"
    echo "| launch smoke | \`$LAUNCH\` (reported, not gating) |"
    echo "| upgrade path (prev release → this build) | \`$UPGRADE_STATUS\`$( [ -n "$UPGRADE_REASON" ] && printf ' — %s' "$UPGRADE_REASON" )$( [ "$UPGRADE_STATUS" = "failed" ] && echo ' — **GATING: failed**' ) |"
    echo "| APK | \`$APK_BASENAME\` |"
    echo ""
    if [ "$VERDICT" != "INSTALL_OK" ]; then
        echo "**Android's own rejection reason:**"
        echo '```'
        printf '%s\n' "$REASON"
        echo '```'
    fi
} >> "$SUMMARY"

[ "$VERDICT" = "INSTALL_OK" ] || die "APK did not install on a live Android system: $REASON"
[ "$UPGRADE_STATUS" != "failed" ] || die "APK refuses to UPDATE over the previous published release (the exact device failure users saw): $UPGRADE_REASON"
log "VERDICT: the APK installs on a live Android system. Build may proceed to publish."
exit 0
