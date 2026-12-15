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
     published release (no accidental downgrade builds);
  8. binary AndroidManifest.xml cross-check: package, versionCode and
     versionName inside the APK must equal metadata.json, targetSdk must
     satisfy the Android install floor (>= 24), and extractNativeLibs=false
     must agree with the actual lib/*.so zip storage. metadata.json is written
     by the same pipeline that builds the APK — only the manifest is what
     Android actually reads, so the two are verified against each other.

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

# Android 15+ refuses to install apps whose targetSdkVersion is below this
# floor (Android 14 set the floor at 23). Chromium 159 targets 37; this check
# only guards against a future manifest regression.
ANDROID_TARGET_SDK_FLOOR = 24


def _axml_string_pool(buf: bytes, off: int) -> list[str]:
    """Parse an Android binary-XML string pool (UTF-8 or UTF-16)."""
    str_count, _style_count, flags = struct.unpack_from("<III", buf, off + 8)
    strings_start = struct.unpack_from("<I", buf, off + 20)[0]
    utf8 = bool(flags & (1 << 8))
    offsets = struct.unpack_from("<%dI" % str_count, buf, off + 28)
    base = off + strings_start
    out: list[str] = []
    for o in offsets:
        p = base + o
        if utf8:
            # optional 16-bit-style length prefix, then an 8-bit length
            if buf[p] & 0x80:
                p += 2
            else:
                p += 1
            if buf[p] & 0x80:
                n = ((buf[p] & 0x7F) << 8) | buf[p + 1]
                p += 2
            else:
                n = buf[p]
                p += 1
            out.append(buf[p:p + n].decode("utf-8", "replace"))
        else:
            u16len = struct.unpack_from("<H", buf, p)[0]
            if u16len & 0x8000:
                u16len = ((u16len & 0x7FFF) << 16) | struct.unpack_from("<H", buf, p + 2)[0]
                p += 4
            else:
                p += 2
            out.append(buf[p:p + 2 * u16len].decode("utf-16-le", "replace"))
    return out


def parse_axml_tags(data: bytes) -> dict[str, list[dict]]:
    """Parse compiled binary XML; return tag name -> list of attribute maps.

    Attribute values are decoded for the types Android manifests actually use
    (string refs, ints, booleans); anything else keeps a typed placeholder.
    """
    strings: list[str] | None = None
    tags: dict[str, list[dict]] = {}
    off = 0
    while off + 8 <= len(data):
        ctype, hsize, csize = struct.unpack_from("<HHI", data, off)
        if ctype == 0x0003:  # document wrapper spans the whole buffer
            off += hsize
            continue
        if ctype == 0x0001:
            strings = _axml_string_pool(data, off)
        elif ctype == 0x0102:  # start element
            p = off + hsize
            name_idx = struct.unpack_from("<I", data, p + 4)[0]
            attr_start, attr_size, attr_count = struct.unpack_from("<HHH", data, p + 8)
            tag = strings[name_idx] if strings and name_idx != 0xFFFFFFFF else "?"
            amap: dict = {}
            for i in range(attr_count):
                ao = p + attr_start + i * attr_size
                _ns, a_name, a_raw = struct.unpack_from("<III", data, ao)
                _vsize, _res0, v_type, v_data = struct.unpack_from("<HBBI", data, ao + 12)
                name = strings[a_name] if strings and a_name != 0xFFFFFFFF else "?"
                raw = strings[a_raw] if strings and a_raw != 0xFFFFFFFF else None
                if v_type == 0x03:
                    val = strings[v_data] if strings and v_data < len(strings) else raw
                elif v_type in (0x10, 0x11):
                    val = v_data if v_data < 0x80000000 else v_data - (1 << 32)
                elif v_type == 0x12:
                    val = bool(v_data)
                else:
                    val = raw if raw is not None else ("type:0x%02x,data:%d" % (v_type, v_data))
                if raw is not None:
                    val = raw
                amap[name] = val
            tags.setdefault(tag, []).append(amap)
        off += csize
    return tags


def manifest_facts(axml: bytes) -> dict:
    """Install-relevant attributes straight from the binary manifest."""
    tags = parse_axml_tags(axml)
    manifest = (tags.get("manifest") or [{}])[0]
    uses_sdk = (tags.get("uses-sdk") or [{}])[0]
    application = (tags.get("application") or [{}])[0]
    return {
        "package": manifest.get("package"),
        "version_code": manifest.get("versionCode"),
        "version_name": manifest.get("versionName")
        if isinstance(manifest.get("versionName"), str) else None,
        "min_sdk": uses_sdk.get("minSdkVersion")
        if isinstance(uses_sdk.get("minSdkVersion"), int) else None,
        "target_sdk": uses_sdk.get("targetSdkVersion")
        if isinstance(uses_sdk.get("targetSdkVersion"), int) else None,
        "extract_native_libs": application.get("extractNativeLibs")
        if isinstance(application.get("extractNativeLibs"), bool) else None,
    }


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


def pkcs7_cert_sha256(der: bytes) -> list[str]:
    """Extract X.509 certificates from a DER PKCS#7 SignedData (stdlib only).

    Returns the SHA-256 digest of each certificate so the caller can compare
    the v1 (JAR) signer identity against the v2/v3 signing-block identity.
    A v1/v2/v3 identity mismatch is INSTALL_PARSE_FAILED_INCONSISTENT_
    CERTIFICATES, whose user-facing text is exactly 'App not installed as
    package appears to be invalid'.
    """
    def _len(b: bytes, p: int) -> tuple[int, int]:
        l0 = b[p]
        p += 1
        if l0 & 0x80:
            n = l0 & 0x7F
            if n == 0 or p + n > len(b):
                raise ValueError("unsupported DER length (indefinite or truncated)")
            l0 = int.from_bytes(b[p:p + n], "big")
            p += n
        if p + l0 > len(b):
            raise ValueError("truncated DER element")
        return l0, p

    out: list[str] = []
    p = 0
    if p >= len(der) or der[p] != 0x30:
        raise ValueError("not a DER SEQUENCE (ContentInfo)")
    p += 1
    _total, p = _len(der, p)
    if p >= len(der) or der[p] != 0x06:
        raise ValueError("expected contentType OID")
    p += 1
    olen, p = _len(der, p)
    p += olen
    if p >= len(der) or der[p] not in (0xA0, 0x80):
        return out  # data-only content info; no certificates
    p += 1
    _elen, p = _len(der, p)
    if p >= len(der) or der[p] != 0x30:
        raise ValueError("expected SignedData SEQUENCE")
    p += 1
    _slen, p = _len(der, p)
    if p < len(der) and der[p] == 0x02:          # version INTEGER
        p += 1
        vlen, p = _len(der, p)
        p += vlen
    if p < len(der) and der[p] == 0x31:          # digestAlgorithms SET OF
        p += 1
        dlen, p = _len(der, p)
        p += dlen
    if p < len(der) and der[p] == 0x30:          # contentInfo SEQUENCE
        p += 1
        clen, p = _len(der, p)
        p += clen
    if p < len(der) and der[p] in (0xA0, 0x80):  # [0] certificates
        p += 1
        ctlen, p = _len(der, p)
        end = p + ctlen
        while p + 2 <= end and der[p] == 0x30:
            tagpos = p
            p += 1
            certlen, nxt = _len(der, p)
            # the certificate DER includes its own tag + length bytes
            out.append(hashlib.sha256(der[tagpos:nxt + certlen]).hexdigest())
            p = nxt + certlen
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
            infos = z.infolist()
            # Android's ziparchive rejects duplicate entry names outright.
            seen: set[str] = set()
            dups: list[str] = []
            for zi in infos:
                if zi.filename in seen and zi.filename not in dups:
                    dups.append(zi.filename)
                seen.add(zi.filename)
            rep.check(not dups, "no duplicate ZIP entries",
                      f"duplicate ZIP entries (ziparchive refuses them): {dups[:6]}")
            first_off = min(zi.header_offset for zi in infos) if infos else 0
            rep.check(first_off == 0,
                      "first local ZIP entry starts at offset 0 (no prepended junk)",
                      f"first local header at offset {first_off} — prepended data breaks "
                      "signature verification offsets")
            # every native library, not only libchrome.so: Android 15+ devices
            # with 16 KB page kernels refuse misaligned or compressed .so
            bad_so: list[str] = []
            for zi in infos:
                if zi.filename.startswith("lib/") and zi.filename.endswith(".so"):
                    off2 = entry_data_offset(apk, zi)
                    if zi.compress_type != 0 or off2 % 16384 != 0:
                        bad_so.append(f"{zi.filename}(@{off2 % 16384})")
            rep.check(not bad_so,
                      "all lib/**/*.so stored uncompressed and 16 KB page-aligned",
                      f"native libs that would fail Android 15+ install: {bad_so[:6]}")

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
            axml_bytes = z.read("AndroidManifest.xml") if "AndroidManifest.xml" in names else None
            facts = manifest_facts(axml_bytes) if axml_bytes else {}
    except zipfile.BadZipFile:
        rep.fail("not a valid ZIP (truncated download or damaged artifact?)")
        return rep

    # 8. binary AndroidManifest.xml cross-check against metadata.json
    if facts:
        want_pkg = ("com.quantanium.browser.debug" if mode == "debug"
                    else "com.quantanium.browser")
        rep.check(facts.get("package") == want_pkg,
                  f"manifest package is {facts.get('package')}",
                  f"manifest package {facts.get('package')!r} != {want_pkg!r} "
                  "— installs land in the wrong app slot / never update in place")
        if meta.get("version_code") is not None and facts.get("version_code") is not None:
            rep.check(int(facts["version_code"]) == int(meta["version_code"]),
                      f"manifest versionCode equals metadata ({facts['version_code']})",
                      f"manifest versionCode {facts['version_code']} != metadata "
                      f"{meta['version_code']} — Android reads the MANIFEST value; "
                      "a lower value here makes every update a refused downgrade")
        if int(facts.get("version_code") or 0) > 2147483647:
            rep.fail("manifest versionCode exceeds the 32-bit Android limit")
        if meta.get("version_name") and facts.get("version_name"):
            rep.check(facts["version_name"] == meta["version_name"],
                      f"manifest versionName equals metadata ({facts['version_name']!r})",
                      f"manifest versionName {facts['version_name']!r} != metadata "
                      f"{meta['version_name']!r} — Settings > About would show the "
                      "wrong build identity")
        if facts.get("target_sdk") is not None:
            rep.check(int(facts["target_sdk"]) >= ANDROID_TARGET_SDK_FLOOR,
                      f"manifest targetSdkVersion {facts['target_sdk']} >= "
                      f"{ANDROID_TARGET_SDK_FLOOR} (Android install floor)",
                      f"manifest targetSdkVersion {facts['target_sdk']} < "
                      f"{ANDROID_TARGET_SDK_FLOOR} — Android 14+ refuses the install")
    if facts.get("extract_native_libs") is False:
        with zipfile.ZipFile(apk) as z2:
            lib_ok = all(i.compress_type == 0 for i in z2.infolist()
                         if i.filename.startswith("lib/") and i.filename.endswith(".so"))
        rep.check(lib_ok,
                  "extractNativeLibs=false matches uncompressed lib/*.so storage",
                  "manifest says extractNativeLibs=false but some lib/*.so is "
                  "compressed — install fails with INSTALL_FAILED_INVALID_APK")

    # 9. installer-blocking manifest attributes. testOnly APKs are refused by
    # the normal installer with exactly 'App not installed as package appears
    # to be invalid'; sharedUserId packages fail on mixed signatures.
    if axml_bytes:
        all_tags = parse_axml_tags(axml_bytes)
        app_attrs = (all_tags.get("application") or [{}])[0]
        manifest_attrs = (all_tags.get("manifest") or [{}])[0]
        if app_attrs.get("testOnly") is True:
            rep.fail("manifest android:testOnly=true — the normal installer refuses "
                     "test-only APKs ('package appears to be invalid'); only "
                     "'adb install -t' accepts them")
        if manifest_attrs.get("sharedUserId") is not None:
            rep.fail("manifest declares sharedUserId — mixed-signature shared-UID "
                     "packages fail to install or update "
                     "(INSTALL_FAILED_SHARED_USER_INCOMPATIBLE)")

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

    # Cross-scheme certificate consistency: the v1 (JAR) signer must be the
    # same identity as v2/v3. Android refuses mixed-identity APKs with
    # INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES, whose user-facing text
    # is exactly 'App not installed as package appears to be invalid'.
    v1_files = sorted(n for n in names if n.startswith("META-INF/") and n.count("/") == 1
                      and n.upper().endswith((".RSA", ".DSA", ".EC")))
    if v1_files and certs:
        v1_digests: set[str] = set()
        with zipfile.ZipFile(apk) as z1:
            for nm in v1_files:
                try:
                    v1_digests.update(pkcs7_cert_sha256(z1.read(nm)))
                except Exception as exc:  # noqa: BLE001 — corrupt PKCS#7 is itself a finding
                    rep.fail(f"v1 signature block unreadable in {nm}: {exc}")
        if v1_digests:
            rep.check(bool(v1_digests & set(certs)),
                      "v1 (JAR) signing certificate matches the v2/v3 identity",
                      "v1/v2/v3 CERTIFICATE MISMATCH — Android refuses such APKs with "
                      "INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES")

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

    # 7. monotonicity + signing-identity continuity against the previous
    # published release. The version_code check refuses accidental downgrades;
    # the certificate check refuses ANY signing-identity drift — the exact
    # defect class that made every post-2026-12-09 build refuse to update over
    # the pre-Dec-9 install ("App not installed as package appears to be
    # invalid" on the device).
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
            prev_cert = (prev.get("signing_cert_sha256") or "").lower()
            if prev_cert:
                actual_cert = ""
                try:
                    pairs2 = parse_signing_block(data)
                    found = signing_block_certs(pairs2.get(SIGNATURE_SCHEME_V2, b"")) or \
                        signing_block_certs(pairs2.get(SIGNATURE_SCHEME_V3, b""))
                    actual_cert = found[0].lower() if found else ""
                except ValueError:
                    actual_cert = ""
                rep.check(bool(actual_cert) and actual_cert == prev_cert,
                          f"signing certificate continues the previous release's "
                          f"identity ({prev_cert[:16]}...)",
                          "SIGNING IDENTITY DRIFT vs the previous release: every "
                          "user updating in place would be refused with 'App not "
                          f"installed as package appears to be invalid'. previous "
                          f"{prev_cert}, this build {actual_cert}")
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
