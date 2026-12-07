#!/usr/bin/env bash
# Copyright (C) 2026 Tamal Mitra
# SPDX-License-Identifier: GPL-3.0-only
#
# Packs and unpacks Chromium build trees while preserving nanosecond mtime
# for Siso's .siso_fs_state cache and journal.
#
# Disk-safety rules (learned from run #47675841846, which died after 5.5 h
# with "zstd: error 70 : Write error : No space left on device" while packing):
#
#   * Pack ONLY src/ plus gclient metadata - never the whole chromium root.
#     depot_tools, .vpython, .cipd and .cache are all recreated cheaply on the
#     next stage and would otherwise bloat the archive AND occupy the same
#     volume the archive needs while it is being written.
#   * Before writing the archive, measure free space on the build volume. The
#     archive is written into the SAME filesystem it compresses, so free space
#     must cover the compressed archive - not the tree. If free space is below
#     what the last archive needed (QUANTANIUM_PACK_FREE_MB, exported by the
#     stage action from the archive it just unpacked), drop the re-creatable
#     caches first and re-measure; refuse to pack if it is still short.
#
# NOTE: .siso_fs_state AND .siso_fs_state.journal must never be excluded -
# the journal is siso's incremental record of completed steps and IS the
# resume state. --format=posix + pax-option is load-bearing: gnu format
# rounds mtimes to whole seconds, which invalidates every .siso_fs_state
# entry and forces a full recompile after each restore.

set -euo pipefail

cmd="${1:?usage: pack-checkpoint.sh <pack|unpack> <chromium_root> <archive_path>}"
root="${2:?chromium_root required}"
archive="${3:?archive_path required}"

# Minimum free MB required on the build volume before writing a checkpoint
# archive when the previous archive size is unknown.
DEFAULT_PACK_FREE_MB=26000

avail_mb() {
    local v
    v=$(df -Pm "$1" 2>/dev/null | awk 'NR==2 {print $4}')
    case "$v" in
        ''|*[!0-9]*) echo 0 ;;
        *) echo "$v" ;;
    esac
}

packable_tree_ok() {
    [ -f "$root/src/BUILD.gn" ] \
        && [ -f "$root/src/out/Default/args.gn" ] \
        && [ -f "$root/src/out/Default/build.ninja" ]
}

free_recreatable_caches() {
    # Everything deleted here is rebuilt automatically by the next stage:
    # ensure_depot_tools re-clones depot_tools, depot_tools bootstrap rebuilds
    # .vpython/.cipd, and gn/ninja repopulate .cache. src/ is never touched.
    echo "[quantanium] dropping re-creatable caches to free checkpoint space"
    rm -rf "$root/depot_tools" "$root/.vpython" "$root/.cipd" "$root/.cache" 2>/dev/null || true
}

case "$cmd" in
    pack)
        if ! packable_tree_ok && [ ! -f "$root/release/finished.mark" ]; then
            echo "[quantanium] FATAL: incomplete tree; refusing to pack broken checkpoint" >&2
            exit 1
        fi

        NEED_MB="${QUANTANIUM_PACK_FREE_MB:-$DEFAULT_PACK_FREE_MB}"
        case "$NEED_MB" in
            ''|*[!0-9]*) NEED_MB=$DEFAULT_PACK_FREE_MB ;;
        esac

        rm -rf "$root/.tmp/"* 2>/dev/null || true
        mkdir -p "$(dirname "$archive")"

        FREE_MB=$(avail_mb "$root")
        echo "[quantanium] checkpoint guard: build volume free ${FREE_MB}MB, need >= ${NEED_MB}MB"
        if [ "$FREE_MB" -lt "$NEED_MB" ]; then
            free_recreatable_caches
            FREE_MB=$(avail_mb "$root")
            echo "[quantanium] checkpoint guard: after cache cleanup free ${FREE_MB}MB"
        fi
        if [ "$FREE_MB" -lt "$NEED_MB" ]; then
            echo "[quantanium] FATAL: build volume has only ${FREE_MB}MB free; a checkpoint archive needs ~${NEED_MB}MB." >&2
            echo "[quantanium] FATAL: refusing to pack into a full disk (this exact crash killed run #47675841846)." >&2
            exit 1
        fi

        # POSIX pax header preserves nanosecond mtimes; delete atime/ctime for
        # determinism & speed. Probe first: a stage that reached this point has
        # hours of compilation in it, and a tar that rejects the flags would
        # otherwise throw all of it away.
        TAR_FMT=(--format=posix --pax-option='delete=atime,delete=ctime')
        if ! tar -c "${TAR_FMT[@]}" -f /dev/null --files-from=/dev/null 2>/dev/null; then
            echo "[quantanium] WARNING: this tar rejects the pax flags; packing in default format"
            TAR_FMT=()
        fi

        EXTRA=""
        for f in .gclient .gclient_entries .gclient_previous_sync_commits; do
            [ -f "$root/$f" ] && EXTRA="$EXTRA $f"
        done
        # The pristine upstream snapshots of every patched path are a few
        # kilobytes and let refresh.py rebuild patched files on the resume
        # path (including re-applying EDITED patches); without them a
        # restored tree can only idempotently ensure unmodified patches.
        [ -d "$root/.quantanium-pristine" ] && EXTRA="$EXTRA .quantanium-pristine"

        # tar exit code 1 only means "files changed while reading" - the
        # archive is still usable; anything higher (or a non-zero zstd /
        # openssl) is fatal. src/.git is excluded defensively: the build never
        # uses it (it is deleted on the fresh path) and packing a shallow
        # chromium .git would add gigabytes.
        # shellcheck disable=SC2086
        set +e
        if [ -n "${QUANTANIUM_CHECKPOINT_KEY:-}" ]; then
            tar -c "${TAR_FMT[@]}" \
                --warning=no-file-changed \
                --exclude='src/.git' \
                --exclude='src/out/quantanium-patch-work' \
                -C "$root" -f - src $EXTRA \
                | zstd -T0 -3 -q \
                | openssl enc -aes-256-ctr -pbkdf2 -salt -iter 10000 -pass env:QUANTANIUM_CHECKPOINT_KEY \
                > "$archive"
        else
            tar -c "${TAR_FMT[@]}" \
                --warning=no-file-changed \
                --exclude='src/.git' \
                --exclude='src/out/quantanium-patch-work' \
                -C "$root" -f - src $EXTRA \
                | zstd -T0 -3 -q > "$archive"
        fi
        CODES=("${PIPESTATUS[@]}")
        RC=${CODES[0]}
        if [ "${CODES[1]}" != 0 ] || { [ "${#CODES[@]}" -gt 2 ] && [ "${CODES[2]}" != 0 ]; }; then
            RC=2
        fi
        set -e
        if [ "$RC" -gt 1 ]; then
            echo "[quantanium] FATAL: checkpoint tar pipeline failed with exit code $RC" >&2
            rm -f "$archive"
            exit "$RC"
        fi
        SIZE_MB=$(( $(stat -c%s "$archive") / 1024 / 1024 ))
        echo "[quantanium] checkpoint packed: ${SIZE_MB}MB (src-only tree)"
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
