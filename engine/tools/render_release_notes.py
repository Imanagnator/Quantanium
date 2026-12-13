#!/usr/bin/env python3
# Copyright (C) 2026 Tamal Mitra
# SPDX-License-Identifier: GPL-3.0-only
"""Render the GitHub Release notes body for a finished Quantanium build.

Used by .github/workflows/chromium-publish.yml. Reads the matching section of
CHANGELOG.md so every release page carries the real, written release notes,
states plainly which app package and signing key the build uses (and why a
debug build is marked Pre-release), and prints the APK certificate SHA-256
fingerprint so installs can be verified against docs/KEYSTORE_SETUP.md.

Everything degrades gracefully: no CHANGELOG section, no keytool, or no APK
all produce a note that is still complete, never a failed publish.
"""

from __future__ import annotations

import argparse
import os
import re
import subprocess


def extract_changelog_section(changelog_path: str, version: str, build_code: str = "") -> str:
    """Return the body of the '## [<version>]' section, or '' when absent.

    One version can ship several builds (app-code builds and pipeline-only
    entries all share the same '[1.1.5]' heading style), so the first plain
    match is not necessarily the section describing THIS build. When
    build_code is given, a heading that names it — '## [1.1.5] ... (b11 —'
    — wins; only when no heading names the build does the first version
    heading apply (the pre-build-tag behaviour, kept for compatibility).
    """
    if not version or not os.path.isfile(changelog_path):
        return ""
    with open(changelog_path, encoding="utf-8") as f:
        lines = f.read().splitlines()
    heading = re.compile(r"^##\s*\[" + re.escape(version) + r"\]")
    starts = [i for i, line in enumerate(lines) if heading.match(line)]
    if not starts:
        return ""
    start = starts[0]
    if build_code:
        build_tag = re.compile(r"\bb" + re.escape(str(int(build_code))) + r"\b")
        for i in starts:
            if build_tag.search(lines[i]):
                start = i
                break
    body: list[str] = []
    for line in lines[start + 1 :]:
        if re.match(r"^##\s*\[", line):
            break
        body.append(line)
    text = "\n".join(body).strip("\n")
    # Keep bullet lists verbatim but drop leading/trailing blank lines.
    return text.strip() if text.strip() else ""


def apk_cert_sha256(apk_path: str) -> str:
    """SHA-256 certificate digest of the APK's signing key ('' when unknown)."""
    import shutil as _sh

    if not apk_path or not os.path.isfile(apk_path):
        return ""
    keytool = _sh.which("keytool")
    if not keytool:
        return ""
    try:
        proc = subprocess.run(
            [keytool, "-printcert", "-jarfile", apk_path],
            capture_output=True,
            text=True,
            timeout=120,
            check=True,
        )
        for line in proc.stdout.splitlines():
            m = re.match(r"\s*SHA256:\s*([0-9A-Fa-f:]{95})", line)
            if m:
                return m.group(1).replace(":", "").upper()
    except Exception:
        return ""
    return ""


def chunk_digest(digest: str) -> str:
    """f69df813... -> 'f69df813250726beb5f621905e35c37f1ec5826749cb9d4e6857f5e4de430f2f' grouped."""
    return " ".join(digest[i : i + 8] for i in range(0, len(digest), 8))


def render(
    *,
    version: str,
    build_code: str,
    mode: str,
    arch: str,
    kind: str,
    pin: str,
    package: str,
    sha: str,
    run_id: str,
    repo: str,
    apk_path: str,
    changelog_path: str,
) -> str:
    is_debug = mode == "debug"
    title_anchor = f"Quantanium v{version} (build {build_code})"
    notes: list[str] = []

    notes.append(f"## {title_anchor} — what changed")
    section = extract_changelog_section(changelog_path, version, build_code)
    if section:
        notes.append(section)
    else:
        notes.append(
            f"No CHANGELOG.md section found for v{version}; "
            "see the repository changelog for the full history."
        )

    def block(*lines: str) -> str:
        """Join consecutive lines into one markdown block (tables/code fences)."""
        return "\n".join(lines)

    notes.append("## Build metadata")
    size_mb = ""
    size_bytes = 0
    if apk_path and os.path.isfile(apk_path):
        size_bytes = os.path.getsize(apk_path)
        size_mb = f" ({size_bytes / (1024 * 1024):.0f} MB)"
    notes.append(block(
        "| Field | Value |",
        "| --- | --- |",
        f"| **Quantanium Version** | `{version}` (build {build_code}) |",
        f"| **Chromium Engine** | `{pin}` |",
        f"| **Package ID** | `{package}` |",
        f"| **ABI / Format** | `{arch}` / `{kind}` |",
        f"| **APK size** | {size_bytes:,} bytes{size_mb} — check the downloaded file shows this exact size |",
        f"| **Signing** | {'debug keystore (public, committed) — Pre-release' if is_debug else 'private release keystore (GitHub secret) — Stable'} |",
        f"| **SHA-256 (APK)** | `{sha}` |",
        f"| **Build Run** | #{run_id} |",
        "| **License & Attribution** | `GPL-3.0-only` — Copyright © 2026 **Tamal Mitra** (see `LICENSE`, `NOTICE`, `CREDITS.md`) |",
    ))

    notes.append("## Which app is this?")
    if is_debug:
        notes.append(block(
            f"- This build is signed with the **public debug key** and installs as "
            f"`{package}`. It updates in place over every debug build made since "
            "2026-12-09 — no uninstall needed.",
            "- **Why is this marked Pre-release?** Debug builds are developer "
            "previews for testing new engine work before a stable signing key is "
            "in place. GitHub shows them with an orange **Pre-release** badge so "
            "they never overwrite the **Latest stable** slot; that is deliberate "
            "and safe to install.",
            "- The filename contains `debug` for the same reason — it names the "
            "signing mode, not a broken or unfinished APK.",
        ))
    else:
        notes.append(
            f"- This build is signed with the **private release keystore** (stored "
            f"only as GitHub Actions secrets) and installs as `{package}`. This is "
            "the stable app package; treat its certificate fingerprint below as "
            "the permanent identity of Quantanium."
        )

    digest = apk_cert_sha256(apk_path)
    notes.append("## Install on your phone (works on stock Android and HyperOS/MIUI)")
    install_lines = [
        "1. Download **only the `Quantanium-*.apk` asset** below. Do not download "
        "`libchrome-*.so.zst` (an internal engine-symbol archive) or "
        "`SHA256SUMS.txt` (a checksum list) — neither is installable.",
        "2. **One-time step for phones that still have an OLD Quantanium "
        "(installed before December 9, 2026): uninstall that old app first** "
        "(long-press its icon → Uninstall; the old app may be labeled "
        "`Quantanium` or `Chromium`). Builds from before 2026-12-09 were signed "
        "with a different key, and Android refuses a cross-key update — it "
        "reports this simply as **\"App not installed\"**, so re-downloading the "
        "APK never fixes it. Uninstall once, then install the new APK; every "
        "build made after 2026-12-09 updates in place forever with no uninstall "
        "(see the certificate table in `docs/KEYSTORE_SETUP.md`).",
    ]
    if size_bytes:
        install_lines.append(
            f"3. After the download finishes, open your Files app and check the "
            f"file is exactly **{size_bytes:,} bytes** ({size_bytes / (1024 * 1024):.0f} MB). "
            "A smaller size means the download was interrupted — delete it and "
            "download again. This is the second most common cause of \"App not "
            "installed\" / \"There was a problem parsing the package\" on a "
            "half-gigabyte APK over mobile data.",
        )
    else:
        install_lines.append(
            "3. After the download finishes, compare the downloaded file size "
            "against the **APK size** row in the table above. A smaller size "
            "means the download was interrupted — delete it and download again.",
        )
    install_lines += [
        "4. Tap the APK and confirm the install prompt. This build updates in "
        "place over an existing Quantanium debug install and keeps its data.",
        "5. If HyperOS/MIUI or Play Protect shows a \"blocked\" / \"risky app\" / "
        "\"unknown source\" warning, choose **Details → Install anyway** (or "
        "enable *Install unknown apps* for your browser/Files app once). This "
        "prompt appears because Quantanium is distributed directly instead of "
        "through an app store — it is not a malware verdict.",
        "6. If the installer reports **insufficient storage**, free up roughly "
        "1 GB — the APK is ~500 MB and the installed app needs extra room.",
    ]
    notes.append("\n".join(install_lines))

    notes.append("## Verify your download")
    verify_lines: list[str] = []
    if sha:
        verify_lines += [
            "```bash",
            f"sha256sum Quantanium-*.apk   # must print {sha}",
            "```",
        ]
    if digest:
        verify_lines.append(
            f"Signing certificate SHA-256 (apksigner/keytool), grouped for reading:\n"
            f"`{chunk_digest(digest)}`"
        )
    else:
        verify_lines.append(
            "The APK's signing certificate fingerprint is recorded in "
            "`docs/KEYSTORE_SETUP.md`; verify with "
            "`apksigner verify --print-certs Quantanium-*.apk`."
        )
    verify_lines.append(
        "- Ignore any `quantanium-ckpt-*` files in the Actions tab — those are "
        "internal build checkpoints, not downloads."
    )
    notes.append(block(*verify_lines))

    notes.append(
        f"_Full source: [github.com/{repo}](https://github.com/{repo}) — engine "
        f"tree pinned at Chromium {pin}._"
    )
    return "\n\n".join(part for part in notes if part) + "\n"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", required=True)
    parser.add_argument("--build", required=True)
    parser.add_argument("--mode", required=True, choices=["debug", "release"])
    parser.add_argument("--arch", required=True)
    parser.add_argument("--kind", required=True)
    parser.add_argument("--pin", required=True)
    parser.add_argument("--package", required=True)
    parser.add_argument("--sha", required=True)
    parser.add_argument("--run-id", required=True)
    parser.add_argument("--repo", required=True)
    parser.add_argument("--apk", default="")
    parser.add_argument("--changelog", default="CHANGELOG.md")
    parser.add_argument("--out", required=True)
    args = parser.parse_args()

    body = render(
        version=args.version,
        build_code=args.build,
        mode=args.mode,
        arch=args.arch,
        kind=args.kind,
        pin=args.pin,
        package=args.package,
        sha=args.sha,
        run_id=args.run_id,
        repo=args.repo,
        apk_path=args.apk,
        changelog_path=args.changelog,
    )
    with open(args.out, "w", encoding="utf-8") as f:
        f.write(body)
    print(f"[release-notes] wrote {args.out} ({len(body)} chars)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
