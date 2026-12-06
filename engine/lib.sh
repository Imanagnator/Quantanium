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
    elif [ ! -f "$dir/debug.keystore" ]; then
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

sign_apk_release() {
    local input_apk="$1"
    local output_apk="$2"
    local signer
    signer=$(ls -d "$ANDROID_HOME"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -n1)
    if [ -z "$signer" ]; then
        echo "[quantanium] FATAL: apksigner not found under $ANDROID_HOME/build-tools" >&2
        exit 1
    fi
    (
        set -a
        # shellcheck disable=SC1091
        . "$SCRIPT_DIR/.keys/signing.env"
        "$signer" sign --ks "$SCRIPT_DIR/.keys/upload.jks" \
            --ks-key-alias "$keyAlias" \
            --ks-pass "pass:$storePassword" \
            --key-pass "pass:$keyPassword" \
            --out "$output_apk" "$input_apk"
    ) || exit 1
}

sign_apk_debug() {
    local input_apk="$1"
    local output_apk="$2"
    local signer
    signer=$(ls -d "$ANDROID_HOME"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -n1)
    if [ -z "$signer" ]; then
        echo "[quantanium] FATAL: apksigner not found under $ANDROID_HOME/build-tools" >&2
        exit 1
    fi
    "$signer" sign --ks "$SCRIPT_DIR/.keys/debug.keystore" \
        --ks-key-alias androiddebugkey \
        --ks-pass pass:android \
        --key-pass pass:android \
        --out "$output_apk" "$input_apk" || exit 1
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
