# -*- coding: utf-8 -*-
"""Context-aware Latin/Romaji character & NPC name normalizer for Azur Promilia VI localization."""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
GLOSSARY_PATH = HERE / "vi_glossary.json"
MANUAL_OVERRIDES_PATH = HERE / "vi_manual_overrides.json"

# Protect placeholders `{...}` and rich-text tags `<...>` while normalizing prose.
_PROTECT_RE = re.compile(r"(\{[^{}]+\}|<[^>]+>)")

_COMPILED_RULES: list[dict] | None = None


def _compile_rules() -> list[dict]:
    global _COMPILED_RULES
    if _COMPILED_RULES is not None:
        return _COMPILED_RULES
    data = json.loads(GLOSSARY_PATH.read_text(encoding="utf-8-sig"))
    compiled: list[dict] = []
    for r in data.get("rules", []):
        variants = sorted({v for v in r.get("variants", []) if v and v != r["canonical"]}, key=len, reverse=True)
        pat = None
        if variants:
            alts = "|".join(re.escape(v) for v in variants)
            # Word boundaries tolerant of Vietnamese diacritics
            pat = re.compile(rf"(?<![A-Za-zÀ-ỹ0-9_])(?:{alts})(?![A-Za-zÀ-ỹ0-9_])")
        compiled.append({
            "canonical": r["canonical"],
            "triggers": tuple(r.get("triggers", [])),
            "exclude_triggers": tuple(r.get("exclude_triggers", [])),
            "always_replace": bool(r.get("always_replace", False)),
            "exact_match": bool(r.get("exact_match", False)),
            "pattern": pat,
        })
    _COMPILED_RULES = compiled
    return compiled


def _rule_matches_src(src: str, rule: dict) -> bool:
    if rule["always_replace"]:
        return True
    triggers = rule["triggers"]
    excludes = rule["exclude_triggers"]
    if not excludes:
        return any(t in src for t in triggers)
    cleaned = src
    for ex in excludes:
        cleaned = cleaned.replace(ex, "")
    return any(t in cleaned for t in triggers)


def load_manual_overrides(region: str) -> dict[str, str]:
    """Load highest-priority human overrides for `region` ('jp' or 'tw')."""
    if not MANUAL_OVERRIDES_PATH.is_file():
        return {}
    data = json.loads(MANUAL_OVERRIDES_PATH.read_text(encoding="utf-8-sig"))
    bucket = data.get(region, {})
    if not isinstance(bucket, dict):
        return {}
    return {
        str(k): str(v)
        for k, v in bucket.items()
        if isinstance(k, str) and isinstance(v, str) and k and v.strip()
    }


def apply_glossary(src: str, vi: str) -> str:
    """Normalize Sino-Vietnamese or drifted character/lore names in `vi` using context from `src`."""
    if not src or not vi:
        return vi
    rules = _compile_rules()
    src_stripped = src.strip()

    for rule in rules:
        if rule["exact_match"] and src_stripped in rule["triggers"]:
            return rule["canonical"]

    active_rules = [r for r in rules if r["pattern"] is not None and _rule_matches_src(src, r)]
    if not active_rules:
        return vi

    parts = _PROTECT_RE.split(vi)
    for i in range(0, len(parts), 2):
        seg = parts[i]
        if not seg:
            continue
        for rule in active_rules:
            seg = rule["pattern"].sub(rule["canonical"], seg)
        parts[i] = seg
    return "".join(parts)


def normalize_json_dir(work_dir: Path, backup_tag: str = "pre_v1035") -> dict[str, int]:
    """Normalize `ast_*`, `vstr_*`, and `new_*` pairs inside `work_dir`."""
    stats: dict[str, int] = {}
    pairs: list[tuple[str, Path, Path, bool]] = [
        ("ast", work_dir / "ast_unique.json", work_dir / "ast_vi.json", False),
        ("vstr", work_dir / "vstr_unique.json", work_dir / "vstr_vi.json", True),
    ]
    for u_path in sorted(work_dir.glob("new_*_unique.json")):
        m = re.fullmatch(r"new_(\d+)_unique\.json", u_path.name)
        if m:
            v_path = work_dir / f"new_{m.group(1)}_vi.json"
            if v_path.is_file():
                pairs.append((f"new_{m.group(1)}", u_path, v_path, False))

    for label, u_path, v_path, is_vstr in pairs:
        if not (u_path.is_file() and v_path.is_file()):
            continue
        u_data = json.loads(u_path.read_text(encoding="utf-8"))
        v_data = json.loads(v_path.read_text(encoding="utf-8"))
        changed = 0
        for idx, entry in enumerate(u_data):
            k = str(idx)
            if k not in v_data:
                continue
            src = entry[1] if is_vstr else entry
            old_vi = v_data[k]
            new_vi = apply_glossary(src, old_vi)
            if new_vi != old_vi:
                v_data[k] = new_vi
                changed += 1
        stats[label] = changed
        if changed > 0:
            bak = v_path.with_name(f"{v_path.stem}.{backup_tag}.bak.json")
            if not bak.exists():
                bak.write_text(v_path.read_text(encoding="utf-8"), encoding="utf-8")
            v_path.write_text(json.dumps(v_data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return stats


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--work-dir", type=Path, required=True)
    args = parser.parse_args()
    stats = normalize_json_dir(args.work_dir)
    print(json.dumps({"normalized_counts": stats, "total": sum(stats.values())}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
