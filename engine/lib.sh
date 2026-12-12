#!/usr/bin/env bash
# Copyright (C) 2026 Tamal Mitra
# SPDX-License-Identifier: GPL-3.0-only

SCRIPT_DIR=$(realpath "$(dirname "$0")")
export SCRIPT_DIR

prepare_release_keys() {
    local dir="$SCRIPT_DIR/.keys"
    mkdir -p "$dir"
    if [ -z "${UPLOAD_KEYSTORE_BASE64:-}" ] || [ -z "${STORE_PASSWORD:-}" ] || [ -z "${KEY_PASSWORD:-}" ]; then
        echo "[quantanium] FATAL: UPLOAD_KEYSTORE_BASE64, STORE_PASSWORD, and KEY_PASSWORD are required for release signing." >&2
        exit 1
    fi
    printf '%s' "$UPLOAD_KEYSTORE_BASE64" | base64 -d > "$dir/upload.jks"
    cat > "$dir/signing.env" <<EOF
keyAlias='${KEY_ALIAS:-upload}'
storePassword='$STORE_PASSWORD'
keyPassword='$KEY_PASSWORD'
EOF
    unset UPLOAD_KEYSTORE_BASE64 STORE_PASSWORD KEY_PASSWORD
}

prepare_debug_keys() {
    local dir="$SCRIPT_DIR/.keys"
    mkdir -p "$dir"
    if [ -n "${DEBUG_KEYSTORE_BASE64:-}" ]; then
        printf '%s' "$DEBUG_KEYSTORE_BASE64" | base64 -d > "$dir/debug.keystore"
        echo "[quantanium] debug keystore source: DEBUG_KEYSTORE_BASE64 secret" >&2
    elif [ -f "$SCRIPT_DIR/keys/quantanium-debug.keystore" ]; then
        # Deterministic fallback: the repository ships a dedicated debug
        # keystore (engine/keys/quantanium-debug.keystore, password android,
        # alias androiddebugkey). Using it keeps every debug APK signed with
        # the same key even when the DEBUG_KEYSTORE_BASE64 secret is missing,
        # so installs never hit a signature conflict between builds. It only
        # takes effect when the secret is absent; the secret always wins.
        cp "$SCRIPT_DIR/keys/quantanium-debug.keystore" "$dir/debug.keystore"
        echo "[quantanium] debug keystore source: committed engine/keys/quantanium-debug.keystore" >&2
    elif [ ! -f "$dir/debug.keystore" ]; then
        echo "[quantanium] WARNING: no secret and no committed debug keystore found;" >&2
        echo "[quantanium] generating a RANDOM debug keystore — APKs signed with it will" >&2
        echo "[quantanium] conflict with every other build. Fix: set DEBUG_KEYSTORE_BASE64." >&2
        keytool -genkeypair -v \
            -keystore "$dir/debug.keystore" \
            -alias androiddebugkey \
            -storepass android \
            -keypass android \
            -keyalg RSA \
            -keysize 2048 \
            -validity 10000 \
            -dname "CN=Android Debug,O=Android,C=US" > /dev/null 2>&1
    fi
}

cleanup_keys() {
    rm -rf "$SCRIPT_DIR/.keys"
}

# Locate tools that no longer ship inside an Android SDK build-tools
# directory: GitHub runner images stopped guaranteeing
# /usr/local/lib/android, and Chromium fetches aapt2/apksigner as pinned
# CIPD packages under third_party/android_build_tools instead. Every
# lookup is fail-soft: a non-matching glob must never kill the caller's
# `set -euo pipefail` — run 47978536788 died with exit 2 exactly there,
# when `signer=$(ls -d .../build-tools/*/apksigner ...)` returned ls's
# exit code 2 through pipefail and set -e aborted before any diagnostic
# could be printed.
find_apksigner() {
    local -a roots=() hits=()
    [ -n "${ANDROID_HOME:-}" ] && roots+=("$ANDROID_HOME")
    [ -n "${ANDROID_SDK_ROOT:-}" ] && roots+=("$ANDROID_SDK_ROOT")
    roots+=("$SRC_DIR/third_party/android_sdk/public")
    local r c
    for r in "${roots[@]}"; do
        for c in "$r"/build-tools/*/apksigner; do
            [ -f "$c" ] && hits+=("$c")
        done
    done
    if [ "${#hits[@]}" -gt 0 ]; then
        printf '%s\n' "${hits[@]}" | sort -V | tail -n1
        return 0
    fi
    local jar
    jar=$(find -L "$SRC_DIR/third_party/android_build_tools/apksigner" \
        -maxdepth 2 -name 'apksigner*.jar' 2>/dev/null | head -n1 || true)
    if [ -n "$jar" ]; then
        local java_bin
        java_bin=$(find -L "$SRC_DIR/third_party/jdk" -maxdepth 4 \
            -type f -path '*/bin/java' 2>/dev/null | head -n1 || true)
        [ -n "$java_bin" ] || java_bin=$(command -v java 2>/dev/null || true)
        if [ -n "$java_bin" ] && [ -x "$java_bin" ]; then
            printf 'jar:%s:%s\n' "$jar" "$java_bin"
            return 0
        fi
    fi
    return 1
}

find_aapt2() {
    local -a roots=() hits=()
    [ -n "${ANDROID_HOME:-}" ] && roots+=("$ANDROID_HOME")
    [ -n "${ANDROID_SDK_ROOT:-}" ] && roots+=("$ANDROID_SDK_ROOT")
    roots+=("$SRC_DIR/third_party/android_sdk/public")
    local r c
    for r in "${roots[@]}"; do
        for c in "$r"/build-tools/*/aapt2; do
            [ -f "$c" ] && hits+=("$c")
        done
    done
    if [ "${#hits[@]}" -gt 0 ]; then
        printf '%s\n' "${hits[@]}" | sort -V | tail -n1
        return 0
    fi
    # Diagnostic only; the caller tolerates an empty result.
    find -L "$SRC_DIR/third_party/android_build_tools/aapt2" \
        -maxdepth 2 -type f -name 'aapt2*' 2>/dev/null | head -n1 || true
    return 0
}

find_zipalign() {
    local -a roots=() hits=()
    [ -n "${ANDROID_HOME:-}" ] && roots+=("$ANDROID_HOME")
    [ -n "${ANDROID_SDK_ROOT:-}" ] && roots+=("$ANDROID_SDK_ROOT")
    if [ -n "${SRC_DIR:-}" ]; then
        roots+=("$SRC_DIR/third_party/android_sdk/public")
    fi
    local r c
    for r in "${roots[@]}"; do
        for c in "$r"/build-tools/*/zipalign; do
            [ -f "$c" ] && hits+=("$c")
        done
    done
    if [ "${#hits[@]}" -gt 0 ]; then
        printf '%s\n' "${hits[@]}" | sort -V | tail -n1
        return 0
    fi
    local sys_align
    sys_align=$(command -v zipalign 2>/dev/null || true)
    if [ -n "$sys_align" ]; then
        printf '%s\n' "$sys_align"
        return 0
    fi
    return 0
}

prepare_aligned_apk() {
    local input_apk="$1"
    local aligned_apk="$2"
    local aligner
    aligner=$(find_zipalign || true)
    if [ -z "$aligner" ] || [ ! -x "$aligner" ]; then
        cp "$input_apk" "$aligned_apk"
        return 0
    fi
    if "$aligner" -c -P 16 4 "$input_apk" >/dev/null 2>&1; then
        cp "$input_apk" "$aligned_apk"
        return 0
    fi
    echo "[quantanium] APK is not 16 KB page-aligned; running zipalign -p -P 16 before signing..." >&2
    if ! "$aligner" -f -p -P 16 4 "$input_apk" "$aligned_apk" >/dev/null 2>&1; then
        "$aligner" -f -p 4 "$input_apk" "$aligned_apk"
    fi
}

# run_apksigner <spec> [args...] — spec is a plain executable path or a
# "jar:<apksigner.jar>:<java>" triplet produced by find_apksigner.
run_apksigner() {
    local spec="$1"
    shift
    if [ "${spec#jar:}" != "$spec" ]; then
        local rest="${spec#jar:}"
        local jar="${rest%%:*}"
        local java_bin="${rest#*:}"
        "$java_bin" -classpath "$jar" com.android.apksigner.ApkSignerTool "$@"
    else
        "$spec" "$@"
    fi
}

sign_apk_release() {
    local input_apk="$1"
    local output_apk="$2"
    local signer aligned_tmp
    signer=$(find_apksigner || true)
    if [ -z "$signer" ]; then
        echo "[quantanium] FATAL: apksigner not found (looked in ANDROID_HOME, ANDROID_SDK_ROOT, third_party/android_sdk/public, third_party/android_build_tools)" >&2
        exit 1
    fi
    aligned_tmp="$SCRIPT_DIR/.keys/aligned-release.apk"
    prepare_aligned_apk "$input_apk" "$aligned_tmp"
    (
        set -a
        # shellcheck disable=SC1091
        . "$SCRIPT_DIR/.keys/signing.env"
        run_apksigner "$signer" sign --ks "$SCRIPT_DIR/.keys/upload.jks" \
            --ks-key-alias "$keyAlias" \
            --ks-pass "pass:$storePassword" \
            --key-pass "pass:$keyPassword" \
            --v1-signing-enabled true \
            --v2-signing-enabled true \
            --v3-signing-enabled true \
            --v4-signing-enabled false \
            --out "$output_apk" "$aligned_tmp"
    ) || {
        rm -f "$aligned_tmp"
        exit 1
    }
    rm -f "$aligned_tmp" "${output_apk}.idsig"
}

sign_apk_debug() {
    local input_apk="$1"
    local output_apk="$2"
    local signer aligned_tmp
    signer=$(find_apksigner || true)
    aligned_tmp="$SCRIPT_DIR/.keys/aligned-debug.apk"
    prepare_aligned_apk "$input_apk" "$aligned_tmp"
    if [ -z "$signer" ]; then
        # Debug APKs are signed by the Chromium build itself: finalize_apk
        # applies the checked-in build/android/debug.keystore during
        # chrome_public_apk__create. That keystore is Chromium's well-known
        # PUBLIC debug key, which differs from Quantanium's own debug key, so
        # an APK shipped this way cannot update an existing Quantanium install
        # (Android reports a signature conflict). This path is a last resort
        # only; find_apksigner covers the CIPD-pinned build tools first.
        echo "[quantanium] WARNING: apksigner not found; shipping the APK with" >&2
        echo "[quantanium] Chromium's public debug signature — this build will NOT" >&2
        echo "[quantanium] install over existing Quantanium debug builds (signature" >&2
        echo "[quantanium] conflict). Prefer a runner where apksigner is available." >&2
        cp "$aligned_tmp" "$output_apk"
        rm -f "$aligned_tmp"
        return 0
    fi
    run_apksigner "$signer" sign --ks "$SCRIPT_DIR/.keys/debug.keystore" \
        --ks-key-alias androiddebugkey \
        --ks-pass pass:android \
        --key-pass pass:android \
        --v1-signing-enabled true \
        --v2-signing-enabled true \
        --v3-signing-enabled true \
        --v4-signing-enabled false \
        --out "$output_apk" "$aligned_tmp" || {
        rm -f "$aligned_tmp"
        exit 1
    }
    rm -f "$aligned_tmp" "${output_apk}.idsig"
}

sign_bundle_release() {
    local input_aab="$1"
    local output_aab="$2"
    local signer
    signer=$(command -v jarsigner || true)
    if [ -z "$signer" ]; then
        echo "[quantanium] FATAL: jarsigner not found" >&2
        exit 1
    fi
    cp "$input_aab" "$output_aab"
    (
        set -a
        # shellcheck disable=SC1091
        . "$SCRIPT_DIR/.keys/signing.env"
        "$signer" -keystore "$SCRIPT_DIR/.keys/upload.jks" \
            -storepass:env storePassword \
            -keypass:env keyPassword "$output_aab" "$keyAlias" > /dev/null
        "$signer" -verify "$output_aab" | grep -q 'jar verified'
    ) || {
        rm -f "$output_aab"
        echo "[quantanium] FATAL: AAB signing verification failed" >&2
        exit 1
    }
}
