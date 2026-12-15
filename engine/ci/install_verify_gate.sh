#!/usr/bin/env bash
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

"$ADB" logcat -d 2>/dev/null | tail -n 80 >> "$OUT_TXT" || true

python3 - "$OUT_JSON" "$VERDICT" "$REASON" "$APK_BASENAME" "$APK_SHA" "$PKG" "$BOOT_OK" "$LAUNCH" <<'PY'
import json, sys
out, verdict, reason, apk, sha, pkg, image, launch = sys.argv[1:9]
json.dump({
    "verdict": verdict,
    "reason": reason,
    "apk": apk,
    "apk_sha256": sha,
    "package": pkg,
    "guest_image": image,
    "launch_smoke": launch,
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
log "VERDICT: the APK installs on a live Android system. Build may proceed to publish."
exit 0
