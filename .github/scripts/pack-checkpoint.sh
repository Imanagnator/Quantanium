#!/usr/bin/env bash
# Copyright (C) 2026 Tamal Mitra
# SPDX-License-Identifier: GPL-3.0-only
#
# Packs and unpacks Chromium build trees while preserving nanosecond mtime
# for Siso's .siso_fs_state cache and journal.

set -euo pipefail

cmd="${1:?usage: pack-checkpoint.sh <pack|unpack> <chromium_root> <archive_path>}"
root="${2:?chromium_root required}"
archive="${3:?archive_path required}"

case "$cmd" in
    pack)
        if [ ! -f "$root/src/BUILD.gn" ] || [ ! -f "$root/src/out/Default/args.gn" ] || [ ! -f "$root/src/out/Default/build.ninja" ]; then
            if [ ! -f "$root/release/finished.mark" ]; then
                echo "[quantanium] FATAL: incomplete tree; refusing to pack broken checkpoint" >&2
                exit 1
            fi
        fi

        rm -rf "$root/.tmp/"* 2>/dev/null || true
        mkdir -p "$(dirname "$archive")"

        # POSIX pax header preserves nanosecond mtimes; delete atime/ctime for determinism & speed.
        # Keep .siso_fs_state and .siso_fs_state.journal intact!
        tar_cmd=(
            tar
            --format=posix
            --pax-option='delete=atime,delete=ctime'
            --exclude='./.tmp/*'
            --exclude='./.cache/*'
            --exclude='./diag/*'
            -C "$root"
            -cf - .
        )

        if [ -n "${QUANTANIUM_CHECKPOINT_KEY:-}" ]; then
            "${tar_cmd[@]}" \
                | zstd -T0 -3 -q \
                | openssl enc -aes-256-ctr -pbkdf2 -iter 10000 -pass env:QUANTANIUM_CHECKPOINT_KEY \
                > "$archive"
        else
            "${tar_cmd[@]}" | zstd -T0 -3 -q > "$archive"
        fi
        ls -lh "$archive"
        ;;

    unpack)
        if [ ! -f "$archive" ]; then
            echo "[quantanium] FATAL: checkpoint archive not found: $archive" >&2
            exit 1
        fi
        mkdir -p "$root"
        # Detect OpenSSL "Salted__" header when encrypted
        if head -c 8 "$archive" | grep -q '^Salted__'; then
            if [ -z "${QUANTANIUM_CHECKPOINT_KEY:-}" ]; then
                echo "[quantanium] FATAL: archive is encrypted but QUANTANIUM_CHECKPOINT_KEY is unset" >&2
                exit 1
            fi
            openssl enc -d -aes-256-ctr -pbkdf2 -iter 10000 -pass env:QUANTANIUM_CHECKPOINT_KEY -in "$archive" \
                | zstd -T0 -d -q \
                | tar -C "$root" -xf -
        else
            zstd -T0 -d -q -c "$archive" | tar -C "$root" -xf -
        fi
        ;;

    *)
        echo "[quantanium] unknown command: $cmd" >&2
        exit 1
        ;;
esac
