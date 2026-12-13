#!/usr/bin/env python3
# Copyright (C) 2026 Tamal Mitra
# SPDX-License-Identifier: GPL-3.0-only
"""Export lightweight Chromium/AndroidX Java interface jars for fast CI javac checks.

Reads Chromium's Ninja build_config JSON files inside out/Default after a clean
chrome_public_apk/bundle build and packages only interface/header jars
(*.turbine.jar, *.ijar.jar, R jars, android.jar) into a compact .tar.zst bundle
suitable for GitHub Actions artifacts/caches. Any com/quantanium/browser/
entries inside chrome_java.turbine.jar are stripped so subsequent commits
compile against fresh bridge/api/ui sources rather than stale cached headers.
"""

from __future__ import annotations

import argparse
import datetime
import json
import os
import shutil
import subprocess
import sys
import tempfile
import zipfile


def normalize_out_path(out_dir: str, rel_or_abs: str) -> str:
    if os.path.isabs(rel_or_abs):
        return os.path.realpath(rel_or_abs)
    return os.path.realpath(os.path.join(out_dir, rel_or_abs))


def safe_stage_rel(out_dir: str, jar_path: str) -> str:
    rel = os.path.relpath(jar_path, os.path.realpath(out_dir))
    parts = []
    for part in rel.replace("\\", "/").split("/"):
        if part in ("", "."):
            continue
        if part == "..":
            parts.append("_up_")
        else:
            parts.append(part)
    return os.path.join("jars", *parts).replace("\\", "/")


def find_build_config(out_dir: str, preferred_rel: str, glob_suffix: str) -> str | None:
    preferred = os.path.join(out_dir, preferred_rel)
    if os.path.isfile(preferred):
        return preferred
    parent = os.path.dirname(preferred)
    if os.path.isdir(parent):
        for fn in sorted(os.listdir(parent)):
            if fn.endswith(glob_suffix):
                return os.path.join(parent, fn)
    return None


def load_json(path: str) -> dict:
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def strip_quantanium_entries(src_jar: str, dst_jar: str) -> int:
    os.makedirs(os.path.dirname(dst_jar), exist_ok=True)
    stripped = 0
    with zipfile.ZipFile(src_jar, "r") as zin, zipfile.ZipFile(
        dst_jar, "w", compression=zipfile.ZIP_DEFLATED
    ) as zout:
        for info in zin.infolist():
            if info.filename.startswith("com/quantanium/browser/"):
                stripped += 1
                continue
            zout.writestr(info, zin.read(info.filename))
    return stripped


def jar_class_file_major(jar_path: str) -> int:
    """Class-file major version of the jar's first readable .class entry (0 if none).

    Chromium's turbine output is compiled with the JDK version Chromium's
    third_party/jdk pins, which moves between engine pins (159 emits major 69,
    i.e. Java 25). Every class in one jar shares the same target version, so a
    first-entry probe is enough per jar; the exporter records the MAX across
    all staged jars in the manifest so the stub consumer can demand a javac at
    least that new instead of failing with the cryptic
    "class file has wrong version" error.
    """
    try:
        with zipfile.ZipFile(jar_path, "r") as z:
            for name in z.namelist():
                if not name.endswith(".class"):
                    continue
                with z.open(name) as f:
                    header = f.read(8)
                if len(header) < 8 or header[:4] != b"\xca\xfe\xba\xbe":
                    continue
                major = int.from_bytes(header[6:8], "big")
                return major
    except Exception:
        return 0
    return 0


def export_stubs(out_dir: str, pin: str, output_path: str) -> int:
    out_dir = os.path.realpath(out_dir)
    if not os.path.isdir(out_dir):
        print(f"[stubs] ERROR: out directory not found: {out_dir}", file=sys.stderr)
        return 1

    chrome_javac_cfg_path = find_build_config(
        out_dir,
        "gen/chrome/android/chrome_java.javac.build_config.json",
        "chrome_java.javac.build_config.json",
    )
    if not chrome_javac_cfg_path:
        print(
            "[stubs] ERROR: chrome_java.javac.build_config.json not found in out_dir",
            file=sys.stderr,
        )
        return 1

    chrome_javac_cfg = load_json(chrome_javac_cfg_path)
    ui_turbine_path = find_build_config(
        out_dir,
        "gen/quantanium/ui/ui_java.turbine.build_config.json",
        "ui_java.turbine.build_config.json",
    )
    ui_javac_path = find_build_config(
        out_dir,
        "gen/quantanium/ui/ui_java.javac.build_config.json",
        "ui_java.javac.build_config.json",
    )
    api_turbine_path = find_build_config(
        out_dir,
        "gen/quantanium/api/api_java.turbine.build_config.json",
        "api_java.turbine.build_config.json",
    )
    api_javac_path = find_build_config(
        out_dir,
        "gen/quantanium/api/api_java.javac.build_config.json",
        "api_java.javac.build_config.json",
    )

    with tempfile.TemporaryDirectory(prefix="quantanium-stubs-") as stage_dir:
        staged_map: dict[str, str] = {}
        missing_jars: list[str] = []

        def stage_jar_list(items: list[str], *, skip_quantanium_jars: bool = False) -> list[str]:
            out: list[str] = []
            for raw in items:
                if skip_quantanium_jars and "/quantanium/" in raw.replace("\\", "/"):
                    continue
                real = normalize_out_path(out_dir, raw)
                if not os.path.isfile(real):
                    missing_jars.append(raw)
                    continue
                if real not in staged_map:
                    rel = safe_stage_rel(out_dir, real)
                    dst = os.path.join(stage_dir, rel)
                    os.makedirs(os.path.dirname(dst), exist_ok=True)
                    shutil.copy2(real, dst)
                    staged_map[real] = rel
                out.append(staged_map[real])
            return out

        sdk_jars = stage_jar_list(chrome_javac_cfg.get("sdk_interface_jars", []))
        chrome_cp = stage_jar_list(
            chrome_javac_cfg.get("javac_full_interface_classpath", []),
            skip_quantanium_jars=True,
        )

        chrome_turbine_src = os.path.join(
            out_dir, "obj/chrome/android/chrome_java.turbine.jar"
        )
        if os.path.isfile(chrome_turbine_src):
            stripped_rel = "jars/quantanium/chrome_java_upstream.turbine.jar"
            stripped = strip_quantanium_entries(
                chrome_turbine_src, os.path.join(stage_dir, stripped_rel)
            )
            chrome_cp.insert(0, stripped_rel)
            print(
                f"[stubs] packaged chrome_java.turbine.jar (stripped {stripped} quantanium entries)"
            )
        else:
            print(
                f"[stubs] WARN: {chrome_turbine_src} not found; chrome_java classes omitted",
                file=sys.stderr,
            )

        def collect_target(turbine_p: str | None, javac_p: str | None) -> dict:
            t_cfg = load_json(turbine_p) if turbine_p else {}
            j_cfg = load_json(javac_p) if javac_p else {}
            return {
                "turbine_classpath": stage_jar_list(
                    t_cfg.get("interface_classpath", []), skip_quantanium_jars=True
                ),
                "javac_classpath": stage_jar_list(
                    j_cfg.get("javac_full_interface_classpath", []),
                    skip_quantanium_jars=True,
                ),
                "sdk_jars": stage_jar_list(
                    j_cfg.get("sdk_interface_jars", []) or t_cfg.get("sdk_interface_jars", [])
                ),
            }

        max_major = 0
        for rel in staged_map.values():
            max_major = max(max_major, jar_class_file_major(os.path.join(stage_dir, rel)))
        required_java_major = max_major - 44 if max_major else 0

        manifest = {
            "schema": 1,
            "chromium_pin": pin,
            "created_utc": datetime.datetime.now(datetime.timezone.utc).strftime(
                "%Y-%m-%dT%H:%M:%SZ"
            ),
            "sdk_jars": sdk_jars,
            "required_java_major": required_java_major,
            "targets": {
                "api_java": collect_target(api_turbine_path, api_javac_path),
                "ui_java": collect_target(ui_turbine_path, ui_javac_path),
                "chrome_java": {"classpath": chrome_cp},
            },
        }
        print(
            f"[stubs] stubs require javac >= Java {required_java_major}"
            f" (class-file major {max_major})"
        )
        with open(os.path.join(stage_dir, "manifest.json"), "w", encoding="utf-8") as f:
            json.dump(manifest, f, indent=2)

        os.makedirs(os.path.dirname(os.path.realpath(output_path)), exist_ok=True)
        tmp_out = f"{output_path}.tmp.{os.getpid()}"
        zstd_bin = shutil.which("zstd")
        if not zstd_bin:
            print("[stubs] ERROR: zstd binary not found on PATH", file=sys.stderr)
            return 1
        tar_proc = subprocess.Popen(
            ["tar", "-cf", "-", "-C", stage_dir, "manifest.json", "jars"],
            stdout=subprocess.PIPE,
        )
        zstd_proc = subprocess.run(
            [zstd_bin, "-T0", "-9", "-q", "-f", "-o", tmp_out],
            stdin=tar_proc.stdout,
        )
        if tar_proc.stdout is not None:
            tar_proc.stdout.close()
        tar_rc = tar_proc.wait()
        if tar_rc != 0 or zstd_proc.returncode != 0:
            if os.path.exists(tmp_out):
                os.unlink(tmp_out)
            print(
                f"[stubs] ERROR: failed to pack archive (tar={tar_rc}, zstd={zstd_proc.returncode})",
                file=sys.stderr,
            )
            return 1
        os.replace(tmp_out, output_path)
        size_mb = os.path.getsize(output_path) / (1024 * 1024)
        print(
            f"[stubs] exported {len(staged_map)} jars for pin {pin} -> {output_path} ({size_mb:.1f} MB)"
        )
        if missing_jars:
            print(
                f"[stubs] note: skipped {len(missing_jars)} non-jar/missing classpath entries"
            )
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out-dir", required=True, help="Path to Chromium out/Default")
    parser.add_argument("--pin", required=True, help="Pinned Chromium version string")
    parser.add_argument("--output", required=True, help="Output .tar.zst file path")
    args = parser.parse_args()
    return export_stubs(args.out_dir, args.pin, args.output)


if __name__ == "__main__":
    sys.exit(main())
