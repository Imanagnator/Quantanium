#!/usr/bin/env python3
# Copyright (C) 2026 Tamal Mitra
# SPDX-License-Identifier: GPL-3.0-only
"""Audits Chromium source for newly added Google/telemetry strings and enabled features."""

import argparse
import os
import re
import sys

STRING_DIRS = [
    "chrome/browser/ui/android/strings",
    "chrome/android/java/res",
    "components/browser_ui/strings/android",
]

FEATURE_FILES = [
    "chrome/browser/flags/android/chrome_feature_list.cc",
    "chrome/browser/ui/ui_features.cc",
    "chrome/common/chrome_features.cc",
    "components/signin/public/base/signin_switches.cc",
    "components/omnibox/common/omnibox_features.cc",
    "components/sync/base/features.cc",
    "components/search/ntp_features.cc",
    "components/feed/feed_feature_list.cc",
    "components/lens/lens_features.cc",
    "components/optimization_guide/core/optimization_guide_features.cc",
    "components/password_manager/core/common/password_manager_features.cc",
    "components/autofill/core/common/autofill_features.cc",
]

TEXT_RE = re.compile(r"\b(Google|Gemini|Chrome)\b")
MSG_RE = re.compile(r'<message\s+name="(IDS_[A-Z0-9_]+)"[^>]*>(.*?)</message>', re.S)
FEAT_RE = re.compile(r"BASE_FEATURE\(\s*k(\w+)\s*,(.*?)\)\s*;", re.S)
FEAT_WORD_RE = re.compile(
    r"Google|Gemini|Glic|Signin|SignIn|Account|Sync|Lens|Aim|AiMode|"
    r"Promo|Discover|Feed|Hats|Survey|Ntp|Optimization|Telemetry|Metrics|Report|Upload|Assistant|Cloud"
)
ENABLED_RE = re.compile(r"ENABLED_BY_DEFAULT|\bENABLED\b|enable_if\(")


def scan_strings(src: str) -> dict:
    found = {}
    for top in STRING_DIRS:
        root = os.path.join(src, top)
        if not os.path.isdir(root):
            continue
        for base, _, names in os.walk(root):
            for name in names:
                if not name.endswith((".grd", ".grdp")):
                    continue
                with open(os.path.join(base, name), encoding="utf-8", errors="replace") as f:
                    body = f.read()
                for m in MSG_RE.finditer(body):
                    text = " ".join(re.sub(r"<[^>]+>", " ", m.group(2)).split())
                    if TEXT_RE.search(text):
                        found["string " + m.group(1)] = text[:140]
    return found


def scan_features(src: str) -> dict:
    found = {}
    for rel in FEATURE_FILES:
        path = os.path.join(src, rel)
        if not os.path.isfile(path):
            continue
        with open(path, encoding="utf-8", errors="replace") as f:
            body = f.read()
        for m in FEAT_RE.finditer(body):
            name, rest = m.group(1), m.group(2)
            if FEAT_WORD_RE.search(name) and ENABLED_RE.search(rest):
                found["feature " + name] = rel
    return found


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--src", default=".")
    parser.add_argument("--known", action="append", default=[])
    parser.add_argument("--update", action="store_true")
    args = parser.parse_args()

    found = {}
    found.update(scan_strings(args.src))
    found.update(scan_features(args.src))

    if args.update and args.known:
        with open(args.known[0], "w", encoding="utf-8") as f:
            for k in sorted(found):
                f.write(k + "\n")
        print(f"[quantanium] google scan baseline written: {len(found)}")
        return 0

    known = set()
    for p in args.known:
        if os.path.isfile(p):
            with open(p, encoding="utf-8") as f:
                known.update(line.strip() for line in f if line.strip())

    new = sorted(k for k in found if k not in known)
    print(f"[quantanium] google scan: {len(new)} new of {len(found)} tracked entries")
    for k in new[:40]:
        print(f"  NEW {k} | {found[k]}")

    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary and new:
        with open(summary, "a", encoding="utf-8") as f:
            f.write("### New Google/Telemetry Entries Detected\n\n")
            for k in new[:50]:
                f.write(f"- `{k}` {found[k].replace('`', chr(39))}\n")
            f.write("\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
