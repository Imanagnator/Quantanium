#!/usr/bin/env bash
# Copyright (C) 2026 Tamal Mitra
# SPDX-License-Identifier: GPL-3.0-only

QUANTANIUM_ENGINE_DIR="$SCRIPT_DIR"
mkdir -p quantanium
for part in api bridge defaults ui; do
    if [ -d "$QUANTANIUM_ENGINE_DIR/$part" ]; then
        rm -rf "quantanium/$part"
        cp -r "$QUANTANIUM_ENGINE_DIR/$part" "quantanium/$part"
    fi
done

shopt -s nullglob
quantanium_patches=("$QUANTANIUM_ENGINE_DIR"/patches/*.patch)
shopt -u nullglob

if [ "${#quantanium_patches[@]}" -gt 0 ]; then
    export GIT_AUTHOR_NAME="${GIT_AUTHOR_NAME:-Quantanium Builder}"
    export GIT_AUTHOR_EMAIL="${GIT_AUTHOR_EMAIL:-builder@quantanium.local}"
    export GIT_COMMITTER_NAME="${GIT_COMMITTER_NAME:-Quantanium Builder}"
    export GIT_COMMITTER_EMAIL="${GIT_COMMITTER_EMAIL:-builder@quantanium.local}"
    mkdir -p .quantanium-applied
    for patch in "${quantanium_patches[@]}"; do
        if ! git -c user.name="$GIT_COMMITTER_NAME" -c user.email="$GIT_COMMITTER_EMAIL" \
            am -3 --whitespace=nowarn "$patch"; then
            echo "[quantanium] FATAL: patch $(basename "$patch") did not apply cleanly" >&2
            git am --abort || true
            exit 1
        fi
        cp "$patch" ".quantanium-applied/$(basename "$patch")"
    done
    echo "[quantanium] core patches applied: ${#quantanium_patches[@]}"
else
    echo "[quantanium] core patches applied: 0"
fi
unset quantanium_patches part
