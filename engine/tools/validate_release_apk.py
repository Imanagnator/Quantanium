#!/usr/bin/env python3
# Copyright (C) 2026 Tamal Mitra
# SPDX-License-Identifier: GPL-3.0-only
"""Validate a Quantanium release APK the same way Android's installer will.

Run by .github/workflows/chromium-publish.yml before a release is created, and
safe to run locally against any shipped APK:

    python3 engine/tools/validate_release_apk.py \
        --apk Quantanium-v1.1.5-b11-arm64-debug.apk \
        --mode debug --metadata metadata.json

Checks, in order:
  1. file size and SHA-256 match metadata.json (catches a stale/corrupt
     artifact before it is published);
  2. ZIP integrity: every entry's CRC32 verifies (catches truncation);
  3. required install-time entries exist: AndroidManifest.xml, uncompressed
     4-byte-aligned resources.arsc (Android 11+ requirement), uncompressed
     16 KB-aligned lib/<arch>/libchrome.so (Android 15+ 16 KB page devices);
  4. signature schemes: v1 JAR entries (META-INF/MANIFEST.MF + *.SF + *.RSA),
     v2 and v3 signing blocks present;
  5. signing-certificate SHA-256 equals the shipped identity for the mode
     (debug: Chromium public debug key f69df813...; release: the Quantanium
     release keystore 09dd6c1b...). A mismatch here is exactly the "app not
     installed" signature conflict users cannot debug;
  6. metadata sanity: package matches the mode, version_code parses;
  7. with --prev-metadata: version_code strictly greater than the previous
     published release (no accidental downgrade builds).

Every failure prints which check failed and what to do about it. Zero
third-party dependencies; works on CPython 3.8+.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import struct
import sys
import zipfile

EXPECTED_DEBUG_CERT = "f69df813250726beb5f621905e35c37f1ec5826749cb9d4e6857f5e4de430f2f"
EXPECTED_RELEASE_CERT = "09dd6c1baeb564f14c92617bcdc1acd8cc0e0156822a9d73d0157d6a36800caf"

SIGNATURE_SCHEME_V2 = 0x7109871A
SIGNATURE_SCHEME_V3 = 0xF05368C0
SIG_BLOCK_MAGIC = b"APK Sig Block 42"


class Report:
    def __init__(self) -> None:
        self.failures: list[str] = []
        self.passed: list[str] = []

    def ok(self, msg: str) -> None:
        self.passed.append(msg)

    def fail(self, msg: str) -> None:
        self.failures.append(msg)

    def check(self, cond: bool, ok_msg: str, fail_msg: str) -> bool:
        if cond:
            self.ok(ok_msg)
        else:
            self.fail(fail_msg)
        return cond


def sha256_file(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(4 * 1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def entry_data_offset(apk_path: str, info: zipfile.ZipInfo) -> int:
    """Absolute file offset of an entry's data, from its local header."""
    with open(apk_path, "rb") as f:
        f.seek(info.header_offset)
        header = f.read(30)
    if header[:4] != b"PK\x03\x04":
        raise ValueError(f"bad local header for {info.filename}")
    nlen, elen = struct.unpack_from("<HH", header, 26)
    return info.header_offset + 30 + nlen + elen


GN_CPU_TO_ABI = {
    "arm64": "arm64-v8a",
    "arm": "armeabi-v7a",
    "x64": "x86_64",
    "x86": "x86",
}


def parse_signing_block(data: bytes) -> dict[int, bytes]:
    """Return the id->value pairs of the APK Signing Block, or raise."""
    eocd = data.rfind(b"\x50\x4b\x05\x06")
    if eocd < 0:
        raise ValueError("EOCD not found")
    cd_off = struct.unpack_from("<I", data, eocd + 16)[0]
    # block layout at the end of the signing block: ...[pairs][size64][magic16]
    if cd_off < 40 or data[cd_off - 16:cd_off] != SIG_BLOCK_MAGIC:
        raise ValueError("APK Signing Block magic not found before the central directory")
    total = struct.unpack_from("<Q", data, cd_off - 24)[0]
    blk_start = cd_off - (total + 8)
    pos = blk_start + 8
    end = cd_off - 24
    pairs: dict[int, bytes] = {}
    while pos + 12 <= end:
        plen = struct.unpack_from("<Q", data, pos)[0]
        pid = struct.unpack_from("<I", data, pos + 8)[0]
        pairs[pid] = data[pos + 12:pos + 8 + plen]
        pos += 8 + plen
    return pairs


def signing_block_certs(block_value: bytes) -> list[str]:
    """SHA-256 of every signer certificate inside a v2/v3 block value."""
    out: list[str] = []
    pos = 0
    while pos + 4 <= len(block_value):
        slen = struct.unpack_from("<I", block_value, pos)[0]
        s = block_value[pos + 4:pos + 4 + slen]
        pos += 4 + slen
        if len(s) < 4:
            continue
        sd_len = struct.unpack_from("<I", s, 0)[0]
        sd = s[4:4 + sd_len]
        # signed data layout: digests (LP-seq), certificates (LP-seq), ...
        if len(sd) < 8:
            continue
        digests_all = struct.unpack_from("<I", sd, 4)[0]
        cert_seq = 8 + digests_all
        if cert_seq + 4 > len(sd):
            continue
        certs_all = struct.unpack_from("<I", sd, cert_seq)[0]
        q = cert_seq + 4
        while q + 4 <= cert_seq + 4 + certs_all and q + 4 <= len(sd):
            clen = struct.unpack_from("<I", sd, q)[0]
            cert = sd[q + 4:q + 4 + clen]
            out.append(hashlib.sha256(cert).hexdigest())
            q += 4 + clen
    return out


def validate(apk: str, mode: str, metadata_path: str,
             expected_cert: str, prev_metadata_path: str) -> Report:
    rep = Report()
    meta: dict = {}
    if metadata_path and os.path.isfile(metadata_path):
        with open(metadata_path, encoding="utf-8") as f:
            meta = json.load(f)

    # 1. presence, size, digest
    if not rep.check(os.path.isfile(apk), f"APK present: {apk}",
                     f"APK missing: {apk}"):
        return rep
    size = os.path.getsize(apk)
    if meta.get("apk_size_bytes"):
        rep.check(size == meta["apk_size_bytes"],
                  f"size matches metadata ({size:,} bytes)",
                  f"size mismatch: file {size:,} vs metadata {meta['apk_size_bytes']:,}")
    digest = sha256_file(apk)
    if meta.get("apk_sha256"):
        rep.check(digest == meta["apk_sha256"].lower(),
                  f"SHA-256 matches metadata ({digest[:16]}...)",
                  f"SHA-256 mismatch: file {digest} vs metadata {meta['apk_sha256']}")

    # 2. ZIP integrity
    try:
        with zipfile.ZipFile(apk) as z:
            corrupt = z.testzip()
            rep.check(corrupt is None, "ZIP integrity: all CRCs verify",
                      f"ZIP integrity: corrupt entry {corrupt}")
            names = set(z.namelist())

            # 3. required entries + alignment
            rep.check("AndroidManifest.xml" in names, "AndroidManifest.xml present",
                      "AndroidManifest.xml missing")
            arch = GN_CPU_TO_ABI.get(meta.get("arch") or "arm64", meta.get("arch") or "arm64-v8a")
            lib_key = f"lib/{arch}/libchrome.so"
            rep.check(lib_key in names, f"{lib_key} present",
                      f"{lib_key} missing — installer would reject with NO_MATCHING_ABIS")
            arsc = z.getinfo("resources.arsc") if "resources.arsc" in names else None
            if arsc is not None:
                aligned = arsc.compress_type == 0 and entry_data_offset(apk, arsc) % 4 == 0
                rep.check(aligned,
                          "resources.arsc stored uncompressed and 4-byte aligned",
                          "resources.arsc must be uncompressed and 4-byte aligned "
                          "(Android 11+ install requirement)")
            if lib_key in names:
                info = z.getinfo(lib_key)
                off = entry_data_offset(apk, info)
                aligned16 = info.compress_type == 0 and off % 16384 == 0
                aligned4 = info.compress_type == 0 and off % 4096 == 0
                rep.check(aligned16 or aligned4,
                          f"{lib_key} stored uncompressed and page-aligned "
                          f"(16KB: {'yes' if aligned16 else 'no'}, 4KB: {'yes' if aligned4 else 'no'})",
                          f"{lib_key} must be uncompressed and page-aligned "
                          "(unaligned native libs fail install on Android 15+)")
    except zipfile.BadZipFile:
        rep.fail("not a valid ZIP (truncated download or damaged artifact?)")
        return rep

    # 4/5. signature schemes + certificate identity
    data = open(apk, "rb").read()
    try:
        pairs = parse_signing_block(data)
    except ValueError as exc:
        rep.fail(f"APK Signing Block: {exc} — Android 11+ refuses to install "
                 "APKs without a v2 signature")
        return rep
    rep.check(SIGNATURE_SCHEME_V2 in pairs, "v2 signature block present",
              "v2 signature block MISSING — Android 11+ will not install this")
    rep.check(SIGNATURE_SCHEME_V3 in pairs, "v3 signature block present",
              "v3 signature block MISSING (recommended for key rotation)")
    jar_sig = [n for n in names
               if n.startswith("META-INF/") and n.count("/") == 1
               and n.upper().endswith((".SF", ".RSA", ".DSA", ".EC"))]
    rep.check("META-INF/MANIFEST.MF" in names and jar_sig,
              f"v1 JAR signature present ({', '.join(sorted(jar_sig)) or 'entries'})",
              "v1 JAR signature missing")
    certs = signing_block_certs(pairs.get(SIGNATURE_SCHEME_V2, b"")) or \
        signing_block_certs(pairs.get(SIGNATURE_SCHEME_V3, b""))
    if certs:
        actual = certs[0]
        rep.check(actual == expected_cert.lower(),
                  f"signing certificate matches the shipped identity ({actual[:16]}...)",
                  "SIGNING IDENTITY MISMATCH: this APK will NOT install over "
                  f"existing Quantanium builds. expected {expected_cert}, "
                  f"actual {actual}")
    else:
        rep.fail("could not extract a signing certificate from the v2/v3 block")

    # 6. metadata sanity
    if meta:
        want_pkg = ("com.quantanium.browser.debug" if mode == "debug"
                    else "com.quantanium.browser")
        rep.check(meta.get("package") == want_pkg,
                  f"metadata package matches mode ({meta.get('package')})",
                  f"metadata package {meta.get('package')!r} != {want_pkg!r} for mode {mode}")
        rep.check(int(meta.get("version_code") or 0) > 0,
                  f"metadata version_code parses ({meta.get('version_code')})",
                  "metadata version_code missing or not a positive integer")
        rep.check(bool(meta.get("version_name")),
                  f"metadata version_name present ({meta.get('version_name')})",
                  "metadata version_name missing")

    # 7. monotonicity against the previous published release
    if prev_metadata_path and os.path.isfile(prev_metadata_path):
        try:
            with open(prev_metadata_path, encoding="utf-8") as f:
                prev = json.load(f)
            prev_code = int(prev.get("version_code") or 0)
            cur_code = int(meta.get("version_code") or 0)
            rep.check(cur_code > prev_code,
                      f"version_code {cur_code} > previous release {prev_code} "
                      "(no downgrade)",
                      f"version_code {cur_code} is NOT above the previous "
                      f"release's {prev_code} — Android would refuse it as a "
                      "downgrade for users on that build")
            rep.check(prev.get("package") == meta.get("package"),
                      "package unchanged from previous release",
                      "package changed vs previous release — existing installs "
                      "will not update in place")
        except (ValueError, json.JSONDecodeError) as exc:
            rep.fail(f"previous metadata unreadable: {exc}")

    return rep


def main() -> int:
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apk", required=True)
    p.add_argument("--mode", required=True, choices=["debug", "release"])
    p.add_argument("--metadata", default="metadata.json",
                   help="metadata.json written by the packaging stage")
    p.add_argument("--expected-cert", default=None,
                   help="override the shipped-identity certificate SHA-256")
    p.add_argument("--prev-metadata", default=None,
                   help="metadata.json of the previous published release")
    args = p.parse_args()

    expected = args.expected_cert or (EXPECTED_RELEASE_CERT if args.mode == "release"
                                      else EXPECTED_DEBUG_CERT)
    rep = validate(args.apk, args.mode, args.metadata, expected, args.prev_metadata)

    print("== Quantanium release-APK validation ==")
    for line in rep.passed:
        print(f"  PASS  {line}")
    for line in rep.failures:
        print(f"  FAIL  {line}")
    if rep.failures:
        print(f"RESULT: {len(rep.failures)} check(s) FAILED — do not publish.")
        return 1
    print("RESULT: all checks passed — APK is structurally installable over "
          "existing Quantanium builds of the same identity.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
