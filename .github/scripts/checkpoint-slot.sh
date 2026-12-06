#!/usr/bin/env bash
# Copyright (C) 2026 Tamal Mitra
# SPDX-License-Identifier: GPL-3.0-only
#
# Alternating two-slot checkpoint helper.
# Guarantees an incomplete upload never destroys the previous valid checkpoint.

set -euo pipefail

cmd="${1:?usage: checkpoint-slot.sh <resolve|retire> ...}"
shift

repo="${GITHUB_REPOSITORY:?GITHUB_REPOSITORY required}"
run_id="${CHECKPOINT_RUN_ID:-${GITHUB_RUN_ID:-}}"
base_name="${CHECKPOINT_BASE_NAME:-quantanium-ckpt}"

api() {
    gh api --paginate "$@"
}

case "$cmd" in
    resolve)
        # Finds the newest valid slot (<base> or <base>-b) and picks the opposite slot for next upload.
        if [ -z "$run_id" ]; then
            echo "restore_name="
            echo "fallback_name="
            echo "next_name=${base_name}"
            exit 0
        fi

        artifacts_json=$(gh api "/repos/${repo}/actions/runs/${run_id}/artifacts?per_page=100" || echo '{"artifacts":[]}')
        slot_a_ts=$(echo "$artifacts_json" | jq -r --arg n "$base_name" \
            '[.artifacts[] | select(.name == $n and (.expired | not)) | .created_at] | sort | last // ""')
        slot_b_ts=$(echo "$artifacts_json" | jq -r --arg n "${base_name}-b" \
            '[.artifacts[] | select(.name == $n and (.expired | not)) | .created_at] | sort | last // ""')

        if [ -n "$slot_a_ts" ] && [ -n "$slot_b_ts" ]; then
            if [[ "$slot_a_ts" > "$slot_b_ts" ]]; then
                echo "restore_name=${base_name}"
                echo "fallback_name=${base_name}-b"
                echo "next_name=${base_name}-b"
            else
                echo "restore_name=${base_name}-b"
                echo "fallback_name=${base_name}"
                echo "next_name=${base_name}"
            fi
        elif [ -n "$slot_a_ts" ]; then
            echo "restore_name=${base_name}"
            echo "fallback_name="
            echo "next_name=${base_name}-b"
        elif [ -n "$slot_b_ts" ]; then
            echo "restore_name=${base_name}-b"
            echo "fallback_name="
            echo "next_name=${base_name}"
        else
            echo "restore_name="
            echo "fallback_name="
            echo "next_name=${base_name}"
        fi
        ;;

    retire)
        # Deletes the older slot in the current run once the new slot upload succeeded.
        retire_name="${1:-}"
        if [ -z "$retire_name" ] || [ -z "$GITHUB_RUN_ID" ]; then
            exit 0
        fi
        ids=$(gh api "/repos/${repo}/actions/runs/${GITHUB_RUN_ID}/artifacts?per_page=100" \
            | jq -r --arg n "$retire_name" '.artifacts[] | select(.name == $n) | .id')
        for id in $ids; do
            echo "[quantanium] retiring previous checkpoint artifact $retire_name (id=$id)"
            gh api -X DELETE "/repos/${repo}/actions/artifacts/${id}" >/dev/null || true
        done
        ;;

    *)
        echo "[quantanium] unknown command: $cmd" >&2
        exit 1
        ;;
esac
