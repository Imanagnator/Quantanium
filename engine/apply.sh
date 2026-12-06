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
    for patch in "${quantanium_patches[@]}"; do
        if ! git am -3 --whitespace=nowarn "$patch"; then
            echo "[quantanium] FATAL: patch $(basename "$patch") did not apply cleanly" >&2
            git am --abort || true
            exit 1
        fi
    done
    echo "[quantanium] core patches applied: ${#quantanium_patches[@]}"
else
    echo "[quantanium] core patches applied: 0"
fi
unset quantanium_patches part
