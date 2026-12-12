#!/usr/bin/env python3
# Copyright (C) 2026 Tamal Mitra
# SPDX-License-Identifier: GPL-3.0-only
"""Quantanium CI Doctor — automatic build-failure autopsy.

Reads one or more CI job logs, extracts the failure signals, matches them
against the recorded failure-pattern knowledge base
(engine/ci/failure_patterns.json) and produces:

  * a human-readable Markdown diagnosis (for the GitHub run summary), and
  * a machine-readable JSON findings file.

Every failure Quantanium has ever hit is recorded in the knowledge base
with the run id it was recorded from, so the next occurrence is diagnosed
in seconds instead of another manual log-reading session. Failures that
do not match any recorded pattern are emitted as pattern skeletons
(--record-json) so they can be added to the knowledge base after being
diagnosed once — that is the "record working patterns and apply them"
loop.

Usage:
  python3 engine/tools/ci_doctor.py --log build.log --report diag.md
  python3 engine/tools/ci_doctor.py --log-dir logs/ --report diag.md \
      --json findings.json --record-json new-patterns.json
"""

import argparse
import json
import re
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_PATTERNS = REPO_ROOT / "engine" / "ci" / "failure_patterns.json"

# Signals worth extracting from a raw CI log. Ordered by specificity.
SIGNAL_PATTERNS = [
    ("gh-error", re.compile(r"##\[error\]\s*(.*)")),
    ("compile-error", re.compile(r"(?:^|\s)error:\s*(.*)")),
    ("ninja-failed", re.compile(r"FAILED:\s*(.*)")),
    ("ninja-stopped", re.compile(r"ninja: build stopped.*")),
    ("fatal", re.compile(r"fatal(?: error)?:\s*(.*)")),
    ("exception", re.compile(r"(?:java\.lang\.|org\.json\.|java\.io\.)\w*Exception:\s*(.*)")),
]

MAX_SIGNALS = 60  # keep the report readable


def extract_signals(log_text):
    """Return [(kind, line_no, text)] for lines that carry failure signals."""
    signals = []
    for i, line in enumerate(log_text.splitlines(), start=1):
        # GitHub logs are timestamp-prefixed; strip a leading timestamp so
        # regexes see the same text locally and in CI.
        body = re.sub(r"^\d{4}-\d{2}-\d{2}T[\d:.]+Z?\s*", "", line)
        for kind, rx in SIGNAL_PATTERNS:
            m = rx.search(body)
            if m:
                text = m.group(1).strip() if m.groups() else body.strip()
                if text:
                    signals.append((kind, i, text))
                break
    return signals


def dedupe(signals):
    seen = set()
    out = []
    for kind, line_no, text in signals:
        key = (kind, text)
        if key not in seen:
            seen.add(key)
            out.append((kind, line_no, text))
    return out


def match_patterns(signals, patterns, log_text):
    """Match extracted signals against the knowledge base.

    Returns (matched, unmatched_signal_texts). Pattern regexes run against
    the full log text so multi-line signatures work, and the match line is
    attributed to the first signal line containing the same text.
    """
    matched = []
    matched_texts = set()
    for pat in patterns:
        try:
            rx = re.compile(pat["match_regex"])
        except re.error as exc:
            print(f"[ci-doctor] WARNING: bad regex in pattern "
                  f"{pat.get('id', '?')}: {exc}", file=sys.stderr)
            continue
        m = rx.search(log_text)
        if not m:
            continue
        groups = [g or "" for g in m.groups()]
        subs = {f"m{i+1}": g for i, g in enumerate(groups)}
        head = m.group(0).splitlines()[0][:120]
        line_no = 0
        for kind, ln, text in signals:
            if head[:60] in text or text[:60] in head:
                line_no = ln
                break
        matched.append({
            "pattern_id": pat.get("id", "unknown"),
            "title": pat.get("title", ""),
            "root_cause": pat.get("root_cause", "").format(**subs),
            "fix": pat.get("fix", "").format(**subs),
            "prevention": pat.get("prevention", ""),
            "recorded_from": pat.get("recorded_from", ""),
            "line_no": line_no,
        })
        if m.group(0):
            matched_texts.add(m.group(0).splitlines()[0][:200])
    unmatched = []
    for kind, ln, text in signals:
        if any(t[:120] in text or text[:120] in t for t in matched_texts):
            continue
        unmatched.append({"kind": kind, "line_no": ln, "text": text})
    return matched, unmatched


def skeleton(unmatched):
    """Build pattern skeletons for failures not yet in the knowledge base."""
    out = []
    for sig in unmatched[:10]:
        rx = re.escape(sig["text"])[:300]
        out.append({
            "id": "unrecorded-" + re.sub(r"[^a-z0-9]+", "-",
                                         sig["text"].lower())[:40].strip("-"),
            "title": sig["text"][:120],
            "match_regex": rx,
            "root_cause": "TODO: diagnose once, then replace this skeleton",
            "fix": "TODO",
            "prevention": "TODO",
            "recorded_from": "",
        })
    return out


def render_markdown(failed_jobs, matched, unmatched):
    lines = ["## Autopsy: automatic build-failure diagnosis", ""]
    if failed_jobs:
        lines.append("**Failed jobs:** " + ", ".join(f"`{j}`" for j in failed_jobs))
        lines.append("")
    if matched:
        lines.append(f"### {len(matched)} recorded pattern(s) matched")
        for m in matched:
            lines.append(f"#### {m['title']}  (`{m['pattern_id']}`)")
            if m["line_no"]:
                lines.append(f"- **Where:** log line {m['line_no']}")
            lines.append(f"- **Root cause:** {m['root_cause']}")
            lines.append(f"- **Fix:** {m['fix']}")
            if m["prevention"]:
                lines.append(f"- **Prevention:** {m['prevention']}")
            if m["recorded_from"]:
                lines.append(f"- **Recorded from run:** {m['recorded_from']}")
            lines.append("")
    if unmatched:
        lines.append(f"### {len(unmatched)} signal(s) with no recorded pattern")
        lines.append("These are new — diagnose once, then add to "
                     "`engine/ci/failure_patterns.json` so the next occurrence "
                     "is automatic:")
        lines.append("```")
        for sig in unmatched[:15]:
            lines.append(f"L{sig['line_no']:>6} [{sig['kind']}] {sig['text'][:180]}")
        lines.append("```")
    if not matched and not unmatched:
        lines.append("No failure signals found in the failed job logs. "
                     "This is usually an infrastructure-level failure "
                     "(runner outage, timeout, artifact upload). Check the "
                     "raw job log and re-run via **Chromium Auto-Resume**.")
    return "\n".join(lines) + "\n"


def main():
    ap = argparse.ArgumentParser(description="Quantanium CI failure autopsy")
    ap.add_argument("--log", action="append", default=[],
                    help="log file to analyze (repeatable)")
    ap.add_argument("--log-dir", help="analyze every *.log/*.txt file in dir")
    ap.add_argument("--patterns", default=str(DEFAULT_PATTERNS),
                    help="failure_patterns.json path")
    ap.add_argument("--report", help="write Markdown diagnosis here")
    ap.add_argument("--json", dest="json_out", help="write JSON findings here")
    ap.add_argument("--record-json", help="write unmatched-pattern skeletons here")
    args = ap.parse_args()

    log_paths = list(args.log)
    if args.log_dir:
        p = Path(args.log_dir)
        log_paths += sorted(q for q in p.iterdir()
                            if q.suffix in (".log", ".txt") and q.is_file())
    if not log_paths:
        ap.error("no logs given (--log or --log-dir)")

    log_text = ""
    for path in log_paths:
        log_text += Path(path).read_text(encoding="utf-8", errors="replace") + "\n"

    patterns = json.loads(Path(args.patterns).read_text(encoding="utf-8"))
    plist = patterns.get("patterns", patterns if isinstance(patterns, list) else [])

    signals = dedupe(extract_signals(log_text))
    matched, unmatched = match_patterns(signals, plist, log_text)

    failed_jobs = re.findall(r"##\[group\]Run ([^\r\n]+?) failed",
                             log_text)

    md = render_markdown(failed_jobs, matched, unmatched)
    print(md)
    if args.report:
        Path(args.report).write_text(md, encoding="utf-8")
    if args.json_out:
        Path(args.json_out).write_text(
            json.dumps({"matched": matched, "unmatched": unmatched},
                       indent=2), encoding="utf-8")
    if args.record_json and unmatched:
        Path(args.record_json).write_text(
            json.dumps(skeleton(unmatched), indent=2), encoding="utf-8")

    # Exit 0 even when a diagnosis is produced: the autopsy itself is a
    # reporting step and must never turn a red run into "even the doctor
    # failed".
    return 0


if __name__ == "__main__":
    sys.exit(main())
