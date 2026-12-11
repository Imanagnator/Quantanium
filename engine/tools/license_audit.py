#!/usr/bin/env python3
# Copyright (C) 2026 Tamal Mitra
# SPDX-License-Identifier: GPL-3.0-only
"""Verifies that Quantanium's GPL-3.0 license, Section 7 attribution, and copyright headers are intact."""

import os
import sys

COPYRIGHT = "Copyright (C) 2026 Tamal Mitra"
SPDX = "SPDX-License-Identifier: GPL-3.0-only"

SOURCE_EXTS = (".java", ".kt", ".cc", ".h", ".py", ".sh", ".gn", ".gni", ".yml", ".yaml")
NATIVE_ATTRIBUTION_FILES = (
    "engine/patches/0015-Add-Quantanium-attribution-to-About-settings.patch",
)


def main() -> int:
    errors = []

    for required in ("LICENSE", "NOTICE", "CREDITS.md"):
        if not os.path.isfile(required):
            errors.append(f"Missing required legal file: {required}")

    if os.path.isfile("LICENSE"):
        lic = open("LICENSE", encoding="utf-8", errors="replace").read()
        if "GNU GENERAL PUBLIC LICENSE" not in lic or "Version 3, 29 June 2007" not in lic:
            errors.append("LICENSE must retain verbatim GNU GPL v3.0 text")

    for doc in ("NOTICE", "CREDITS.md"):
        if os.path.isfile(doc):
            body = open(doc, encoding="utf-8", errors="replace").read()
            if "Tamal Mitra" not in body or "GPL-3.0" not in body or "Section 7" not in body:
                errors.append(f"{doc} is missing Tamal Mitra / GPL-3.0 / Section 7 attribution terms")

    for root_dir in ("engine", ".github/workflows", ".github/actions", ".github/scripts", "app/src/main/java"):
        if not os.path.isdir(root_dir):
            continue
        for base, _, files in os.walk(root_dir):
            if "engine/patches" in base.replace("\\", "/"):
                continue
            for fn in sorted(files):
                if not fn.endswith(SOURCE_EXTS):
                    continue
                path = os.path.join(base, fn)
                head = open(path, encoding="utf-8", errors="replace").read(600)
                if COPYRIGHT not in head or SPDX not in head:
                    errors.append(f"Missing copyright/SPDX header in {path}")

    for attr_path in NATIVE_ATTRIBUTION_FILES:
        if not os.path.isfile(attr_path):
            errors.append(f"Missing native in-app attribution file: {attr_path}")
        else:
            body = open(attr_path, encoding="utf-8", errors="replace").read()
            if "Tamal Mitra" not in body or "GPL-3.0-only" not in body:
                errors.append(f"Missing in-app author attribution in {attr_path}")

    if errors:
        for err in errors:
            print(f"[FAIL] {err}", file=sys.stderr)
        return 1

    print("[OK] License, Section 7 attribution, source headers, and in-app credit verified")
    return 0


if __name__ == "__main__":
    sys.exit(main())
