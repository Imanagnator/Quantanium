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
import time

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


GOOGLESOURCE_FILE_URL = ('https://chromium.googlesource.com/chromium/src/'
                         '+/refs/tags/{tag}/{path}?format=TEXT')


def fetch_pristine(rel, tag):
    """Fetch the pristine upstream content of a path at the pinned tag.

    Quantanium patches are always written against engine/chromium.pin, so
    the file at the pin tag IS the preimage of the first patch that touches
    the path. This repairs drifted files byte-for-byte without needing the
    pristine snapshot cache. Git blob hashes cannot be used here: patches
    record abbreviated hashes and Googlesource rejects them.
    """
    import base64
    import urllib.request
    from urllib.parse import quote
    url = GOOGLESOURCE_FILE_URL.format(tag=quote(tag), path=quote(rel))
    delay = 2.0
    for attempt in range(4):
        try:
            req = urllib.request.Request(
                url, headers={'User-Agent': 'Quantanium-Ensure/1.0'})
            with urllib.request.urlopen(req, timeout=30) as r:
                return base64.b64decode(r.read())
        except Exception as e:  # noqa: BLE001
            if attempt == 3:
                print(f'[quantanium] pristine fetch failed for {rel} at {tag}: '
                      f'{e}')
                return None
            time.sleep(delay)
            delay *= 2.0
    return None


def _fuzz_peel(tmp, patch_path):
    """Remove a patch's changes with GNU patch fuzz matching.

    Last-resort repair for text files whose drift breaks exact reverse
    application. Binary patches are never fuzz-peeled (GNU patch skips
    binary hunks, so this only runs for text content).
    """
    if shutil.which('patch') is None:
        return False
    dry = subprocess.run(
        ['patch', '-R', '-p1', '-F3', '--dry-run', '-i', os.path.abspath(patch_path)],
        cwd=tmp, capture_output=True, text=True)
    if dry.returncode != 0:
        return False
    real = subprocess.run(
        ['patch', '-R', '-p1', '-F3', '-i', os.path.abspath(patch_path)],
        cwd=tmp, capture_output=True, text=True)
    if real.returncode == 0:
        print('[quantanium] ensure: fuzz-peel succeeded; drift residue '
              'outside the patch context may remain and is captured to diag')
    return real.returncode == 0


def _extract_file_patch(patch_path, rel):
    """Isolate the single-file diff section for `rel` from a patch.

    Used by the fuzz-peel fallback so a stacked path can be peeled patch by
    patch without the other files of those patches getting in the way.
    Returns the section bytes or None if the patch does not touch `rel`.
    """
    with open(patch_path, 'rb') as fh:
        raw = fh.read()
    marker = b'diff --git '
    starts = []
    pos = 0
    while True:
        idx = raw.find(marker, pos)
        if idx < 0:
            break
        starts.append(idx)
        pos = idx + len(marker)
    for i, start in enumerate(starts):
        end = starts[i + 1] if i + 1 < len(starts) else len(raw)
        section = raw[start:end]
        first = section.splitlines()[0].decode('utf-8', errors='replace')
        parts = first.split(' ')
        if len(parts) >= 4 and (parts[2] == f'a/{rel}' or
                                parts[3] == f'b/{rel}'):
            return section
    return None


def _diag_drift(diag_dir, patch_name, rel, before_bytes, after_bytes, how):
    """Capture what actually differs on a drifted path so the mystery
    modifier becomes visible in CI artifacts instead of a bare FATAL."""
    import difflib
    if not diag_dir:
        return
    drift_dir = os.path.join(diag_dir, 'ensure-drift')
    os.makedirs(drift_dir, exist_ok=True)
    stamp = time.strftime('%Y%m%d-%H%M%S', time.gmtime())
    safe_rel = rel.replace('/', '_')
    fname = f'{stamp}-{patch_name[:24]}-{safe_rel}.diff'
    diff = difflib.unified_diff(
        before_bytes.decode('utf-8', errors='replace').splitlines(keepends=True),
        after_bytes.decode('utf-8', errors='replace').splitlines(keepends=True),
        fromfile=f'before/{rel}', tofile=f'after/{rel}', n=3)
    body = ''.join(diff)
    with open(os.path.join(drift_dir, fname), 'w', encoding='utf-8') as f:
        f.write(body if body else '(no textual difference — binary drift)\n')
    with open(os.path.join(diag_dir, 'ensure-drift.txt'), 'a',
              encoding='utf-8') as f:
        f.write(f'=== {stamp} {patch_name} {rel} (repair={how}) ===\n')
        f.write((body[:4000] if body else '(no textual difference — binary drift)\n'))
        f.write('\n')


def _diag_note(diag_dir, text):
    if not diag_dir:
        return
    os.makedirs(diag_dir, exist_ok=True)
    with open(os.path.join(diag_dir, 'ensure-drift.txt'), 'a',
              encoding='utf-8') as f:
        f.write(text.rstrip() + '\n')


def cmd_ensure(args) -> None:
    """Idempotently guarantee every patch is applied to the live tree.

    Used on resumed trees, where the pristine snapshot cache may not be
    part of the checkpoint. Operates inside a tiny sandbox containing only
    files touched by the patch set so that:
      1. Stacked overlapping patches (e.g. 0010 on top of 0004) are cleanly
         peeled in reverse order before forward-applying all patches;
      2. Previously applied patches modified in a later commit (recorded in
         .quantanium-applied/ or pre-© checkpoints) upgrade cleanly; and
      3. Untouched files on the live tree keep their exact Siso mtimes.

    Since run 49149354497 the build tree has been observed drifting DURING
    compilation (patch 0015's three paths no longer matched any peel
    candidate or forward application on the next slice, killing every
    subsequent resume in ~3 seconds). ensure therefore self-heals: a patch
    that is neither applied nor applicable triggers a repair round in which
    every touched path is rebuilt from pristine content, sourced in
    priority order from (a) the pristine snapshot cache, (b) the pinned
    upstream tag fetched from Googlesource by path, or (c) a GNU-patch
    fuzz peel for text files. The discarded drift is captured to the diag
    directory before repair so the modifier can be identified from the
    build-error artifact, and a fully successful run seeds the pristine
    cache for future resumes.
    """
    patches = patch_files(args.patches)
    if not patches:
        fatal(f'no *.patch files found in {args.patches!r}; refusing to '
              'silently continue with an empty patch set')
    paths = touched_paths(patches)
    applied_dir = os.path.join(args.src, '.quantanium-applied')
    cache_dir = getattr(args, 'cache', '') or ''
    diag_dir = getattr(args, 'diag_dir', '') or ''
    upstream_tag = getattr(args, 'upstream_tag', '') or ''
    tmp = os.path.join(args.src, 'out', 'quantanium-ensure-work')
    shutil.rmtree(tmp, ignore_errors=True)
    os.makedirs(tmp, exist_ok=True)

    env = dict(os.environ)
    env.update({
        'GIT_AUTHOR_NAME': 'quantanium',
        'GIT_AUTHOR_EMAIL': 'quantanium@localhost',
        'GIT_COMMITTER_NAME': 'quantanium',
        'GIT_COMMITTER_EMAIL': 'quantanium@localhost',
    })

    def candidates_for(p):
        candidates = []
        with open(p, 'rb') as fh:
            cur_bytes = fh.read()
        candidates.append(cur_bytes)
        saved = os.path.join(applied_dir, os.path.basename(p))
        if os.path.isfile(saved):
            with open(saved, 'rb') as fh:
                saved_bytes = fh.read()
            if saved_bytes != cur_bytes:
                candidates.append(saved_bytes)
        if 'Copyright ©'.encode('utf-8') in cur_bytes:
            candidates.append(
                cur_bytes.replace('Copyright ©'.encode('utf-8'),
                                  'Copyright (C)'.encode('utf-8')))
        return candidates

    def build_sandbox():
        shutil.rmtree(tmp, ignore_errors=True)
        os.makedirs(tmp, exist_ok=True)
        for rel in paths:
            live = os.path.join(args.src, rel)
            if os.path.isfile(live):
                copy_file(live, os.path.join(tmp, rel))
        subprocess.run(['git', 'init', '-q'], cwd=tmp, env=env, check=True)
        subprocess.run(['git', 'add', '-A'], cwd=tmp, env=env, check=True)
        subprocess.run(['git', 'commit', '-q', '--allow-empty', '-m', 'checkpoint'],
                       cwd=tmp, env=env, check=True)

    def peel_all():
        peeled = set()
        for p in reversed(patches):
            for cand in candidates_for(p):
                if _try_reverse_patch_bytes(tmp, cand):
                    peeled.add(os.path.basename(p))
                    break
        return peeled

    try:
        touching = {}
        for p in patches:
            for rel in touched_paths([p]):
                touching.setdefault(rel, set()).add(os.path.basename(p))

        build_sandbox()
        peeled = peel_all()

        # Post-peel content of fully-peeled paths is EXACT pristine upstream
        # content (peeling removes precisely the patch changes). Snapshot it
        # once - it stays valid as a repair source across repair rounds.
        pristine_known = {}      # rel -> pristine bytes from verified sources
        for rel in paths:
            if touching[rel] <= peeled and os.path.isfile(os.path.join(tmp, rel)):
                with open(os.path.join(tmp, rel), 'rb') as fh:
                    pristine_known[rel] = fh.read()

        applied = 0
        repairs = 0
        fuzz_paths = set()       # paths whose "pristine" came from fuzz peel
        fetch_failed = set()     # (rel, tag) pairs that already failed this run
        p_idx = 0
        while p_idx < len(patches):
            p = patches[p_idx]
            name = os.path.basename(p)
            ap = os.path.abspath(p)
            fwd = subprocess.run(
                ['git', 'apply', '--check', '--whitespace=nowarn', ap],
                cwd=tmp, capture_output=True, text=True)
            if fwd.returncode == 0:
                subprocess.run(
                    ['git', 'apply', '--whitespace=nowarn', ap],
                    cwd=tmp, check=True)
                applied += 1
                p_idx += 1
                continue
            max_repairs = max(5, len(patches) + 2)
            if repairs >= max_repairs:
                _diag_note(diag_dir,
                           f'=== FATAL {name}: neither applied nor applicable '
                           f'after {repairs} repair rounds; forward stderr: '
                           f'{fwd.stderr.strip()[:1500]} ===')
                fatal(f'ensure failed on {name} after {repairs} repair '
                      f'rounds: patch is neither already applied nor '
                      f'applicable to this tree: {fwd.stderr.strip()}')
            repairs += 1
            print(f'[quantanium] ensure: {name} is neither already applied '
                  f'nor applicable; attempting drift repair (round {repairs})')
            print(f'[quantanium] ensure: forward-check stderr: '
                  f'{fwd.stderr.strip()[:1200]}')
            p_paths = touched_paths([p])

            # Build a pristine source for EVERY touched path. Fully peeled
            # paths already have exact upstream content in pristine_known;
            # the failing patch's remaining paths come from the cache, the
            # pinned upstream tag, or (text, single-touch only) fuzz peel.
            rebuild = dict(pristine_known)
            for rel in p_paths:
                if rel in rebuild:
                    continue
                drifted = b''
                live_file = os.path.join(tmp, rel)
                if os.path.isfile(live_file):
                    with open(live_file, 'rb') as fh:
                        drifted = fh.read()
                pristine = None
                how = ''
                if cache_dir:
                    cached = os.path.join(cache_dir, rel)
                    if os.path.isfile(cached):
                        with open(cached, 'rb') as fh:
                            pristine = fh.read()
                        how = 'cache'
                if pristine is None and upstream_tag:
                    if (rel, upstream_tag) not in fetch_failed:
                        fetched = fetch_pristine(rel, upstream_tag)
                        if fetched is not None:
                            pristine = fetched
                            how = f'upstream:{upstream_tag}'
                        else:
                            fetch_failed.add((rel, upstream_tag))
                if pristine is not None:
                    _diag_drift(diag_dir, name, rel, drifted, pristine, how)
                    rebuild[rel] = pristine
                    pristine_known[rel] = pristine

            missing = [rel for rel in p_paths if rel not in rebuild]
            if missing:
                # Fuzz fallback, per path: strip EVERY patch touching the
                # path off its live content with GNU patch fuzz matching
                # (single-file patch sections, reverse order). Residue
                # outside the patch contexts may remain; such paths are
                # flagged and never seeded into the pristine cache.
                for rel in missing:
                    scratch = tmp + '-fuzz'
                    shutil.rmtree(scratch, ignore_errors=True)
                    os.makedirs(scratch)
                    live = os.path.join(args.src, rel)
                    if not os.path.isfile(live):
                        _diag_note(diag_dir,
                                   f'=== UNREPAIRABLE {name} {rel}: drifted '
                                   f'path missing from the tree and no '
                                   f'pristine source available ===')
                        fatal(f'ensure cannot repair {name}: drifted path '
                              f'{rel} is missing from the tree and has no '
                              f'pristine source')
                    copy_file(live, os.path.join(scratch, rel))
                    with open(os.path.join(scratch, rel), 'rb') as fh:
                        drifted_live = fh.read()
                    subprocess.run(['git', 'init', '-q'], cwd=scratch,
                                   env=env, check=True)
                    for cand_p in reversed(patches):
                        if os.path.basename(cand_p) not in touching[rel]:
                            continue
                        section = _extract_file_patch(cand_p, rel)
                        if section is None:
                            _diag_note(diag_dir,
                                       f'=== UNREPAIRABLE {name} {rel}: '
                                       f'cannot isolate the file section in '
                                       f'{os.path.basename(cand_p)} ===')
                            fatal(f'ensure cannot repair {name}: cannot '
                                  f'isolate {rel} inside '
                                  f'{os.path.basename(cand_p)} for fuzz peel')
                        sf = os.path.join(scratch, 'section.patch')
                        with open(sf, 'wb') as fh:
                            fh.write(section)
                        if not _fuzz_peel(scratch, sf):
                            _diag_note(diag_dir,
                                       f'=== UNREPAIRABLE {name} {rel}: fuzz '
                                       f'peel of '
                                       f'{os.path.basename(cand_p)} failed; '
                                       f'live size={len(drifted_live)} ===')
                            fatal(f'ensure cannot repair {name}: fuzz peel '
                                  f'of {os.path.basename(cand_p)} failed for '
                                  f'{rel} (no pristine source available)')
                    result_file = os.path.join(scratch, rel)
                    with open(result_file, 'rb') as fh:
                        fuzz_result = fh.read()
                    _diag_drift(diag_dir, name, rel, drifted_live, fuzz_result,
                                'fuzz')
                    rebuild[rel] = fuzz_result
                    fuzz_paths.add(rel)
                    print(f'[quantanium] ensure: {rel} repaired by fuzz peel; '
                          f'residue possible, excluded from cache seeding')
                    shutil.rmtree(scratch, ignore_errors=True)

            # Full rebuild: every touched path now holds pristine content,
            # so the forward phase re-applies the whole stack cleanly. This
            # discards the drift by design; the diag diffs above captured it.
            build_sandbox()
            for rel, content in rebuild.items():
                dst = os.path.join(tmp, rel)
                os.makedirs(os.path.dirname(dst), exist_ok=True)
                with open(dst, 'wb') as fh:
                    fh.write(content)
            subprocess.run(['git', 'add', '-A'], cwd=tmp, env=env, check=True)
            subprocess.run(
                ['git', 'commit', '-q', '--allow-empty',
                 '-m', 'pristine-rebuild'], cwd=tmp, env=env, check=True)
            peeled = set()
            applied = 0
            p_idx = 0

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

        # Seed the pristine snapshot cache for future resumes. fuzz-peeled
        # paths are never seeded: fuzz residue must not poison the cache.
        seeded = 0
        if cache_dir:
            os.makedirs(cache_dir, exist_ok=True)
            for rel, content in pristine_known.items():
                if rel in fuzz_paths:
                    continue
                dst = os.path.join(cache_dir, rel)
                if os.path.isfile(dst):
                    continue
                os.makedirs(os.path.dirname(dst), exist_ok=True)
                with open(dst, 'wb') as fh:
                    fh.write(content)
                seeded += 1

        sync_applied_records(args.src, patches)
        print(f'[quantanium] patch ensure complete: {applied} verified/applied '
              f'({len(peeled)} peeled), {updated} files updated, '
              f'{repairs} repair rounds, {seeded} cache entries seeded')
        if repairs:
            print(f'[quantanium] WARNING: tree drift was repaired this run; '
                  f'see diag/ensure-drift.txt to identify what modified the '
                  f'patched files during the previous compile')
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
    e.add_argument('--cache', default='',
                   help='pristine snapshot cache dir; read for repair and '
                        'seeded with upstream content on success')
    e.add_argument('--diag-dir', default='',
                   help='directory for drift diagnostics (ensure-drift.txt)')
    e.add_argument('--upstream-tag', default='',
                   help='Chromium tag the patches target (engine/chromium.pin); '
                        'enables pristine fetch repair when the cache misses')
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
