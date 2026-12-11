#!/usr/bin/env python3
# Copyright (C) 2026 Tamal Mitra
# SPDX-License-Identifier: GPL-3.0-only
"""Manages pristine upstream snapshots, patch reapplication, and incremental upstream bumps."""

import argparse
import os
import re
import shutil
import subprocess
import sys

DIFF_HEADER = re.compile(r'^diff --git a/(.+?) b/(.+?)$', re.M)


def fatal(msg: str) -> None:
    print(f'[quantanium] FATAL: {msg}', file=sys.stderr)
    sys.exit(1)


def patch_files(dirs):
    found = []
    for d in dirs:
        if not os.path.isdir(d):
            continue
        for name in sorted(os.listdir(d)):
            if name.endswith('.patch'):
                found.append(os.path.join(d, name))
    return found


def touched_paths(patches):
    paths = set()
    for p in patches:
        with open(p, encoding='utf-8', errors='replace') as f:
            for a, b in DIFF_HEADER.findall(f.read()):
                paths.add(a)
                paths.add(b)
    return sorted(paths)


def same_file(a: str, b: str) -> bool:
    if not os.path.exists(a) or not os.path.exists(b):
        return False
    if os.path.getsize(a) != os.path.getsize(b):
        return False
    with open(a, 'rb') as fa, open(b, 'rb') as fb:
        return fa.read() == fb.read()


def copy_file(src: str, dst: str) -> None:
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    shutil.copy2(src, dst)


def cmd_save(args) -> None:
    patches = patch_files(args.patches)
    paths = touched_paths(patches)
    os.makedirs(args.cache, exist_ok=True)
    saved = 0
    for rel in paths:
        src = os.path.join(args.src, rel)
        dst = os.path.join(args.cache, rel)
        if os.path.isfile(src):
            copy_file(src, dst)
            saved += 1
    print(f'[quantanium] saved {saved} pristine upstream snapshots')


def cmd_copy(args) -> None:
    changed = 0
    for root, _, names in os.walk(args.from_dir):
        for name in names:
            src = os.path.join(root, name)
            dst = os.path.join(args.to_dir, os.path.relpath(src, args.from_dir))
            if not same_file(src, dst):
                copy_file(src, dst)
                changed += 1
    print(f'[quantanium] {args.label} refreshed: {changed}')


def sync_applied_records(src_dir: str, patches) -> None:
    applied_dir = os.path.join(src_dir, '.quantanium-applied')
    os.makedirs(applied_dir, exist_ok=True)
    wanted = set()
    for p in patches:
        name = os.path.basename(p)
        wanted.add(name)
        copy_file(p, os.path.join(applied_dir, name))
    for existing in os.listdir(applied_dir):
        if existing.endswith('.patch') and existing not in wanted:
            os.remove(os.path.join(applied_dir, existing))


def cmd_refresh(args) -> None:
    patches = patch_files(args.patches)
    paths = touched_paths(patches)
    tmp = os.path.join(args.src, 'out', 'quantanium-patch-work')
    shutil.rmtree(tmp, ignore_errors=True)
    os.makedirs(tmp, exist_ok=True)
    try:
        for rel in paths:
            cached = os.path.join(args.cache, rel)
            if os.path.isfile(cached):
                copy_file(cached, os.path.join(tmp, rel))
            else:
                live = os.path.join(args.src, rel)
                if os.path.isfile(live):
                    copy_file(live, os.path.join(tmp, rel))
                    print(f'[quantanium] no pristine snapshot for {rel}; '
                          'seeded patch base from live tree')
        env = dict(os.environ)
        env.update({
            'GIT_AUTHOR_NAME': 'quantanium',
            'GIT_AUTHOR_EMAIL': 'quantanium@localhost',
            'GIT_COMMITTER_NAME': 'quantanium',
            'GIT_COMMITTER_EMAIL': 'quantanium@localhost',
        })
        subprocess.run(['git', 'init', '-q'], cwd=tmp, env=env, check=True)
        subprocess.run(['git', 'add', '-A'], cwd=tmp, env=env, check=True)
        subprocess.run(['git', 'commit', '-q', '--allow-empty', '-m', 'pristine'],
                       cwd=tmp, env=env, check=True)
        for p in patches:
            r = subprocess.run(['git', 'am', '-q', '-3', '--whitespace=nowarn', os.path.abspath(p)],
                               cwd=tmp, env=env, capture_output=True, text=True)
            if r.returncode != 0:
                fatal(f'refresh failed applying {os.path.basename(p)}: {r.stderr}')
        updated = 0
        for rel in paths:
            patched = os.path.join(tmp, rel)
            live = os.path.join(args.src, rel)
            if os.path.isfile(patched):
                if not same_file(patched, live):
                    copy_file(patched, live)
                    updated += 1
            elif os.path.exists(live):
                os.remove(live)
                updated += 1
        sync_applied_records(args.src, patches)
        print(f'[quantanium] patch refresh complete: {updated} files updated')
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


def _try_reverse_patch_bytes(tmp: str, patch_bytes: bytes) -> bool:
    chk = subprocess.run(
        ['git', 'apply', '-R', '--check', '--whitespace=nowarn', '-'],
        cwd=tmp, input=patch_bytes, capture_output=True)
    if chk.returncode != 0:
        return False
    app = subprocess.run(
        ['git', 'apply', '-R', '--whitespace=nowarn', '-'],
        cwd=tmp, input=patch_bytes, capture_output=True)
    return app.returncode == 0


def cmd_ensure(args) -> None:
    """Idempotently guarantee every patch is applied to the live tree.

    Used on resumed trees, where the pristine snapshot cache is not part of
    the checkpoint (pack-checkpoint.sh packs only src/). Operates inside a
    tiny sandbox containing only files touched by the patch set so that:
      1. Stacked overlapping patches (e.g. 0010 on top of 0004) are cleanly
         peeled in reverse order before forward-applying all patches;
      2. Previously applied patches modified in a later commit (recorded in
         .quantanium-applied/ or pre-© checkpoints) upgrade cleanly; and
      3. Untouched files on the live tree keep their exact Siso mtimes.
    """
    patches = patch_files(args.patches)
    if not patches:
        fatal(f'no *.patch files found in {args.patches!r}; refusing to '
              'silently continue with an empty patch set')
    paths = touched_paths(patches)
    applied_dir = os.path.join(args.src, '.quantanium-applied')
    tmp = os.path.join(args.src, 'out', 'quantanium-ensure-work')
    shutil.rmtree(tmp, ignore_errors=True)
    os.makedirs(tmp, exist_ok=True)
    try:
        for rel in paths:
            live = os.path.join(args.src, rel)
            if os.path.isfile(live):
                copy_file(live, os.path.join(tmp, rel))

        env = dict(os.environ)
        env.update({
            'GIT_AUTHOR_NAME': 'quantanium',
            'GIT_AUTHOR_EMAIL': 'quantanium@localhost',
            'GIT_COMMITTER_NAME': 'quantanium',
            'GIT_COMMITTER_EMAIL': 'quantanium@localhost',
        })
        subprocess.run(['git', 'init', '-q'], cwd=tmp, env=env, check=True)
        subprocess.run(['git', 'add', '-A'], cwd=tmp, env=env, check=True)
        subprocess.run(['git', 'commit', '-q', '--allow-empty', '-m', 'checkpoint'],
                       cwd=tmp, env=env, check=True)

        skipped = 0
        for p in reversed(patches):
            name = os.path.basename(p)
            candidates = []
            with open(p, 'rb') as fh:
                cur_bytes = fh.read()
            candidates.append(cur_bytes)
            saved = os.path.join(applied_dir, name)
            if os.path.isfile(saved):
                with open(saved, 'rb') as fh:
                    saved_bytes = fh.read()
                if saved_bytes != cur_bytes:
                    candidates.append(saved_bytes)
            if 'Copyright ©'.encode('utf-8') in cur_bytes:
                candidates.append(
                    cur_bytes.replace('Copyright ©'.encode('utf-8'),
                                      'Copyright (C)'.encode('utf-8')))

            for cand in candidates:
                if _try_reverse_patch_bytes(tmp, cand):
                    skipped += 1
                    break

        applied = 0
        for p in patches:
            name = os.path.basename(p)
            ap = os.path.abspath(p)
            fwd = subprocess.run(
                ['git', 'apply', '--check', '--whitespace=nowarn', ap],
                cwd=tmp, capture_output=True, text=True)
            if fwd.returncode != 0:
                fatal(f'ensure failed on {name}: patch is neither already '
                      f'applied nor applicable to this tree: {fwd.stderr.strip()}')
            subprocess.run(
                ['git', 'apply', '--whitespace=nowarn', ap],
                cwd=tmp, check=True)
            applied += 1

        updated = 0
        for rel in paths:
            patched = os.path.join(tmp, rel)
            live = os.path.join(args.src, rel)
            if os.path.isfile(patched):
                if not same_file(patched, live):
                    copy_file(patched, live)
                    updated += 1
            elif os.path.exists(live):
                os.remove(live)
                updated += 1

        sync_applied_records(args.src, patches)
        print(f'[quantanium] patch ensure complete: {applied} verified/applied '
              f'({skipped} peeled), {updated} files updated')
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


def main() -> None:
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest='cmd', required=True)
    s = sub.add_parser('save')
    s.add_argument('--src', required=True)
    s.add_argument('--cache', required=True)
    s.add_argument('patches', nargs='+')

    r = sub.add_parser('refresh')
    r.add_argument('--src', required=True)
    r.add_argument('--cache', required=True)
    r.add_argument('patches', nargs='+')

    e = sub.add_parser('ensure')
    e.add_argument('--src', required=True)
    e.add_argument('patches', nargs='+')

    c = sub.add_parser('copy')
    c.add_argument('--label', default='files')
    c.add_argument('from_dir')
    c.add_argument('to_dir')

    args = ap.parse_args()
    {'save': cmd_save, 'refresh': cmd_refresh, 'ensure': cmd_ensure,
     'copy': cmd_copy}[args.cmd](args)


if __name__ == '__main__':
    main()
