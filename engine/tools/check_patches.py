#!/usr/bin/env python3
# Copyright (C) 2026 Tamal Mitra
# SPDX-License-Identifier: GPL-3.0-only
"""Fast Chromium patch compatibility checker against any upstream tag via Gitiles."""

import argparse
import base64
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request

DIFF_HEADER = re.compile(r'^diff --git a/(.+?) b/(.+?)$', re.M)
RETRY_CODES = {429, 500, 502, 503, 504}


def fetch_with_retry(url: str, attempts: int = 5) -> bytes:
    delay = 1.0
    last_err = None
    for i in range(attempts):
        try:
            req = urllib.request.Request(
                url,
                headers={'User-Agent': 'Quantanium-PatchCheck/1.0'},
            )
            with urllib.request.urlopen(req, timeout=25) as r:
                return base64.b64decode(r.read())
        except urllib.error.HTTPError as e:
            last_err = e
            if e.code not in RETRY_CODES or i == attempts - 1:
                raise
        except Exception as e:
            last_err = e
            if i == attempts - 1:
                raise
        time.sleep(delay)
        delay *= 2.0
    raise last_err  # unreachable


def collect_patches(patch_dir: str):
    return [
        os.path.join(patch_dir, name)
        for name in sorted(os.listdir(patch_dir))
        if name.endswith('.patch')
    ]


def collect_paths(patches):
    paths = set()
    for p in patches:
        with open(p, encoding='utf-8', errors='replace') as f:
            for a, b in DIFF_HEADER.findall(f.read()):
                paths.add(a)
                paths.add(b)
    return sorted(paths)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument('--version', required=True, help='Chromium tag, e.g. 159.0.8154.58')
    parser.add_argument('--patches', default='engine/patches')
    parser.add_argument('--json-out', default='')
    args = parser.parse_args()

    patches = collect_patches(args.patches)
    paths = collect_paths(patches)
    work = tempfile.mkdtemp(prefix='quantanium-patch-check-')
    results = []
    fetch_errors = []
    all_clean = True

    try:
        for rel in paths:
            url = f'https://chromium.googlesource.com/chromium/src/+/refs/tags/{args.version}/{rel}?format=TEXT'
            dst = os.path.join(work, rel)
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            try:
                data = fetch_with_retry(url)
            except Exception as e:  # noqa: BLE001
                # A missing or unfetchable upstream file must not crash the
                # checker: record it, keep the report complete, and let the
                # workflow decide. Run 49175011280 died exactly here with a
                # raw traceback and no report on disk.
                fetch_errors.append({'path': rel, 'error': str(e)[:300]})
                print(f"[FETCH-FAIL] {rel}: {e}")
                continue
            with open(dst, 'wb') as f:
                f.write(data)
            time.sleep(0.15)

        if fetch_errors:
            report = {
                'version': args.version,
                'all_clean': False,
                'fetch_ok': False,
                'fetch_errors': fetch_errors,
                'results': [],
            }
            if args.json_out:
                with open(args.json_out, 'w', encoding='utf-8') as f:
                    json.dump(report, f, indent=2)
            print(f"[quantanium] {len(fetch_errors)} upstream file(s) could not "
                  "be fetched; patch compatibility NOT evaluated this cycle")
            return 3

        env = dict(os.environ)
        env.update({
            'GIT_AUTHOR_NAME': 'quantanium-bot',
            'GIT_AUTHOR_EMAIL': 'bot@quantanium.local',
            'GIT_COMMITTER_NAME': 'quantanium-bot',
            'GIT_COMMITTER_EMAIL': 'bot@quantanium.local',
        })
        subprocess.run(['git', 'init', '-q'], cwd=work, env=env, check=True)
        subprocess.run(['git', 'add', '-A'], cwd=work, env=env, check=True)
        subprocess.run(['git', 'commit', '-q', '--allow-empty', '-m', f'upstream {args.version}'],
                       cwd=work, env=env, check=True)

        for p in patches:
            name = os.path.basename(p)
            proc = subprocess.run(
                ['git', 'am', '-3', '--whitespace=nowarn', os.path.abspath(p)],
                cwd=work, env=env, capture_output=True, text=True
            )
            ok = proc.returncode == 0
            if not ok:
                all_clean = False
                subprocess.run(['git', 'am', '--abort'], cwd=work, env=env, capture_output=True)
            results.append({
                'patch': name,
                'clean': ok,
                'detail': '' if ok else (proc.stderr or proc.stdout).strip()[:400],
            })
            print(f"[{'OK' if ok else 'CONFLICT'}] {name}")
    finally:
        shutil.rmtree(work, ignore_errors=True)

    report = {'version': args.version, 'all_clean': all_clean,
              'fetch_ok': True, 'fetch_errors': [], 'results': results}
    if args.json_out:
        with open(args.json_out, 'w', encoding='utf-8') as f:
            json.dump(report, f, indent=2)

    return 0 if all_clean else 2


if __name__ == '__main__':
    sys.exit(main())
