#!/usr/bin/env python3
# Copyright (C) 2026 Tamal Mitra
# SPDX-License-Identifier: GPL-3.0-only
"""Real javac verification gate for Quantanium's Java targets.

Compiles engine/api (api_java), engine/ui (ui_java), and engine/bridge (inside
chrome_java) against cached Chromium/AndroidX interface stub jars exported
after a successful engine build. Catches missing symbols, changed upstream
method signatures, and broken @Override signatures in seconds during CI
verification, before launching a multi-hour Chromium build.

If no stub archive exists yet for the current chromium.pin (for example before
the first build for a pin completes), exits 0 with a clear skip message unless
--require-stubs is passed.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile


def parse_build_gn_sources(gn_path: str) -> list[str]:
    text = open(gn_path, encoding="utf-8").read()
    m = re.search(r"sources\s*=\s*\[(.*?)\]", text, re.S)
    if not m:
        return []
    base_dir = os.path.dirname(gn_path)
    return [
        os.path.normpath(os.path.join(base_dir, rel))
        for rel in re.findall(r'"([^"]+\.java)"', m.group(1))
    ]


def parse_bridge_sources(gni_path: str, engine_dir: str) -> list[str]:
    text = open(gni_path, encoding="utf-8").read()
    m = re.search(r"quantanium_bridge_java_sources\s*=\s*\[(.*?)\]", text, re.S)
    if not m:
        return []
    out = []
    for label in re.findall(r'"([^"]+\.java)"', m.group(1)):
        prefix = "//quantanium/"
        if not label.startswith(prefix):
            continue
        out.append(os.path.normpath(os.path.join(engine_dir, label[len(prefix) :])))
    return out


def generate_jni_shims(sources: list[str], gen_dir: str) -> list[str]:
    """Generate lightweight *Jni.java shims for @NativeMethods interfaces.

    Returning null from static get() lets javac type-check every call site
    against the exact current Natives interface declaration without needing
    Chromium's jni_zero processor at preflight time.
    """
    shims: list[str] = []
    pkg_re = re.compile(r"^\s*package\s+([\w.]+)\s*;", re.M)
    cls_re = re.compile(
        r"\b(?:public\s+|final\s+|abstract\s+)*(?:final\s+)?class\s+(\w+)\b"
    )
    native_re = re.compile(r"@NativeMethods\s+(?:[\w\s]*\s+)?interface\s+(\w+)\b")

    for src in sources:
        code = open(src, encoding="utf-8").read()
        nm = native_re.search(code)
        if not nm:
            continue
        pm = pkg_re.search(code)
        cm = cls_re.search(code)
        if not pm or not cm:
            continue
        pkg = pm.group(1)
        outer = cm.group(1)
        iface = nm.group(1)
        jni_cls = f"{outer}Jni"
        out_dir = os.path.join(gen_dir, *pkg.split("."))
        os.makedirs(out_dir, exist_ok=True)
        out_file = os.path.join(out_dir, f"{jni_cls}.java")
        with open(out_file, "w", encoding="utf-8") as f:
            f.write(
                f"package {pkg};\n"
                f"final class {jni_cls} {{\n"
                f"  private {jni_cls}() {{}}\n"
                f"  static {outer}.{iface} get() {{\n"
                f"    throw new UnsupportedOperationException(\"CI stub\");\n"
                f"  }}\n"
                f"}}\n"
            )
        shims.append(out_file)
    return shims


def unpack_if_archive(stubs_path: str, work_dir: str) -> str:
    if os.path.isdir(stubs_path):
        return stubs_path
    extract_dir = os.path.join(work_dir, "stubs")
    os.makedirs(extract_dir, exist_ok=True)
    zstd_bin = shutil.which("zstd")
    if not zstd_bin:
        raise RuntimeError("zstd binary not found on PATH")
    zstd_proc = subprocess.Popen(
        [zstd_bin, "-d", "-c", stubs_path], stdout=subprocess.PIPE
    )
    tar_proc = subprocess.run(
        ["tar", "-xf", "-", "-C", extract_dir], stdin=zstd_proc.stdout
    )
    if zstd_proc.stdout is not None:
        zstd_proc.stdout.close()
    if zstd_proc.wait() != 0 or tar_proc.returncode != 0:
        raise RuntimeError(f"Failed to extract {stubs_path}")
    return extract_dir


def resolve_jars(root: str, rels: list[str]) -> list[str]:
    out = []
    for r in rels:
        p = os.path.join(root, r)
        if os.path.isfile(p):
            out.append(p)
    return out


def _rsp_quote(arg: str) -> str:
    return '"' + arg.replace("\\", "\\\\").replace('"', '\\"') + '"'


def run_javac(
    javac_bin: str,
    label: str,
    sources: list[str],
    classpath: list[str],
    sdk_jars: list[str],
    dest_dir: str,
) -> bool:
    os.makedirs(dest_dir, exist_ok=True)
    full_cp = list(classpath)
    for jar in sdk_jars:
        if jar not in full_cp:
            full_cp.append(jar)

    args = [
        "-proc:none",
        "-encoding",
        "UTF-8",
        "-sourcepath",
        ":",
        "-Xlint:-dep-ann",
        "-d",
        dest_dir,
    ]
    if full_cp:
        args.extend(["-classpath", os.pathsep.join(full_cp)])
    args.extend(sources)

    rsp_path = os.path.join(os.path.dirname(dest_dir), f"{os.path.basename(dest_dir)}.rsp")
    with open(rsp_path, "w", encoding="utf-8") as f:
        f.write("\n".join(_rsp_quote(a) for a in args) + "\n")

    proc = subprocess.run([javac_bin, f"@{rsp_path}"], capture_output=True, text=True)
    if proc.returncode != 0:
        print(f"[FAIL] {label}: javac failed with exit code {proc.returncode}", file=sys.stderr)
        if proc.stdout:
            print(proc.stdout, file=sys.stderr)
        if proc.stderr:
            print(proc.stderr, file=sys.stderr)
        return False
    print(f"[OK] {label}: compiled {len(sources)} source file(s)")
    return True


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--stubs",
        default=os.environ.get("QUANTANIUM_JAVA_STUBS_PATH", ""),
        help="Path to extracted Chromium stub directory or quantanium-java-stubs-*.tar.zst",
    )
    parser.add_argument(
        "--require-stubs",
        action="store_true",
        help="Fail instead of skipping if no stub archive is available",
    )
    args = parser.parse_args()

    engine_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    pin = open(os.path.join(engine_dir, "chromium.pin"), encoding="utf-8").read().strip()

    stubs_input = args.stubs
    if not stubs_input:
        default_dir = os.path.join(engine_dir, ".cache", f"java-stubs-{pin}")
        default_tar = os.path.join(
            engine_dir, ".cache", f"quantanium-java-stubs-{pin}.tar.zst"
        )
        if os.path.isfile(os.path.join(default_dir, "manifest.json")):
            stubs_input = default_dir
        elif os.path.isfile(default_tar):
            stubs_input = default_tar

    if not stubs_input or not os.path.exists(stubs_input):
        msg = (
            f"No cached Chromium Java stubs available for pin {pin}; "
            "skipping real javac preflight until an engine build exports them."
        )
        if args.require_stubs:
            print(f"[FAIL] {msg}", file=sys.stderr)
            return 1
        print(f"[SKIP] {msg}")
        return 0

    javac_bin = shutil.which("javac")
    if not javac_bin:
        print("[FAIL] javac binary not found on PATH", file=sys.stderr)
        return 1

    with tempfile.TemporaryDirectory(prefix="quantanium-javac-") as work_dir:
        try:
            stubs_dir = unpack_if_archive(stubs_input, work_dir)
        except Exception as e:
            print(f"[FAIL] {e}", file=sys.stderr)
            return 1

        manifest_path = os.path.join(stubs_dir, "manifest.json")
        if not os.path.isfile(manifest_path):
            print(f"[FAIL] manifest.json missing inside {stubs_dir}", file=sys.stderr)
            return 1

        with open(manifest_path, encoding="utf-8") as f:
            manifest = json.load(f)

        stub_pin = manifest.get("chromium_pin", "")
        if stub_pin != pin:
            msg = (
                f"Stub archive chromium_pin={stub_pin!r} does not match engine/chromium.pin={pin!r}; "
                "skipping stale javac preflight until the new pin builds."
            )
            if args.require_stubs:
                print(f"[FAIL] {msg}", file=sys.stderr)
                return 1
            print(f"[SKIP] {msg}")
            return 0

        # Chromium's pinned JDK emits turbine stubs at its own class-file
        # version (pin 159 -> major 69 -> needs javac >= 25). A mismatch fails
        # every compile with "class file has wrong version N.0" — check the
        # requirement up front and name the fix instead.
        from export_java_stubs import jar_class_file_major

        required_major = manifest.get("required_java_major")
        if not required_major:
            probe_max = 0
            for root, _dirs, files in os.walk(stubs_dir):
                for fn in files:
                    if fn.endswith(".jar"):
                        probe_max = max(
                            probe_max, jar_class_file_major(os.path.join(root, fn))
                        )
            required_major = probe_max - 44 if probe_max else 0
        ver_out = subprocess.run(
            [javac_bin, "-version"], capture_output=True, text=True, timeout=120
        )
        ver_match = re.search(
            r"javac\s+(\d+)", ver_out.stdout + ver_out.stderr
        )
        javac_major = int(ver_match.group(1)) if ver_match else 0
        if required_major and javac_major and javac_major < required_major:
            print(
                f"[FAIL] Chromium stubs for pin {pin} need javac >= Java {required_major}"
                f" (turbine class-file major {required_major + 44}, emitted by the JDK"
                f" Chromium's third_party/jdk pins), but this gate has javac {javac_major}.",
                file=sys.stderr,
            )
            print(
                "Fix: run the gate with JDK "
                f"{required_major}+ (CI: actions/setup-java@v4, distribution temurin,"
                f" java-version '{required_major}'; locally: put a JDK {required_major}+"
                " javac on PATH).",
                file=sys.stderr,
            )
            return 1
        if required_major and javac_major:
            print(
                f"[gate] javac {javac_major} satisfies the stub requirement"
                f" (Java {required_major})."
            )

        targets = manifest.get("targets", {})
        sdk_jars = resolve_jars(stubs_dir, manifest.get("sdk_jars", []))
        if not sdk_jars:
            print("[FAIL] No Android SDK interface jars found in stub manifest", file=sys.stderr)
            return 1

        api_sources = parse_build_gn_sources(os.path.join(engine_dir, "api", "BUILD.gn"))
        ui_sources = parse_build_gn_sources(os.path.join(engine_dir, "ui", "BUILD.gn"))
        bridge_sources = parse_bridge_sources(
            os.path.join(engine_dir, "bridge", "bridge_sources.gni"), engine_dir
        )

        for label, srcs in (
            ("api_java", api_sources),
            ("ui_java", ui_sources),
            ("bridge", bridge_sources),
        ):
            missing = [p for p in srcs if not os.path.isfile(p)]
            if missing:
                print(f"[FAIL] {label}: missing source(s): {missing}", file=sys.stderr)
                return 1

        api_classes = os.path.join(work_dir, "classes_api")
        ui_classes = os.path.join(work_dir, "classes_ui")
        bridge_classes = os.path.join(work_dir, "classes_bridge")
        jni_dir = os.path.join(work_dir, "gen_jni")

        # Prefer the FULL transitive javac classpath over the turbine list.
        # turbine's interface_classpath contains only DIRECT deps, but javac
        # must resolve whole supertype chains: with the 6-jar turbine list,
        # ComponentActivity's LifecycleOwner / ViewModelStoreOwner /
        # SavedStateRegistryOwner / NavigationEventDispatcherOwner supertypes
        # are unreachable and ui_java false-fails (bug reproduced against the
        # real v1.1.4 b9 stubs on 2026-12-13; the 39-jar javac list compiles).
        api_info = targets.get("api_java", {})
        api_cp = resolve_jars(
            stubs_dir,
            api_info.get("javac_classpath") or api_info.get("turbine_classpath", []),
        )
        api_sdk = resolve_jars(stubs_dir, api_info.get("sdk_jars", [])) or sdk_jars
        if not run_javac(javac_bin, "api_java", api_sources, api_cp, api_sdk, api_classes):
            return 1

        ui_info = targets.get("ui_java", {})
        ui_cp = [api_classes] + resolve_jars(
            stubs_dir,
            ui_info.get("javac_classpath") or ui_info.get("turbine_classpath", []),
        )
        ui_sdk = resolve_jars(stubs_dir, ui_info.get("sdk_jars", [])) or sdk_jars
        if not run_javac(javac_bin, "ui_java", ui_sources, ui_cp, ui_sdk, ui_classes):
            return 1

        jni_shims = generate_jni_shims(bridge_sources, jni_dir)
        chrome_info = targets.get("chrome_java", {})
        chrome_cp = (
            [api_classes, ui_classes]
            + resolve_jars(stubs_dir, chrome_info.get("classpath", []))
        )
        if not run_javac(
            javac_bin,
            "chrome_java (quantanium bridge)",
            bridge_sources + jni_shims,
            chrome_cp,
            sdk_jars,
            bridge_classes,
        ):
            return 1

    print("[OK] Quantanium Java compile gate passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
