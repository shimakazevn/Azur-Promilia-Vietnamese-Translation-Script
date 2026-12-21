# -*- coding: utf-8 -*-
"""Build compact binary gzipped VI dictionaries (VID1) for client-side dynamic patching."""
import argparse
import gzip
import hashlib
import json
from pathlib import Path
import re
import struct
import sys

HERE = Path(__file__).resolve().parent
REPO = HERE.parent
sys.path.insert(0, str(REPO / "CRC工具" / "crc"))
sys.path.insert(0, str(REPO / "CRC工具" / "jp_crc"))
sys.path.insert(0, str(HERE))

from normalize_names_vi import apply_glossary, load_manual_overrides  # noqa: E402


VID1_MAGIC = b"VID1"


def encode_vid1(mapping: dict[str, str]) -> bytes:
    """Serialize a str->str translation dictionary into the VID1 binary format."""
    items = sorted(
        (k, v) for k, v in mapping.items()
        if isinstance(k, str) and isinstance(v, str) and k and v and k != v
    )
    parts = [VID1_MAGIC, struct.pack("<I", len(items))]
    for src, vi in items:
        sb = src.encode("utf-8")
        vb = vi.encode("utf-8")
        parts.append(struct.pack("<i", len(sb)))
        parts.append(sb)
        parts.append(struct.pack("<i", len(vb)))
        parts.append(vb)
    return b"".join(parts)


def decode_vid1(raw: bytes) -> dict[str, str]:
    """Decode and validate an uncompressed VID1 binary dictionary."""
    if len(raw) < 8 or raw[:4] != VID1_MAGIC:
        raise ValueError("Invalid VID1 magic")
    cnt = struct.unpack_from("<I", raw, 4)[0]
    pos = 8
    out: dict[str, str] = {}
    for _ in range(cnt):
        slen = struct.unpack_from("<i", raw, pos)[0]
        pos += 4
        s = raw[pos : pos + slen].decode("utf-8")
        pos += slen
        vlen = struct.unpack_from("<i", raw, pos)[0]
        pos += 4
        v = raw[pos : pos + vlen].decode("utf-8")
        pos += vlen
        out[s] = v
    if pos != len(raw):
        raise ValueError(f"Trailing bytes in VID1 payload: {pos} != {len(raw)}")
    return out


def write_vid1_gz(dest: Path, mapping: dict[str, str]) -> dict:
    raw = encode_vid1(mapping)
    gz = gzip.compress(raw, compresslevel=9, mtime=0)
    dest.parent.mkdir(parents=True, exist_ok=True)
    dest.write_bytes(gz)
    decoded = decode_vid1(gzip.decompress(dest.read_bytes()))
    expected = {
        k: v for k, v in mapping.items()
        if isinstance(k, str) and isinstance(v, str) and k and v and k != v
    }
    assert decoded == expected, f"VID1 roundtrip mismatch for {dest}"
    return {
        "path": str(dest),
        "entries": len(decoded),
        "raw_bytes": len(raw),
        "gz_bytes": len(gz),
        "sha256": hashlib.sha256(gz).hexdigest(),
    }


def _pool_offsets_and_plain(pool_bytes: bytes) -> tuple[bytes, list[int]]:
    import vi_codec as V

    plain = V.decode_mmap(pool_bytes)
    ht = struct.unpack_from("<I", plain, 0)[0]
    st_total, _, st_offs, _, st_cnt = struct.unpack_from("<5I", plain, ht)
    if ht + st_total != len(plain):
        raise ValueError("Unexpected VStringPool layout")
    offs = list(struct.unpack_from(f"<{st_cnt}I", plain, st_offs - 4120))
    return plain, offs


def _str_at(pool_plain: bytes, offs: list[int], kid: int) -> str:
    if kid < 0 or kid >= len(offs):
        return ""
    o = offs[kid] - 4120
    if o < 0 or o + 4 > len(pool_plain):
        return ""
    n = struct.unpack_from("<i", pool_plain, o)[0]
    if not 0 < n < 100000:
        return ""
    return pool_plain[o + 4 : o + 4 + n].decode("utf-8", "replace")


def _table_rows(table_bytes: bytes, lang: str) -> dict[tuple[str, int], int]:
    import vi_codec as V
    from build_vi_raw import read_table_index

    plain = V.decode_mmap(table_bytes)
    si = read_table_index(plain)
    if lang not in si[1]:
        raise ValueError(f"Language '{lang}' not found in table index")
    rows: dict[tuple[str, int], int] = {}
    for tn, toff in si[1][lang].items():
        p = toff - 4120
        n = struct.unpack_from("<I", plain, p)[0]
        ts = p + 4
        _, _, *lens = struct.unpack_from(">6I", plain, ts + 8)
        s = ts + 36 + sum(lens)
        _, isz = struct.unpack_from("<II", plain, s)
        for pos in range(s + 8 + isz, ts + n, 12):
            rid, kid = struct.unpack_from("<qi", plain, pos)
            key = (tn, rid)
            if key not in rows:
                rows[key] = kid
    return rows


def build_tw_mapping() -> dict[str, str]:
    tw_plan = json.loads((HERE / "tw-deployment-vi.json").read_text(encoding="utf-8-sig"))
    tw_ver = str(tw_plan["resource_version"])
    pool_rel = next(f["relative_path"] for f in tw_plan["files"] if f["relative_path"].startswith(".res/raw_base_package/BundleFiles/"))
    table_rel = next(f["relative_path"] for f in tw_plan["files"] if f["relative_path"].startswith(".res/raw_streaming_package/BundleFiles/"))

    cdn_packs = HERE / "logs" / "pipeline_cache" / "cdn" / "tw" / tw_ver / "packs"
    orig_pool_path = cdn_packs / Path(pool_rel).name
    orig_table_path = cdn_packs / Path(table_rel).name
    vi_pool_path = REPO / "payload-vi" / "tw_game" / pool_rel
    vi_table_path = REPO / "payload-vi" / "tw_game" / table_rel

    if not orig_pool_path.is_file() or not orig_table_path.is_file():
        raise FileNotFoundError(f"Missing TW {tw_ver} CDN packs in {cdn_packs}")
    if not vi_pool_path.is_file() or not vi_table_path.is_file():
        raise FileNotFoundError("Missing shipped TW VI payload packs in payload-vi/tw_game")

    op_plain, op_offs = _pool_offsets_and_plain(orig_pool_path.read_bytes())
    vp_plain, vp_offs = _pool_offsets_and_plain(vi_pool_path.read_bytes())
    orig_rows = _table_rows(orig_table_path.read_bytes(), "cht")
    vi_rows = _table_rows(vi_table_path.read_bytes(), "cht")

    ph_re = re.compile(r"\{[0-9]+\}|%[sd]|\\n")
    mapping: dict[str, str] = {}
    for rk, orig_kid in orig_rows.items():
        vi_kid = vi_rows.get(rk)
        if vi_kid is None:
            continue
        src = _str_at(op_plain, op_offs, orig_kid)
        vi = _str_at(vp_plain, vp_offs, vi_kid)
        if not src or not vi or not vi.strip() or src == vi or src in mapping:
            continue
        if any(p not in vi for p in ph_re.findall(src)):
            continue
        normalized = apply_glossary(src, vi)
        if normalized and normalized != src:
            mapping[src] = normalized

    extra_path = HERE / "tw_extra_vi.json"
    if extra_path.is_file():
        extra = json.loads(extra_path.read_text(encoding="utf-8-sig"))
        for k, v in extra.items():
            if k and v and v.strip() and k != v and k not in mapping:
                if any(p not in v for p in ph_re.findall(k)):
                    continue
                mapping[k] = apply_glossary(k, v)

    for src, ov in load_manual_overrides("tw").items():
        if ov == src:
            mapping.pop(src, None)
        elif ov.strip() and all(p in ov for p in ph_re.findall(src)):
            mapping[src] = apply_glossary(src, ov)

    return mapping


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out-dir", type=Path, default=REPO / "payload-vi")
    args = parser.parse_args()

    from build_vi_raw import sanitize_translations

    jp_map = sanitize_translations(new_ver=None)
    jp_info = write_vid1_gz(args.out_dir / "vi-dict-jp.bin.gz", jp_map)

    tw_map = build_tw_mapping()
    tw_info = write_vid1_gz(args.out_dir / "vi-dict-tw.bin.gz", tw_map)

    print(json.dumps({"jp": jp_info, "tw": tw_info}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
