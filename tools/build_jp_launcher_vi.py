# -*- coding: utf-8 -*-
"""Build Vietnamese-localized resources/app.asar for JP Yostar Launcher (jp_launcher).

Replaces the vue-i18n "ja" message block inside the launcher renderer JS bundle
using translations from tools/jp_launcher_vi_dict.json, replaces the four 264x72
action button PNGs (if present in --png-dir), recomputes ASAR header offsets,
sizes, and 4 MB SHA-256 block integrity hashes, and updates the jp_launcher
entry in tools/launcher-deployment-vi.json.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import struct
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TOOLS = ROOT / "tools"
DEFAULT_DICT = TOOLS / "jp_launcher_vi_dict.json"
DEFAULT_PLAN = TOOLS / "launcher-deployment-vi.json"
DEFAULT_OUT = ROOT / "payload-vi" / "jp_launcher" / "resources" / "app.asar"
DEFAULT_SRC_CANDIDATE = Path(r"E:\YostarGames\AZUPRO_JP_Gamelauncher\resources\app.asar")
DEFAULT_PNG_DIR = Path(os.environ.get("TEMP", ".")) / "jp_launcher_191_pngs"

BUTTON_PNG_PATHS = {
    "out/renderer/assets/btn_site-e99729dd.png": "btn_site-e99729dd.png",
    "out/renderer/assets/btn_site_h-5734cffb.png": "btn_site_h-5734cffb.png",
    "out/renderer/assets/btn_start-6b06ee69.png": "btn_start-6b06ee69.png",
    "out/renderer/assets/btn_start_h-2ba91c34.png": "btn_start_h-2ba91c34.png",
}

JP_CHAR_RE = re.compile(r"[\u3040-\u30ff\u3400-\u4dbf\u4e00-\u9fff]")
PLACEHOLDER_RE = re.compile(r"\{([a-zA-Z_][a-zA-Z0-9_]*)\}")
NAMED_RE = re.compile(r'_named\("([^"]+)"\)')


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def parse_asar(raw: bytes) -> tuple[dict, bytes]:
    hdr_json_len = struct.unpack_from("<I", raw, 12)[0]
    hdr_aligned = (hdr_json_len + 3) & ~3
    hdr = json.loads(raw[16 : 16 + hdr_json_len].decode("utf-8"))
    body = raw[16 + hdr_aligned :]
    return hdr, body


def _find_ja_object_bounds(js_text: str) -> tuple[int, int]:
    """Return (brace_start, brace_end_exclusive) for the vue-i18n \"ja\": { ... } object."""
    m = re.search(r'"ja"\s*:\s*\{', js_text)
    if not m:
        raise ValueError('Cannot find vue-i18n "ja": { block')
    brace_start = js_text.index("{", m.start())
    depth = 0
    in_str: str | None = None
    esc = False
    for i in range(brace_start, len(js_text)):
        ch = js_text[i]
        if in_str:
            if esc:
                esc = False
            elif ch == "\\":
                esc = True
            elif ch == in_str:
                in_str = None
        else:
            if ch in ('"', "'", "`"):
                in_str = ch
            elif ch == "{":
                depth += 1
            elif ch == "}":
                depth -= 1
                if depth == 0:
                    return brace_start, i + 1
    raise ValueError('Unclosed vue-i18n "ja" block')


def _parse_ja_nested(block: str) -> tuple[list[tuple[str, list[tuple[str, str]]]], dict[str, str]]:
    """Parse nested { "section": { "key": (ctx) => { ... }, ... }, ... } preserving order."""
    i = 1  # skip opening '{'
    n = len(block)

    def skip_ws() -> None:
        nonlocal i
        while i < n and block[i] in " \t\r\n,":
            i += 1

    def read_str() -> str:
        nonlocal i
        if block[i] != '"':
            raise ValueError(f"Expected '\"' at offset {i}: {block[i:i+20]!r}")
        j = i + 1
        while j < n:
            if block[j] == "\\":
                j += 2
            elif block[j] == '"':
                val = json.loads(block[i : j + 1])
                i = j + 1
                return val
            else:
                j += 1
        raise ValueError("Unclosed JSON string inside ja block")

    def read_brace_block() -> str:
        nonlocal i
        if block[i] != "{":
            raise ValueError(f"Expected '{{' at offset {i}: {block[i:i+20]!r}")
        s = i
        depth = 0
        in_str: str | None = None
        esc = False
        while i < n:
            ch = block[i]
            if in_str:
                if esc:
                    esc = False
                elif ch == "\\":
                    esc = True
                elif ch == in_str:
                    in_str = None
            else:
                if ch in ('"', "'", "`"):
                    in_str = ch
                elif ch == "{":
                    depth += 1
                elif ch == "}":
                    depth -= 1
                    if depth == 0:
                        i += 1
                        return block[s:i]
            i += 1
        raise ValueError("Unclosed arrow function body inside ja block")

    sections: list[tuple[str, list[tuple[str, str]]]] = []
    flat: dict[str, str] = {}
    while True:
        skip_ws()
        if block[i] == "}":
            break
        sec = read_str()
        skip_ws()
        if block[i] != ":":
            raise ValueError(f"Expected ':' after section {sec!r}")
        i += 1
        skip_ws()
        if block[i] != "{":
            raise ValueError(f"Expected '{{' for section {sec!r}")
        i += 1
        entries: list[tuple[str, str]] = []
        while True:
            skip_ws()
            if block[i] == "}":
                i += 1
                break
            key = read_str()
            skip_ws()
            if block[i] != ":":
                raise ValueError(f"Expected ':' after key {sec}.{key}")
            i += 1
            skip_ws()
            if not block.startswith("(ctx) =>", i):
                raise ValueError(f"Unexpected entry syntax for {sec}.{key}: {block[i:i+30]!r}")
            i += len("(ctx) =>")
            skip_ws()
            body = read_brace_block()
            entries.append((key, body))
            flat[f"{sec}.{key}"] = body
        sections.append((sec, entries))
    return sections, flat


def _render_entry_body(vi_text: str, orig_body: str, full_key: str) -> str:
    orig_named = NAMED_RE.findall(orig_body)
    parts: list[str] = []
    found_named: list[str] = []
    pos = 0
    for m in PLACEHOLDER_RE.finditer(vi_text):
        lit = vi_text[pos : m.start()]
        if lit:
            parts.append(json.dumps(lit, ensure_ascii=False))
        name = m.group(1)
        found_named.append(name)
        parts.append(f'_interpolate(_named({json.dumps(name)}))')
        pos = m.end()
    tail = vi_text[pos:]
    if tail or not parts:
        parts.append(json.dumps(tail, ensure_ascii=False))

    if sorted(orig_named) != sorted(found_named):
        raise ValueError(
            f"Placeholder mismatch for {full_key}: expected {orig_named}, got {found_named}"
        )

    if found_named:
        return (
            "{\n"
            "        const { normalize: _normalize, interpolate: _interpolate, named: _named } = ctx;\n"
            f"        return _normalize([{', '.join(parts)}]);\n"
            "      }"
        )
    return (
        "{\n"
        "        const { normalize: _normalize } = ctx;\n"
        f"        return _normalize([{', '.join(parts)}]);\n"
        "      }"
    )


def patch_ja_block(js_text: str, vi_dict: dict[str, str]) -> tuple[str, int]:
    bs, be = _find_ja_object_bounds(js_text)
    old_block = js_text[bs:be]
    sections, flat = _parse_ja_nested(old_block)

    missing = [k for k in flat if k not in vi_dict]
    if missing:
        raise KeyError(f"Missing {len(missing)} translation keys in dict: {missing[:10]}")

    sec_chunks: list[str] = []
    count = 0
    for sec, entries in sections:
        ent_chunks: list[str] = []
        for key, orig_body in entries:
            full_key = f"{sec}.{key}"
            rendered = _render_entry_body(vi_dict[full_key], orig_body, full_key)
            ent_chunks.append(f'      {json.dumps(key)}: (ctx) => {rendered}')
            count += 1
        sec_chunks.append(
            f'    {json.dumps(sec)}: {{\n' + ",\n".join(ent_chunks) + "\n    }"
        )

    new_block = "{\n" + ",\n".join(sec_chunks) + "\n  }"
    if JP_CHAR_RE.search(new_block):
        leftovers = JP_CHAR_RE.findall(new_block)
        raise ValueError(f"Leftover Japanese/CJK characters found in patched ja block: {leftovers[:20]}")

    return js_text[:bs] + new_block + js_text[be:], count


def rebuild_asar(
    raw: bytes, vi_dict: dict[str, str], png_dir: Path | None
) -> tuple[bytes, str, int, list[str]]:
    hdr, old_body = parse_asar(raw)
    files_data: list[bytes] = []
    cur_offset = 0
    patched_js_rel = ""
    patched_key_count = 0
    replaced_pngs: list[str] = []

    def visit(node: dict, prefix: str = "") -> None:
        nonlocal cur_offset, patched_js_rel, patched_key_count
        for name, meta in node.get("files", {}).items():
            rel = f"{prefix}/{name}" if prefix else name
            if "files" in meta:
                visit(meta, rel)
                continue
            if meta.get("unpacked") or "offset" not in meta:
                continue
            old_off = int(meta["offset"])
            old_sz = int(meta["size"])
            content = old_body[old_off : old_off + old_sz]

            if rel.startswith("out/renderer/assets/") and rel.endswith(".js"):
                txt = content.decode("utf-8", "replace")
                if '"network-diagnostics"' in txt and '"ja": {' in txt and '"predownload"' in txt:
                    patched_txt, patched_key_count = patch_ja_block(txt, vi_dict)
                    content = patched_txt.encode("utf-8")
                    patched_js_rel = rel
            elif rel in BUTTON_PNG_PATHS and png_dir is not None:
                png_path = png_dir / BUTTON_PNG_PATHS[rel]
                if not png_path.is_file():
                    raise FileNotFoundError(f"Button PNG missing: {png_path}")
                content = png_path.read_bytes()
                replaced_pngs.append(rel)

            new_sz = len(content)
            meta["offset"] = str(cur_offset)
            meta["size"] = new_sz
            if "integrity" in meta and isinstance(meta["integrity"], dict):
                blk_size = int(meta["integrity"].get("blockSize", 4194304))
                blocks = [
                    sha256_bytes(content[i : i + blk_size])
                    for i in range(0, len(content), blk_size)
                ] or [sha256_bytes(b"")]
                meta["integrity"] = {
                    "algorithm": "SHA256",
                    "hash": sha256_bytes(content),
                    "blockSize": blk_size,
                    "blocks": blocks,
                }
            files_data.append(content)
            cur_offset += new_sz

    visit(hdr)
    if not patched_js_rel:
        raise RuntimeError('No renderer JS bundle containing vue-i18n "ja" block found in ASAR')
    if png_dir is not None and len(replaced_pngs) != len(BUTTON_PNG_PATHS):
        missing = sorted(set(BUTTON_PNG_PATHS) - set(replaced_pngs))
        raise RuntimeError(f"Did not find all button PNGs in ASAR: {missing}")

    hdr_bytes = json.dumps(hdr, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    pad_len = (-len(hdr_bytes)) % 4
    padded_hdr = hdr_bytes + (b"\x00" * pad_len)
    # Electron ASAR 16-byte header pickle: [4, aligned_len + 8, aligned_len + 4, json_len]
    pickle_hdr = struct.pack("<4I", 4, len(padded_hdr) + 8, len(padded_hdr) + 4, len(hdr_bytes))
    return pickle_hdr + padded_hdr + b"".join(files_data), patched_js_rel, patched_key_count, replaced_pngs


def find_source_asar(explicit: Path | None) -> Path:
    if explicit is not None:
        if not explicit.is_file():
            raise FileNotFoundError(f"Source app.asar not found: {explicit}")
        return explicit
    if DEFAULT_SRC_CANDIDATE.is_file():
        return DEFAULT_SRC_CANDIDATE
    for drive in ("E:", "D:", "C:", "F:"):
        p = Path(f"{drive}/YostarGames/AZUPRO_JP_Gamelauncher/resources/app.asar")
        if p.is_file():
            return p
    raise FileNotFoundError("Could not locate clean JP launcher resources/app.asar; pass --source")


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--source", type=Path, help="Path to clean original JP Launcher resources/app.asar")
    ap.add_argument("--dict", type=Path, default=DEFAULT_DICT)
    ap.add_argument("--png-dir", type=Path, default=DEFAULT_PNG_DIR)
    ap.add_argument("--out", type=Path, default=DEFAULT_OUT)
    ap.add_argument("--plan", type=Path, default=DEFAULT_PLAN)
    ap.add_argument("--version", default="1.9.1")
    args = ap.parse_args()

    src_asar = find_source_asar(args.source)
    src_bytes = src_asar.read_bytes()
    src_sha = sha256_bytes(src_bytes)

    plan = json.loads(args.plan.read_text(encoding="utf-8-sig"))
    jp_entry = next(x for x in plan["launchers"] if x["id"] == "jp_launcher")
    if src_sha == jp_entry.get("target_sha256"):
        bak = src_asar.with_name(src_asar.name + jp_entry["backup_suffix"])
        if bak.is_file():
            src_asar = bak
            src_bytes = src_asar.read_bytes()
            src_sha = sha256_bytes(src_bytes)
        else:
            raise RuntimeError(f"Source {src_asar} is already patched and no backup exists")

    vi_dict = json.loads(args.dict.read_text(encoding="utf-8-sig"))
    out_bytes, js_rel, key_count, replaced_pngs = rebuild_asar(src_bytes, vi_dict, args.png_dir)
    out_sha = sha256_bytes(out_bytes)

    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_bytes(out_bytes)

    old_tgt = jp_entry.get("target_sha256", "")
    prev = list(jp_entry.get("previous_sha256", []))
    if old_tgt and not re.match(r"^0+$", old_tgt) and old_tgt != out_sha and old_tgt not in prev:
        prev.append(old_tgt)

    jp_entry["version"] = args.version
    jp_entry["source_sha256"] = src_sha
    jp_entry["target_sha256"] = out_sha
    jp_entry["size"] = len(out_bytes)
    jp_entry["previous_sha256"] = prev
    plan["target_note"] = "Both jp_launcher and tw_launcher VI payloads are built and verified."
    args.plan.write_text(json.dumps(plan, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")

    print(
        json.dumps(
            {
                "source": str(src_asar),
                "version": args.version,
                "patched_js": js_rel,
                "patched_keys": key_count,
                "replaced_pngs": len(replaced_pngs),
                "source_sha256": src_sha,
                "target_sha256": out_sha,
                "size": len(out_bytes),
                "out": str(args.out),
            },
            ensure_ascii=False,
            indent=2,
        )
    )


if __name__ == "__main__":
    main()
