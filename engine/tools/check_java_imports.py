#!/usr/bin/env python3
# Copyright (C) 2026 Tamal Mitra
# SPDX-License-Identifier: GPL-3.0-only
"""Static import-coverage gate for Quantanium's Java targets.

Catches, minutes after a push and long before the multi-hour Chromium build,
the bug class that killed CI twice:

  1. Missing GN dependency: engine Java importing an androidx package that is
     not declared in its BUILD.gn deps. Full javac may resolve such classes
     transitively, but Chromium's turbine header pass (ui_java__header) only
     sees the interface jars of *declared* deps, so the build dies early with
     "symbol not found androidx...". Run 48956811583 failed exactly this way
     on androidx.core.view.WindowInsetsCompat.
  2. Bridge code importing an org.chromium class that does not exist at the
     pinned engine tag (bridge sources compile inside chrome_java, where all
     Chromium deps are available, so a bad import surfaces only at compile
     time of the full build).

Evidence sources for a bridge org.chromium import (any one suffices):
  a. the class file exists upstream at the pinned tag (probed via Gitiles,
     .java first, then .kt — Kotlin classes are importable from Java);
  b. the class is added or modified by a Quantanium patch (it exists in the
     PATCHED tree that actually compiles, e.g. ExtensionsToolbarCoordinator
     from patch 0004; vanilla-upstream probes alone would false-fail these);
  c. the exact import already compiled in the last fully green CI build
     (imports that cannot be probed because they are generated, template or
     Kotlin-moved classes, e.g. org.chromium.chrome.R, TaskTraits). The
     reference commit is GREEN_PROVEN_SHA.

Rules enforced for standalone targets (engine/ui:ui_java, engine/api:api_java):
  - every androidx import maps to exactly one GN label which must appear in
    that target's deps;
  - org.chromium imports are rejected (standalone targets must stay
    decoupled from engine internals).

Exit codes: 0 clean, 1 findings. Network trouble degrades to [WARN], never
to a false failure.
"""

import argparse
import base64
import json
import os
import re
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request

RETRY_CODES = {429, 500, 502, 503, 504}

# Last fully green CI build of the engine (run 48840561490, v1.0.1-b2).
# Every org.chromium import present in the bridge sources of this commit
# compiled successfully on CI and is therefore trusted by this gate.
GREEN_PROVEN_SHA = "9eef18abb9ed055a4967c46445741660b2533a73"

# androidx package prefix -> exact GN label in //third_party/androidx.
ANDROIDX_LABELS = {
    "androidx.activity": "//third_party/androidx:androidx_activity_activity_java",
    "androidx.annotation": "//third_party/androidx:androidx_annotation_annotation_java",
    "androidx.core": "//third_party/androidx:androidx_core_core_java",
    "androidx.fragment": "//third_party/androidx:androidx_fragment_fragment_java",
}

# androidx packages chrome_java already carries; bridge may use these freely.
CHROME_ANDROIDX_ALLOWLIST = (
    "androidx.activity",
    "androidx.annotation",
    "androidx.appcompat",
    "androidx.core",
    "androidx.fragment",
    "androidx.lifecycle",
    "androidx.recyclerview",
    "androidx.viewpager2",
    "androidx.window",
)

# Non-chrome packages always available to bridge (build-time tooling).
BRIDGE_TRUSTED_PREFIXES = ("org.jni_zero.", "org.chromium.build.")


def chromium_candidate_roots(pkg: str, cls_file: str):
    """Ordered candidate upstream paths for an org.chromium class."""
    parts = pkg.split(".")
    cands = []

    def hit(prefix, path):
        # A class may sit directly inside the mapped package
        # (org.chromium.url.GURL) or a subpackage (org.chromium.base.task.X).
        return pkg.startswith(prefix) or pkg == prefix.rstrip(".")

    if hit("org.chromium.base.", pkg):
        cands.append(f"base/android/java/src/{pkg.replace('.', '/')}/{cls_file}")
    elif hit("org.chromium.url.", pkg):
        cands.append(f"url/android/java/src/{pkg.replace('.', '/')}/{cls_file}")
    elif hit("org.chromium.content_public.", pkg):
        cands.append(
            f"content/public/android/java/src/{pkg.replace('.', '/')}/{cls_file}"
        )
    elif hit("org.chromium.device.", pkg):
        cands.append(f"services/device/public/java/src/{pkg.replace('.', '/')}/{cls_file}")
    elif hit("org.chromium.ui.", pkg):
        cands.append(f"ui/android/java/src/{pkg.replace('.', '/')}/{cls_file}")
    elif hit("org.chromium.components.", pkg):
        second = parts[3] if len(parts) > 3 else ""
        cands.append(f"components/{second}/android/java/src/{pkg.replace('.', '/')}/{cls_file}")
        cands.append(f"components/{second}/java/src/{pkg.replace('.', '/')}/{cls_file}")
        # Components with submodules, e.g. org.chromium.components.browser_ui.
        # styles.ChromeColors -> components/browser_ui/styles/android/java/src/...
        if len(parts) > 4:
            cands.append(
                f"components/{second}/{parts[4]}/android/java/src/{pkg.replace('.', '/')}/{cls_file}"
            )
    else:
        # chrome.* classes live in several trees; probe the standard roots.
        cands.append(f"chrome/android/java/src/{pkg.replace('.', '/')}/{cls_file}")
        rest = parts[4:]  # after org.chromium.chrome.browser
        if rest and rest[0] == "ui":
            # Classes under chrome.browser.ui.X map to
            # chrome/browser/ui/android/<X...>/java/src/... — the 'ui' segment
            # is implicit in the directory layout.
            rest = rest[1:]
        if rest and rest[0] == "android" and len(rest) > 1:
            # Classes under chrome.browser.ui.android.<mod> map to the same
            # chrome/browser/ui/android/<mod>/... tree (the 'android' segment
            # stays in the package but is the module root, e.g.
            # chrome.browser.ui.android.bars_common.TabSwitcherDrawable).
            cands.append(
                f"chrome/browser/ui/android/{'/'.join(rest[1:])}/java/src/{pkg.replace('.', '/')}/{cls_file}"
            )
        # Nested ui modules: chrome/browser/ui/android/<mod...>/java/src/...
        for depth in range(1, min(4, len(rest)) + 1):
            mod = "/".join(rest[:depth])
            cands.append(
                f"chrome/browser/ui/android/{mod}/java/src/{pkg.replace('.', '/')}/{cls_file}"
            )
        # Split-out browser modules: chrome/browser/<mod>/android/java/src/...
        # and non-android subfolder modules like chrome/browser/tab/java/src/...
        for depth in range(1, min(4, len(rest)) + 1):
            mod = "/".join(rest[:depth])
            cands.append(
                f"chrome/browser/{mod}/android/java/src/{pkg.replace('.', '/')}/{cls_file}"
            )
            cands.append(
                f"chrome/browser/{mod}/java/src/{pkg.replace('.', '/')}/{cls_file}"
            )
    seen, out = set(), []
    for c in cands:
        if c not in seen:
            seen.add(c)
            out.append(c)
    return out


class Probe:
    """Gitiles existence prober with cache and soft network failures."""

    def __init__(self, tag: str):
        self.tag = tag
        self.cache_file = os.path.join(
            tempfile.gettempdir(), f"quantanium-imports-{tag}.json"
        )
        self.cache = {}
        if os.path.exists(self.cache_file):
            try:
                with open(self.cache_file, encoding="utf-8") as f:
                    self.cache = json.load(f)
            except Exception:
                self.cache = {}
        self.network_ok = True

    def save(self):
        try:
            with open(self.cache_file, "w", encoding="utf-8") as f:
                json.dump(self.cache, f)
        except Exception:
            pass

    def _fetch(self, url: str):
        last = None
        for attempt in range(3):
            try:
                req = urllib.request.Request(
                    url, headers={"User-Agent": "Quantanium-ImportGate/1.0"}
                )
                with urllib.request.urlopen(req, timeout=25) as r:
                    return base64.b64decode(r.read())
            except urllib.error.HTTPError as e:
                if e.code == 404:
                    return None
                last = e
                if e.code not in RETRY_CODES:
                    raise
            except Exception as e:  # timeouts, reset, DNS...
                last = e
            time.sleep(1.0 + attempt)
        raise last  # network-class failure

    def exists(self, rel_path: str):
        """True / False / None (None = network trouble, do not hard-fail)."""
        key = f"{self.tag} {rel_path}"
        if key in self.cache:
            return self.cache[key]
        url = (
            f"https://chromium.googlesource.com/chromium/src/+/"
            f"refs/tags/{self.tag}/{rel_path}?format=TEXT"
        )
        try:
            data = self._fetch(url)
        except Exception:
            self.network_ok = False
            return None
        ok = data is not None and len(data) > 0
        self.cache[key] = ok
        return ok


def parse_build_gn(path: str):
    """Extract android_library targets: name -> {sources, deps}."""
    text = open(path, encoding="utf-8").read()
    targets = {}
    for m in re.finditer(r'android_library\("([\w]+)"\)\s*\{', text):
        name = m.group(1)
        depth, i = 1, m.end()
        while i < len(text) and depth:
            if text[i] == "{":
                depth += 1
            elif text[i] == "}":
                depth -= 1
            i += 1
        body = text[m.end(): i - 1]
        sources = re.findall(r'"([^"]+\.java)"', body)
        deps = re.findall(r'"(//[^"]+)"', body)
        targets[name] = {
            "sources": [
                os.path.normpath(os.path.join(os.path.dirname(path), s))
                for s in sources
            ],
            "deps": deps,
        }
    return targets


def patch_touched_java_files(patch_dir: str):
    """Java/Kotlin paths added or modified by Quantanium patches — they exist
    in the patched tree even though vanilla upstream does not have them."""
    touched = set()
    header = re.compile(r"^diff --git a/(.+?) b/(.+?)$", re.M)
    for name in sorted(os.listdir(patch_dir)):
        if not name.endswith(".patch"):
            continue
        text = open(os.path.join(patch_dir, name), encoding="utf-8", errors="replace").read()
        for a, b in header.findall(text):
            for p in (a, b):
                if p.endswith((".java", ".kt")):
                    touched.add(p)
    return touched


def green_proven_imports(engine_dir: str):
    """org.chromium imports of the bridge sources at the green-build commit —
    each one compiled successfully on CI, so it is trusted."""
    proven = set()
    repo_root = os.path.dirname(engine_dir)  # git paths are repo-relative
    bridge = os.path.join(engine_dir, "bridge", "java", "src")
    for dirpath, _, files in os.walk(bridge):
        for fn in files:
            if not fn.endswith(".java"):
                continue
            rel = os.path.relpath(os.path.join(dirpath, fn), repo_root)
            try:
                blob = subprocess.run(
                    ["git", "-C", repo_root, "show", f"{GREEN_PROVEN_SHA}:{rel}"],
                    capture_output=True,
                    text=True,
                    check=True,
                ).stdout
            except Exception:
                continue  # file did not exist at the green commit
            for is_static, imp in re.findall(
                r"^\s*import\s+(static\s+)?([\w.]+)\s*;", blob, re.M
            ):
                cls = imp.rsplit(".", 1)[0] if is_static else imp
                if cls.startswith("org.chromium."):
                    proven.add(cls)
    return proven


def collect_findings():
    findings = []
    # Resolve the engine directory from this script's location so the gate
    # works from any working directory (repo root locally, checkout root in CI).
    engine = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    pin = open(os.path.join(engine, "chromium.pin"), encoding="utf-8").read().strip()
    probe = Probe(pin)
    patched = patch_touched_java_files(os.path.join(engine, "patches"))
    proven = green_proven_imports(engine)

    # 1. Standalone targets: strict androidx dep coverage.
    standalone = {
        "ui_java": os.path.join(engine, "ui", "BUILD.gn"),
        "api_java": os.path.join(engine, "api", "BUILD.gn"),
    }
    for name, gn in standalone.items():
        if not os.path.exists(gn):
            findings.append((name, "FAIL", f"missing BUILD.gn: {gn}"))
            continue
        target = parse_build_gn(gn)[name]
        for src in target["sources"]:
            if not os.path.exists(src):
                findings.append((name, "FAIL", f"source listed in BUILD.gn not found: {src}"))
                continue
            imports = re.findall(
                r"^\s*import\s+(static\s+)?([\w.]+)\s*;",
                open(src, encoding="utf-8").read(),
                re.M,
            )
            for is_static, imp in imports:
                cls = imp.rsplit(".", 1)[0] if is_static else imp
                if cls.endswith(".*"):
                    findings.append((name, "WARN", f"{os.path.basename(src)}: wildcard import {imp} not verifiable"))
                    continue
                if cls.startswith(("java.", "javax.", "android.")):
                    continue
                if cls.startswith("com.quantanium.browser."):
                    base = cls.replace(".", "/")
                    if not any(
                        os.path.exists(os.path.join(engine, t, "java", "src", base + ".java"))
                        for t in ("ui", "api", "bridge")
                    ):
                        findings.append((name, "FAIL", f"{os.path.basename(src)}: import {imp} does not match any engine source file"))
                    continue
                if cls.startswith("androidx."):
                    label = next((v for k, v in ANDROIDX_LABELS.items() if cls.startswith(k)), None)
                    if label is None:
                        findings.append((name, "FAIL", f"{os.path.basename(src)}: androidx import {imp} has no GN label mapping — extend ANDROIDX_LABELS"))
                    elif label not in target["deps"]:
                        findings.append((name, "FAIL", f"{os.path.basename(src)}: import {imp} requires {label} which is NOT in {name} deps (turbine header pass will fail: 'symbol not found')"))
                    else:
                        findings.append((name, "OK", f"{os.path.basename(src)}: {imp} covered by {label}"))
                    continue
                if cls.startswith("org.chromium."):
                    findings.append((name, "FAIL", f"{os.path.basename(src)}: standalone target {name} must not import engine internals ({imp}); move the code to bridge/ or declare an explicit dep"))
                    continue
                findings.append((name, "WARN", f"{os.path.basename(src)}: unrecognized import {imp} (not verified)"))

    # 2. Bridge sources: compile inside chrome_java; verify each org.chromium
    #    import against upstream / patched tree / green-build provenance.
    bridge_dir = os.path.join(engine, "bridge", "java", "src")
    for dirpath, _, files in os.walk(bridge_dir):
        for fn in sorted(files):
            if not fn.endswith(".java"):
                continue
            src = os.path.join(dirpath, fn)
            for is_static, imp in re.findall(
                r"^\s*import\s+(static\s+)?([\w.]+)\s*;",
                open(src, encoding="utf-8").read(),
                re.M,
            ):
                cls = imp.rsplit(".", 1)[0] if is_static else imp
                if cls.endswith(".*"):
                    findings.append(("bridge", "WARN", f"{fn}: wildcard import {imp} not verifiable"))
                    continue
                if cls.startswith("androidx."):
                    if not cls.startswith(CHROME_ANDROIDX_ALLOWLIST):
                        findings.append(("bridge", "WARN", f"{fn}: {imp} outside the chrome_java androidx allowlist"))
                    continue
                if cls.startswith(BRIDGE_TRUSTED_PREFIXES):
                    continue
                if cls.startswith("org.chromium.") and cls.rsplit(".", 1)[1] == "R":
                    # Generated resource R classes (e.g.
                    # org.chromium.chrome.browser.toolbar.R) have no upstream
                    # .java source; they exist by construction for any res
                    # target chrome_java links.
                    findings.append(("bridge", "OK", f"{fn}: {imp} generated resource R class"))
                    continue
                if not cls.startswith("org.chromium."):
                    continue
                if cls in proven:
                    findings.append(("bridge", "OK", f"{fn}: {imp} proven by green build {GREEN_PROVEN_SHA[:7]}"))
                    continue
                pkg, simple = cls.rsplit(".", 1)
                cands = chromium_candidate_roots(pkg, simple + ".java")
                # Nested Java/Kotlin types (e.g. pkg.Outer.Inner) live inside
                # the enclosing top-level Outer.java / Outer.kt file.
                parts = cls.split(".")
                for idx in range(len(parts) - 1):
                    if parts[idx] and parts[idx][0].isupper():
                        outer_pkg = ".".join(parts[:idx])
                        outer_simple = parts[idx]
                        cands += chromium_candidate_roots(outer_pkg, outer_simple + ".java")
                        break
                cands = list(dict.fromkeys(cands))
                cands += [c[:-5] + ".kt" for c in list(cands)]
                # Patched tree: the class is added/modified by a Quantanium patch.
                if any(c in patched for c in cands):
                    findings.append(("bridge", "OK", f"{fn}: {imp} exists in the patched tree (Quantanium patch)"))
                    continue
                states = [probe.exists(c) for c in cands]
                if any(s is True for s in states):
                    found = cands[states.index(True)]
                    findings.append(("bridge", "OK", f"{fn}: {imp} exists upstream ({found})"))
                elif all(s is False for s in states):
                    findings.append(("bridge", "FAIL", f"{fn}: import {imp} NOT found at engine pin {pin} (upstream, patched tree and green-build provenance all miss it); tried: {', '.join(cands[:6])}..."))
                else:
                    findings.append(("bridge", "WARN", f"{fn}: network trouble checking {imp}; skipped (fail-soft)"))
    probe.save()
    return findings


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    args = parser.parse_args()
    findings = collect_findings()
    fails = 0
    for target, level, msg in findings:
        print(f"[{level}] {target}: {msg}")
        if level == "FAIL":
            fails += 1
    print(
        f"\nJava import gate: {fails} failure(s), "
        f"{sum(1 for _, l, _ in findings if l == 'WARN')} warning(s), "
        f"{sum(1 for _, l, _ in findings if l == 'OK')} verified"
    )
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
