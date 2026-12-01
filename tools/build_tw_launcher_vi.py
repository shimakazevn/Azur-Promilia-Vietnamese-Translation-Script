# -*- coding: utf-8 -*-
"""Build Vietnamese-localized resources/app.asar for TW JIMI Launcher (tw_launcher).

Replaces the Next.js i18n JSON modules (./zh-TW.json and ./zh-CN.json) inside
the launcher ASAR archive with translations from tools/tw_launcher_vi_dict.json,
recomputes ASAR header offsets, sizes, and SHA-256 block integrity hashes, and
updates the tw_launcher entry in tools/launcher-deployment-vi.json.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import struct
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TOOLS = ROOT / "tools"
DEFAULT_DICT = TOOLS / "tw_launcher_vi_dict.json"
DEFAULT_PLAN = TOOLS / "launcher-deployment-vi.json"
DEFAULT_OUT = ROOT / "payload-vi" / "tw_launcher" / "resources" / "app.asar"
DEFAULT_SRC_CANDIDATE = Path(r"D:\AzurPromilia_TC\1.0.2.2\resources\app.asar")


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def parse_asar(raw: bytes) -> tuple[dict, bytes]:
    hdr_json_len = struct.unpack_from("<I", raw, 12)[0]
    hdr_aligned = (hdr_json_len + 3) & ~3
    hdr = json.loads(raw[16 : 16 + hdr_json_len].decode("utf-8"))
    body = raw[16 + hdr_aligned :]
    return hdr, body


def _js_single_quote_escape(text: str) -> str:
    out = []
    for ch in text:
        if ch == "\\":
            out.append("\\\\")
        elif ch == "'":
            out.append("\\'")
        elif ch == "\n":
            out.append("\\n")
        elif ch == "\r":
            out.append("\\r")
        elif ch == "\t":
            out.append("\\t")
        elif ch == "\u2028":
            out.append("\\u2028")
        elif ch == "\u2029":
            out.append("\\u2029")
        else:
            out.append(ch)
    return "".join(out)


def _decode_js_single_quoted(js_inner: str) -> str:
    chars: list[str] = []
    i = 0
    n = len(js_inner)
    while i < n:
        ch = js_inner[i]
        if ch == "\\" and i + 1 < n:
            nxt = js_inner[i + 1]
            if nxt == "'":
                chars.append("'")
                i += 2
                continue
            chars.append(ch + nxt)
            i += 2
            continue
        elif ch == '"':
            chars.append('\\"')
        else:
            chars.append(ch)
        i += 1
    return json.loads('"' + "".join(chars) + '"')


def patch_i18n_chunk(txt: str, vi_dict: dict[str, str]) -> str:
    # Verify webpack chunk maps both ./zh-CN.json and ./zh-TW.json
    m_map = re.search(r'\{\s*"\./zh-CN\.json":\s*(\d+)\s*,\s*"\./zh-TW\.json":\s*(\d+)\s*\}', txt)
    if not m_map:
        m_map = re.search(r'\{\s*"\./zh-TW\.json":\s*(\d+)\s*,\s*"\./zh-CN\.json":\s*(\d+)\s*\}', txt)
        if not m_map:
            raise ValueError("Cannot find zh-CN/zh-TW module map in i18n chunk")
        tw_id, cn_id = m_map.group(1), m_map.group(2)
    else:
        cn_id, tw_id = m_map.group(1), m_map.group(2)

    patched = txt
    for mod_id in (cn_id, tw_id):
        pat = re.compile(
            rf"({re.escape(mod_id)}:function\(e\)\{{\"use strict\";e\.exports=JSON\.parse\(')((?:[^'\\]|\\.)*)('\)\}})"
        )
        m = pat.search(patched)
        if not m:
            raise ValueError(f"Cannot locate JSON.parse payload for module {mod_id}")
        orig_json_str = _decode_js_single_quoted(m.group(2))
        orig_obj = json.loads(orig_json_str)
        merged = {k: vi_dict.get(k, v) for k, v in orig_obj.items()}
        new_json_str = json.dumps(merged, ensure_ascii=False, separators=(",", ":"))
        escaped_js = _js_single_quote_escape(new_json_str)
        patched = patched[: m.start(2)] + escaped_js + patched[m.end(2) :]
    return patched


def rebuild_asar(raw: bytes, vi_dict: dict[str, str]) -> tuple[bytes, str]:
    hdr, old_body = parse_asar(raw)
    files_data: list[bytes] = []
    cur_offset = 0
    patched_chunk_path = ""

    def visit(node: dict, prefix: str = "") -> None:
        nonlocal cur_offset, patched_chunk_path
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

            if rel.startswith("_next/static/chunks/") and rel.endswith(".js"):
                txt = content.decode("utf-8", "replace")
                if '"./zh-TW.json"' in txt and '"./zh-CN.json"' in txt:
                    content = patch_i18n_chunk(txt, vi_dict).encode("utf-8")
                    patched_chunk_path = rel
            elif rel.startswith("_next/static/css/") and rel.endswith(".css"):
                vi_css = (
                    '\nhtml{font-size:92%!important;}'
                    '\nhtml,body{font-family:"Segoe UI","Microsoft YaHei",sans-serif!important;}'
                    '\nbutton,a,span,div,p,label{letter-spacing:-0.01em;}\n'
                )
                content = content + vi_css.encode("utf-8")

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
    if not patched_chunk_path:
        raise RuntimeError("No i18n chunk containing ./zh-TW.json found in ASAR")

    hdr_bytes = json.dumps(hdr, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    pad_len = (-len(hdr_bytes)) % 4
    padded_hdr = hdr_bytes + (b"\x00" * pad_len)
    # Electron ASAR 16-byte header pickle: [4, aligned_len + 8, aligned_len + 4, json_len]
    pickle_hdr = struct.pack("<4I", 4, len(padded_hdr) + 8, len(padded_hdr) + 4, len(hdr_bytes))
    return pickle_hdr + padded_hdr + b"".join(files_data), patched_chunk_path


def find_source_asar(explicit: Path | None) -> Path:
    if explicit is not None:
        if not explicit.is_file():
            raise FileNotFoundError(f"Source app.asar not found: {explicit}")
        return explicit
    if DEFAULT_SRC_CANDIDATE.is_file():
        return DEFAULT_SRC_CANDIDATE
    for drive in ("D:", "C:", "E:", "F:"):
        base = Path(f"{drive}/AzurPromilia_TC")
        if base.is_dir():
            for p in sorted(base.glob("*/resources/app.asar"), reverse=True):
                if p.is_file():
                    return p
    raise FileNotFoundError("Could not locate clean TW JIMI launcher resources/app.asar; pass --source")


def detect_launcher_version(src_asar: Path) -> str:
    parent = src_asar.parent.parent.name
    if re.match(r"^\d+\.\d+\.\d+(\.\d+)?$", parent):
        return parent
    return "1.0.2.2"


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--source", type=Path, help="Path to clean original JIMI Launcher resources/app.asar")
    ap.add_argument("--dict", type=Path, default=DEFAULT_DICT)
    ap.add_argument("--out", type=Path, default=DEFAULT_OUT)
    ap.add_argument("--plan", type=Path, default=DEFAULT_PLAN)
    ap.add_argument("--version", default="", help="Override launcher version (default: auto from parent dir)")
    args = ap.parse_args()

    src_asar = find_source_asar(args.source)
    src_bytes = src_asar.read_bytes()
    src_sha = sha256_bytes(src_bytes)

    # Refuse building from an already-patched app.asar if it matches known target_sha256
    plan = json.loads(args.plan.read_text(encoding="utf-8-sig"))
    tw_entry = next(x for x in plan["launchers"] if x["id"] == "tw_launcher")
    if src_sha == tw_entry.get("target_sha256"):
        bak = src_asar.with_name(src_asar.name + tw_entry["backup_suffix"])
        if bak.is_file():
            src_asar = bak
            src_bytes = src_asar.read_bytes()
            src_sha = sha256_bytes(src_bytes)
        else:
            raise RuntimeError(f"Source {src_asar} is already patched and no backup exists")

    vi_dict = json.loads(args.dict.read_text(encoding="utf-8-sig"))
    out_bytes, chunk_rel = rebuild_asar(src_bytes, vi_dict)
    out_sha = sha256_bytes(out_bytes)

    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_bytes(out_bytes)

    old_tgt = tw_entry.get("target_sha256", "")
    prev = list(tw_entry.get("previous_sha256", []))
    if old_tgt and not re.match(r"^0+$", old_tgt) and old_tgt != out_sha and old_tgt not in prev:
        prev.append(old_tgt)

    lhr_ver = args.version or detect_launcher_version(src_asar)
    tw_entry["version"] = lhr_ver
    tw_entry["source_sha256"] = src_sha
    tw_entry["target_sha256"] = out_sha
    tw_entry["size"] = len(out_bytes)
    tw_entry["status"] = "ready"
    tw_entry["previous_sha256"] = prev
    tw_entry.pop("size_note", None)
    plan["target_note"] = "Both jp_launcher and tw_launcher VI payloads are built and verified."
    args.plan.write_text(json.dumps(plan, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")

    print(
        json.dumps(
            {
                "source": str(src_asar),
                "version": lhr_ver,
                "patched_chunk": chunk_rel,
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
