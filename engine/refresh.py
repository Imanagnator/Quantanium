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
                # The pristine snapshot cache only contains paths that were
                # touched by patches at the time of the last fresh checkout
                # (cmd_save runs once, there). A newly added patch that edits
                # a path no earlier patch touches has no cached pristine copy;
                # seed the working repo from the live tree instead. For such
                # first-touch paths the live file IS the pristine upstream
                # content (nothing else ever modified it), so the patch applies
                # exactly as it would on a fresh checkout. NOTE: re-editing a
                # patch that touches only new paths will NOT re-apply after
                # the first refresh - add a fresh cache entry or the patch
                # must be written against the already-patched state.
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
            if os.path.isfile(patched) and not same_file(patched, live):
                copy_file(patched, live)
                updated += 1
        print(f'[quantanium] patch refresh complete: {updated} files updated')
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


def cmd_ensure(args) -> None:
    """Idempotently guarantee every patch is applied to the live tree.

    Used on resumed trees, where the pristine snapshot cache is not part of
    the checkpoint (pack-checkpoint.sh packs only src/). For each patch:
    if reverse-applying it checks out clean, the post-image is already in
    the tree and it is skipped; otherwise it must forward-apply, or the
    tree state is inconsistent with the patch set and the build stops.
    """
    patches = patch_files(args.patches)
    if not patches:
        fatal(f'no *.patch files found in {args.patches!r}; refusing to '
              'silently continue with an empty patch set')
    applied = 0
    skipped = 0
    for p in patches:
        name = os.path.basename(p)
        rev = subprocess.run(
            ['git', 'apply', '-R', '--check', '--whitespace=nowarn',
             os.path.abspath(p)],
            cwd=args.src, capture_output=True, text=True)
        if rev.returncode == 0:
            skipped += 1
            continue
        fwd = subprocess.run(
            ['git', 'apply', '--check', '--whitespace=nowarn',
             os.path.abspath(p)],
            cwd=args.src, capture_output=True, text=True)
        if fwd.returncode != 0:
            fatal(f'ensure failed on {name}: patch is neither already '
                  f'applied nor applicable to this tree: {fwd.stderr.strip()}')
        subprocess.run(
            ['git', 'apply', '--whitespace=nowarn', os.path.abspath(p)],
            cwd=args.src, check=True)
        applied += 1
    print(f'[quantanium] patch ensure complete: {applied} applied, '
          f'{skipped} already applied')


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
