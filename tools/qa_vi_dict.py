# -*- coding: utf-8 -*-
"""Automated Quality Assurance gate for Azur Promilia VI glossary, overrides, and VID1 dictionaries."""
from __future__ import annotations

import argparse
import gzip
import json
import re
import struct
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parent
GLOSSARY_PATH = HERE / "vi_glossary.json"
OVERRIDES_PATH = HERE / "vi_manual_overrides.json"

_PLACEHOLDER_RE = re.compile(r"\{[0-9]+\}|%[sd]")
_TAG_RE = re.compile(r"</?[a-zA-Z0-9_]+(?:=[^>]*)?>")
_CJK_RE = re.compile(r"[\u3040-\u30ff\u3400-\u9fff]")


def decode_vid1_file(path: Path) -> dict[str, str]:
    """Read and decode a gzipped VID1 binary dictionary."""
    raw = gzip.decompress(path.read_bytes())
    if len(raw) < 8 or raw[:4] != b"VID1":
        raise ValueError(f"Invalid VID1 header in {path}")
    cnt = struct.unpack_from("<I", raw, 4)[0]
    pos = 8
    out: dict[str, str] = {}
    for _ in range(cnt):
        slen = struct.unpack_from("<i", raw, pos)[0]
        pos += 4
        src = raw[pos : pos + slen].decode("utf-8")
        pos += slen
        vlen = struct.unpack_from("<i", raw, pos)[0]
        pos += 4
        vi = raw[pos : pos + vlen].decode("utf-8")
        pos += vlen
        out[src] = vi
    if pos != len(raw):
        raise ValueError(f"Trailing bytes in {path}: {pos} != {len(raw)}")
    return out


def load_banned_patterns(glossary_data: dict) -> list[tuple[str, re.Pattern[str]]]:
    """Compile Vietnamese word-boundary patterns for forbidden Hán Việt names."""
    banned = glossary_data.get("banned_terms", [])
    out: list[tuple[str, re.Pattern[str]]] = []
    for term in banned:
        if isinstance(term, str) and term.strip():
            t = term.strip()
            pat = re.compile(rf"(?<![A-Za-zÀ-ỹ0-9_]){re.escape(t)}(?![A-Za-zÀ-ỹ0-9_])")
            out.append((t, pat))
    return out


def validate_schemas() -> tuple[dict, dict]:
    """Validate JSON structure and rules in vi_glossary.json and vi_manual_overrides.json."""
    glossary = json.loads(GLOSSARY_PATH.read_text(encoding="utf-8-sig"))
    if not isinstance(glossary.get("rules"), list) or not glossary["rules"]:
        raise ValueError("vi_glossary.json must contain a non-empty 'rules' list")
    for idx, rule in enumerate(glossary["rules"]):
        if not isinstance(rule.get("canonical"), str) or not rule["canonical"].strip():
            raise ValueError(f"vi_glossary.json rule #{idx} missing 'canonical'")
        if not isinstance(rule.get("triggers"), list) or not rule["triggers"]:
            raise ValueError(f"vi_glossary.json rule #{idx} missing 'triggers'")

    overrides = json.loads(OVERRIDES_PATH.read_text(encoding="utf-8-sig"))
    for region in ("jp", "tw"):
        bucket = overrides.get(region)
        if not isinstance(bucket, dict):
            raise ValueError(f"vi_manual_overrides.json missing dict '{region}'")
        for src, vi in bucket.items():
            if not isinstance(src, str) or not isinstance(vi, str) or not src or not vi.strip():
                raise ValueError(f"Invalid override entry in '{region}': {src!r}")
            missing_ph = [p for p in _PLACEHOLDER_RE.findall(src) if p not in vi]
            if missing_ph:
                raise ValueError(f"Override '{region}' drops placeholder(s) {missing_ph}: {src!r}")
    return glossary, overrides


def audit_mapping(
    mapping: dict[str, str],
    banned_patterns: list[tuple[str, re.Pattern[str]]],
    sample_limit: int = 10,
) -> dict:
    """Audit a src->vi dictionary and return hard errors and advisory warnings."""
    empty_hits: list[str] = []
    ph_missing: list[dict] = []
    cjk_hits: list[dict] = []
    banned_hits: dict[str, int] = {}
    tag_mismatch = 0
    long_ratio = 0

    for src, vi in mapping.items():
        if not vi or not vi.strip():
            if len(empty_hits) < sample_limit:
                empty_hits.append(src[:80])
            continue

        miss = [p for p in _PLACEHOLDER_RE.findall(src) if p not in vi]
        if miss:
            if len(ph_missing) < sample_limit:
                ph_missing.append({"missing": miss, "src": src[:80], "vi": vi[:80]})

        if _CJK_RE.search(vi):
            if len(cjk_hits) < sample_limit:
                cjk_hits.append({"src": src[:80], "vi": vi[:80]})

        for term, pat in banned_patterns:
            if pat.search(vi):
                banned_hits[term] = banned_hits.get(term, 0) + 1

        if len(_TAG_RE.findall(src)) != len(_TAG_RE.findall(vi)):
            tag_mismatch += 1

        if len(vi) > max(60, 4 * max(1, len(src))):
            long_ratio += 1

    hard_errors = len(empty_hits) + len(ph_missing) + len(cjk_hits) + sum(banned_hits.values())
    return {
        "entries": len(mapping),
        "hard_errors": hard_errors,
        "empty_count": len(empty_hits),
        "placeholder_missing_count": len(ph_missing),
        "cjk_leftover_count": len(cjk_hits),
        "banned_term_hits": banned_hits,
        "samples": {
            "empty": empty_hits,
            "placeholder_missing": ph_missing,
            "cjk_leftover": cjk_hits,
        },
        "warnings": {
            "tag_count_mismatch": tag_mismatch,
            "extreme_length_ratio": long_ratio,
        },
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dict", action="append", type=Path, help="VID1 .bin.gz path(s) to audit")
    parser.add_argument("--schema-only", action="store_true", help="Only validate glossary & overrides JSON schemas")
    parser.add_argument("--strict-tags", action="store_true", help="Treat tag mismatches as hard errors")
    args = parser.parse_args()

    glossary, overrides = validate_schemas()
    banned_patterns = load_banned_patterns(glossary)

    report: dict = {
        "schema_ok": True,
        "glossary_rules": len(glossary["rules"]),
        "banned_terms": len(banned_patterns),
        "manual_overrides": {"jp": len(overrides["jp"]), "tw": len(overrides["tw"])},
        "dicts": {},
    }

    if args.schema_only:
        print(json.dumps(report, ensure_ascii=False, indent=2))
        return 0

    targets = args.dict if args.dict else [
        p for p in (REPO / "payload-vi" / "vi-dict-jp.bin.gz", REPO / "payload-vi" / "vi-dict-tw.bin.gz")
        if p.is_file()
    ]
    if not targets:
        raise FileNotFoundError("No VID1 dictionaries found to audit (pass --schema-only in CI)")

    failed = False
    for path in targets:
        mapping = decode_vid1_file(path)
        res = audit_mapping(mapping, banned_patterns)
        report["dicts"][path.name] = res
        if res["hard_errors"] > 0:
            failed = True
        if args.strict_tags and res["warnings"]["tag_count_mismatch"] > 0:
            failed = True

    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
