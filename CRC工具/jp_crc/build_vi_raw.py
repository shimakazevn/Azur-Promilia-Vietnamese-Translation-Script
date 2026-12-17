# -*- coding: utf-8 -*-
"""Build VI fixed-size VStringPool and LRGB1001 language table .r files with exact CRC32.

Step-1 refactor (approved plan, 2026-12-01): the build algorithms are now pure
functions over bytes -- ``build_jp_pool_bytes(pool_raw, trans_map, jp_kids)`` and
``build_jp_table_bytes(table_raw, kid_map)`` -- with no LIVE reads, no hardcoded
pack names and no file writes inside. The old ``build_pool()``/``build_table()``
entry points remain as thin I/O wrappers with identical behaviour (read from
LIVE via ``read_orig``, write to ``PAY``, verify against the LIVE manifest), so
existing callers (``main()``, pipeline, tests) keep working unchanged.
``main()`` now takes CLI flags; running it with no flags behaves exactly as before.
"""
from array import array
from pathlib import Path
import argparse
import hashlib
import json
import re
import struct
import sys
import zlib

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE.parent / "crc"))
import vi_codec as V  # noqa: E402
import crcchain as C  # noqa: E402
from crcpatch import patch_crc  # noqa: E402
sys.path.insert(0, str(REPO / "tools"))
from normalize_names_vi import apply_glossary, load_manual_overrides  # noqa: E402

LIVE = Path(r"E:\YostarGames\AZUPRO_JP\AzurPromiliaJP_Data")
WORK = Path(r"C:\Users\Shimakaze\.gemini\antigravity\brain\6277206b-4249-4355-8158-74755c1fe94b\scratch\vi_build")
PAY = REPO / "payload-vi" / "jp_game"

POOL_REL = ".res/raw_base_package/BundleFiles/2sgfgjqifruezn3teloqq.r"
TABLE_REL = ".res/raw_streaming_package/BundleFiles/eynjurphtqrrgqz1actjpg.r"


def read_source_bytes(path: Path, expected_sha: str | None = None) -> bytes:
    """Read original bytes from an explicit path (CDN cache, staging, ...).

    Replaces the LIVE search for callers that already resolved the source file.
    """
    b = path.read_bytes()
    if expected_sha is not None and hashlib.sha256(b).hexdigest() != expected_sha:
        raise ValueError(f"SHA256 mismatch for {path} (expected {expected_sha})")
    return b


def read_orig(rel: str, expected_sha: str | None = None, live: Path | None = None) -> bytes:
    """Back-compat LIVE search: try the game data dir, then the readonly backups.

    ``live`` overrides the module-level LIVE (the pipeline passes the CDN cache
    or an explicit game dir). Backup dir names still embed 3219598 (legacy
    readonly backups on the author's PC); parameterize them when the CDN
    becomes the only source.
    """
    base = live if live is not None else LIVE
    for bdir in (base, base.parent / ".vi-jp-crc-readonly-3219598-backup", base.parent / ".jp-crc-readonly-3219598-backup"):
        p = bdir / rel
        if p.is_file():
            b = p.read_bytes()
            if expected_sha is None or hashlib.sha256(b).hexdigest() == expected_sha:
                return b
    raise FileNotFoundError(f"Original baseline not found for {rel} ({expected_sha})")


def solve_columns(cols: list[int], rhs: int):
    basis = {}
    for i, value in enumerate(cols):
        mask = 1 << i
        while value:
            bit = value.bit_length() - 1
            if bit not in basis:
                basis[bit] = (value, mask)
                break
            v, m = basis[bit]
            value ^= v
            mask ^= m
    mask = 0
    while rhs:
        bit = rhs.bit_length() - 1
        if bit not in basis:
            raise ValueError("CRC permutation basis is not full rank")
        v, m = basis[bit]
        rhs ^= v
        mask ^= m
    return mask, len(basis)


def read_table_index(plain: bytes):
    pos = 0
    base_cnt = struct.unpack_from("<I", plain, pos)[0]
    pos += 4
    base_tabs = {}
    for _ in range(base_cnt):
        sz = struct.unpack_from("<I", plain, pos)[0]
        pos += 4
        name = plain[pos : pos + sz].decode("utf-8")
        pos += sz
        off = struct.unpack_from("<I", plain, pos)[0]
        pos += 4
        base_tabs[name] = off
    lang_cnt = struct.unpack_from("<I", plain, pos)[0]
    pos += 4
    langs = {}
    for _ in range(lang_cnt):
        lsz = struct.unpack_from("<I", plain, pos)[0]
        pos += 4
        lname = plain[pos : pos + lsz].decode("utf-8")
        pos += lsz
        tcnt = struct.unpack_from("<I", plain, pos)[0]
        pos += 4
        tabs = {}
        for _ in range(tcnt):
            tsz = struct.unpack_from("<I", plain, pos)[0]
            pos += 4
            tname = plain[pos : pos + tsz].decode("utf-8")
            pos += tsz
            toff = struct.unpack_from("<I", plain, pos)[0]
            pos += 4
            tabs[tname] = toff
        langs[lname] = tabs
    return base_tabs, langs, pos


def sanitize_translations(work_dir: Path | None = None, new_ver: str | None = "3273853") -> dict[str, str]:
    """Build the JP->VI mapping from the translation JSONs in ``work_dir``.

    Loads the base (ast_* + vstr_*) plus EVERY ``new_*`` delta whose version
    is <= ``new_ver``, in ascending version order (a newer delta overrides
    an older one for the same source string). Translations accumulate
    across versions: a string translated in an older delta stays
    translated. ``new_ver=None`` loads ALL deltas found (no cap);
    ``new_ver=""`` (empty string) skips all deltas (base only). The old
    behaviour loaded base + exactly ONE ``new_{new_ver}`` file, which
    silently dropped older deltas whenever the target version had no delta
    of its own (e.g. 3299062 dropped the 2,172 new_3273853 entries because
    no new_3299062 file exists, so a rebuild lost 2,118 pool strings).
    """
    work = work_dir if work_dir is not None else WORK
    ast_unique = json.loads((work / "ast_unique.json").read_text("utf-8"))
    ast_vi_raw = json.loads((work / "ast_vi.json").read_text("utf-8"))
    vstr_unique = json.loads((work / "vstr_unique.json").read_text("utf-8"))
    vstr_vi_raw = json.loads((work / "vstr_vi.json").read_text("utf-8"))

    ph_re = re.compile(r"\{[0-9]+\}|%[sd]|\\n")
    mapping = {}

    def clean(src: str, vi: str) -> str:
        vi = vi.replace("\\xB7", "·").replace("\\xb7", "·")
        for p in ph_re.findall(src):
            if p not in vi:
                return src
        return apply_glossary(src, vi)

    for idx, src in enumerate(ast_unique):
        if str(idx) in ast_vi_raw:
            mapping[src] = clean(src, ast_vi_raw[str(idx)])
    for idx, (_, src) in enumerate(vstr_unique):
        if str(idx) in vstr_vi_raw:
            mapping[src] = clean(src, vstr_vi_raw[str(idx)])
    # Every new_* delta up to new_ver (None = all), ascending version order.
    # "" means base only (the CLI passes empty --new-ver to disable deltas).
    if new_ver != "":
        cap = int(new_ver) if new_ver is not None else None
        deltas: list[tuple[int, Path, Path]] = []
        for u_path in sorted(work.glob("new_*_unique.json")):
            m = re.fullmatch(r"new_(\d+)_unique\.json", u_path.name)
            if not m:
                continue
            ver = int(m.group(1))
            if cap is not None and ver > cap:
                continue
            v_path = work / f"new_{ver}_vi.json"
            if v_path.is_file():
                deltas.append((ver, u_path, v_path))
        for _ver, u_path, v_path in sorted(deltas):
            new_unique = json.loads(u_path.read_text("utf-8"))
            new_vi = json.loads(v_path.read_text("utf-8"))
            for idx, src in enumerate(new_unique):
                if str(idx) in new_vi:
                    mapping[src] = clean(src, new_vi[str(idx)])
    for src, vi in load_manual_overrides("jp").items():
        if vi == src:
            mapping[src] = src
        else:
            mapping[src] = clean(src, vi)
    return mapping


def build_jp_pool_bytes(pool_raw: bytes, trans_map: dict[str, str], jp_kids: dict[int, str]) -> tuple[bytes, dict[int, int], dict[str, int]]:
    """Pure pool build: patch a VI VStringPool from original pool bytes.

    No file reads/writes and no hardcoded pack names. Returns
    (candidate_bytes, kid_map, vi_to_new_id). The 4-byte CRC32 fixup sits
    inside unused hash padding (see the roundtrip assert at the end).
    """
    plain = V.decode_mmap(pool_raw)
    ht, b0, os0, hs0, cap0, cnt0 = struct.unpack_from("<6I", plain, 0)
    st_total, st_base, st_offs, st_start, st_cnt = struct.unpack_from("<5I", plain, ht)
    assert cnt0 == st_cnt
    assert ht + st_total == len(plain)

    # Collect all original hash items
    b_offs = struct.unpack_from(f"<{cap0}I", plain, os0 - 4120)
    items = []
    for bo in b_offs:
        if bo == 0:
            continue
        p = bo - 4120
        cnt = struct.unpack_from("<I", plain, p)[0]
        for j in range(cnt):
            h, k = struct.unpack_from("<Qi", plain, p + 4 + 12 * j)
            items.append((h, k))

    old_string_offsets = array("I")
    old_string_offsets.frombytes(plain[st_offs - 4120 : st_start - 4120])
    old_string_payload = plain[st_start - 4120 :]

    # Deduplicate new Vietnamese strings and assign IDs starting at st_cnt
    vi_to_new_id: dict[str, int] = {}
    kid_map: dict[int, int] = {}
    new_offsets_rel = []
    new_payload = bytearray()
    cur_end = len(old_string_payload)

    for old_kid, jp_str in sorted(jp_kids.items()):
        vi_str = trans_map.get(jp_str)
        if not vi_str or vi_str == jp_str:
            continue
        if vi_str not in vi_to_new_id:
            new_id = st_cnt + len(vi_to_new_id)
            vi_to_new_id[vi_str] = new_id
            b = vi_str.encode("utf-8")
            new_offsets_rel.append(cur_end)
            new_payload += struct.pack("<i", len(b))
            new_payload += b
            cur_end += 4 + len(b)
        kid_map[old_kid] = vi_to_new_id[vi_str]

    new_cnt = st_cnt + len(vi_to_new_id)
    full_payload = old_string_payload + bytes(new_payload)
    string_total = 20 + 4 * new_cnt + len(full_payload)
    desired = len(pool_raw) - 4120
    hash_total = desired - string_total
    print(f"Pool: old_cnt={st_cnt}, added_unique_vi={len(vi_to_new_id)}, new_payload={len(new_payload)} B, hash_total={hash_total}")

    chosen = None
    for cap in (1048573, 786433, 524287, 393209, 262139, 196597, 131071, 65521):
        occupied = len({h % cap for h, _ in items})
        used = 24 + 4 * cap + 4 * occupied + 12 * len(items)
        if hash_total - used >= 4:
            chosen = (cap, used)
            break
    assert chosen is not None, f"No hash capacity fits! hash_total={hash_total}"
    cap, used = chosen
    padding = hash_total - used
    print(f"Chosen hash cap={cap}, used={used}, padding={padding}")

    buckets: dict[int, list[tuple[int, int]]] = {}
    for h, k in items:
        buckets.setdefault(h % cap, []).append((h, k))

    hash_start = 4120 + 24 + 4 * cap
    offsets = array("I", [0]) * cap
    bucket_payload = bytearray()
    for bi, entries in sorted(buckets.items()):
        offsets[bi] = hash_start + len(bucket_payload)
        bucket_payload += struct.pack("<I", len(entries))
        for h, k in entries:
            bucket_payload += struct.pack("<Qi", h, k)
    assert 24 + len(offsets) * 4 + len(bucket_payload) == used

    new_string_start = 4120 + hash_total + 20 + 4 * new_cnt
    delta = new_string_start - st_start
    all_offsets = array("I", (x + delta for x in old_string_offsets))
    all_offsets.extend(new_string_start + rel for rel in new_offsets_rel)
    assert len(all_offsets) == new_cnt

    raw_plain = (
        struct.pack("<6I", hash_total, 4120, 4144, hash_start, cap, new_cnt)
        + offsets.tobytes()
        + bytes(bucket_payload)
        + bytes(padding)
        + struct.pack("<5I", string_total, 4120 + hash_total, 4120 + hash_total + 20, new_string_start, new_cnt)
        + all_offsets.tobytes()
        + full_payload
    )
    assert len(raw_plain) == desired

    candidate = bytearray(V.encode_mmap(raw_plain, pool_raw))
    target_crc = zlib.crc32(pool_raw) & 0xFFFFFFFF
    fixup = 4120 + used
    assert patch_crc(candidate, target_crc, fixup), "Pool patch_crc failed"
    assert len(candidate) == len(pool_raw)
    assert (zlib.crc32(bytes(candidate)) & 0xFFFFFFFF) == target_crc

    # Roundtrip check (excluding the 4-byte CRC32 fixup inside unused hash padding)
    chk = V.decode_mmap(bytes(candidate))
    assert chk[:used] == raw_plain[:used] and chk[used + 4 :] == raw_plain[used + 4 :]
    return bytes(candidate), kid_map, vi_to_new_id


def build_pool(trans_map: dict[str, str], jp_kids: dict[int, str], src_sha: str | None = None, *, pool_rel: str | None = None, out_dir: Path | None = None, manifest_path: Path | None = None, live: Path | None = None):
    """Back-compat I/O wrapper: read the pool from LIVE, build it, write to PAY, verify vs the LIVE manifest.

    Called with no optional args it behaves exactly as before. The pipeline
    (step 2) will call ``build_jp_pool_bytes`` directly with CDN bytes instead.
    """
    rel = pool_rel if pool_rel is not None else POOL_REL
    base = live if live is not None else LIVE
    out = out_dir if out_dir is not None else PAY
    orig_raw = read_orig(rel, src_sha, live=base)
    candidate, kid_map, vi_to_new_id = build_jp_pool_bytes(orig_raw, trans_map, jp_kids)
    dest = out / rel
    dest.parent.mkdir(parents=True, exist_ok=True)
    dest.write_bytes(candidate)
    mp = manifest_path if manifest_path is not None else base / ".res/raw_base_package/ManifestFiles/0release_raw_base_package_3299062.bytes"
    assert not C.verify(mp.read_bytes(), dest)
    print("[OK] VStringPool CRC & manifest verified!")
    return kid_map, vi_to_new_id


def build_jp_table_bytes(table_raw: bytes, kid_map: dict[int, int]) -> tuple[bytes, int, int]:
    """Pure table build: remap jp VStringIds and balance CRC32 from original table bytes.

    No file reads/writes and no hardcoded pack names. Returns
    (final_bytes, crc_rank, swaps_applied).
    """
    source_plain = V.decode_mmap(table_raw)
    plain = bytearray(source_plain)
    si = read_table_index(source_plain)

    # Remap every jp table VStringId
    remapped = 0
    for tname, toff in si[1]["jp"].items():
        p = toff - 4120
        n = struct.unpack_from("<I", plain, p)[0]
        t_start = p + 4
        c, r, *lens = struct.unpack_from(">6I", plain, t_start + 8)
        s = t_start + 36 + sum(lens)
        idx_type, idx_sz = struct.unpack_from("<II", plain, s)
        d_pos = s + 8 + idx_sz
        d_end = t_start + n
        for pos in range(d_pos, d_end, 12):
            old_kid = struct.unpack_from("<i", plain, pos + 8)[0]
            new_kid = kid_map.get(old_kid)
            if new_kid is not None:
                struct.pack_into("<i", plain, pos + 8, new_kid)
                remapped += 1
    print(f"Table: remapped {remapped} jp row string IDs")

    # Balance CRC32 via disjoint adjacent base-table index entry swaps
    n_idx = struct.unpack_from("<I", plain, 0)[0]
    pos = 4
    entries = []
    for _ in range(n_idx):
        start = pos
        sz = struct.unpack_from("<I", plain, pos)[0]
        pos += 4 + sz + 4
        entries.append((start, pos))
    swaps = []
    for i in range(0, min(192, len(entries) - 1), 2):
        a, m = entries[i]
        _, b = entries[i + 1]
        swaps.append((a, b, bytes(plain[m:b] + plain[a:m])))

    cand = bytearray(V.encode_mmap(bytes(plain), table_raw))
    base_crc = zlib.crc32(cand) & 0xFFFFFFFF
    cols = []
    for a, b, repl in swaps:
        q = 4120 + a
        r = 4120 + b
        saved = bytes(cand[q:r])
        diff = bytes(x ^ y for x, y in zip(plain[a:b], repl))
        cand[q:r] = bytes(x ^ y for x, y in zip(saved, diff))
        cols.append((zlib.crc32(cand) & 0xFFFFFFFF) ^ base_crc)
        cand[q:r] = saved

    orig_crc = zlib.crc32(table_raw) & 0xFFFFFFFF
    mask, rank = solve_columns(cols, orig_crc ^ base_crc)
    swapped = 0
    for i, (a, b, repl) in enumerate(swaps):
        if (mask >> i) & 1:
            plain[a:b] = repl
            swapped += 1

    assert read_table_index(bytes(plain)) == si
    final_cand = V.encode_mmap(bytes(plain), table_raw)
    assert len(final_cand) == len(table_raw)
    assert (zlib.crc32(final_cand) & 0xFFFFFFFF) == orig_crc
    assert V.decode_mmap(final_cand) == bytes(plain)
    return final_cand, rank, swapped


def build_table(kid_map: dict[int, int], src_sha: str | None = None, *, table_rel: str | None = None, out_dir: Path | None = None, manifest_path: Path | None = None, live: Path | None = None):
    """Back-compat I/O wrapper: read the table from LIVE, build it, write to PAY, verify vs the LIVE manifest.

    Called with no optional args it behaves exactly as before. The pipeline
    (step 2) will call ``build_jp_table_bytes`` directly with CDN bytes instead.
    """
    rel = table_rel if table_rel is not None else TABLE_REL
    base = live if live is not None else LIVE
    out = out_dir if out_dir is not None else PAY
    orig_raw = read_orig(rel, src_sha, live=base)
    final_cand, rank, swapped = build_jp_table_bytes(orig_raw, kid_map)
    dest = out / rel
    dest.parent.mkdir(parents=True, exist_ok=True)
    dest.write_bytes(final_cand)
    mp = manifest_path if manifest_path is not None else base / ".res/raw_streaming_package/ManifestFiles/0release_raw_streaming_package_3299062.bytes"
    assert not C.verify(mp.read_bytes(), dest)
    print(f"[OK] Language tables CRC & manifest verified! rank={rank}, swaps={swapped}")


def extract_live_jp_kids(pool_raw: bytes, table_raw: bytes) -> dict[int, str]:
    pool_plain = V.decode_mmap(pool_raw)
    table_plain = V.decode_mmap(table_raw)
    ht, _, _, _, _, _ = struct.unpack_from("<6I", pool_plain, 0)
    _, _, st_offs, _, st_cnt = struct.unpack_from("<5I", pool_plain, ht)
    offs = struct.unpack_from(f"<{st_cnt}I", pool_plain, st_offs - 4120)
    si = read_table_index(table_plain)
    jp_kids: dict[int, str] = {}
    for _, toff in si[1]["jp"].items():
        p = toff - 4120
        n = struct.unpack_from("<I", table_plain, p)[0]
        t_start = p + 4
        _, _, *lens = struct.unpack_from(">6I", table_plain, t_start + 8)
        s = t_start + 36 + sum(lens)
        _, idx_sz = struct.unpack_from("<II", table_plain, s)
        d_pos = s + 8 + idx_sz
        d_end = t_start + n
        for pos in range(d_pos, d_end, 12):
            kid = struct.unpack_from("<i", table_plain, pos + 8)[0]
            if 0 <= kid < st_cnt and kid not in jp_kids:
                o = offs[kid] - 4120
                slen = struct.unpack_from("<i", pool_plain, o)[0]
                if slen > 0:
                    val = pool_plain[o + 4 : o + 4 + slen].decode("utf-8", "replace")
                    if val:
                        jp_kids[kid] = val
    return jp_kids


def main(argv: list[str] | None = None):
    """CLI: build the VI JP pool + table. No flags = the old 3299062 workflow."""
    ap = argparse.ArgumentParser(description="Build VI JP VStringPool + language table from original .r files.")
    ap.add_argument("--live", type=Path, default=LIVE, help="Game data dir (default: %(default)s)")
    ap.add_argument("--work", type=Path, default=WORK, help="Translation JSON dir (default: %(default)s)")
    ap.add_argument("--pay", type=Path, default=PAY, help="Payload output dir (default: %(default)s)")
    ap.add_argument("--pool-rel", default=POOL_REL, help="Pool pack path inside the game data dir (default: %(default)s)")
    ap.add_argument("--table-rel", default=TABLE_REL, help="Table pack path inside the game data dir (default: %(default)s)")
    ap.add_argument("--pool-sha", default="e3773aea6277ef094e00bafdc803cad37e89a96f2a077eedd524d5ace8f57226", help="Expected SHA256 of the original pool (default: 3299062)")
    ap.add_argument("--table-sha", default="3b681b639ae10ccacfea9e2a23b09db1261506eddc10e39499422a03f29f2c30", help="Expected SHA256 of the original table (default: 3299062)")
    ap.add_argument("--manifest-ver", default="3299062", help="Version suffix of the 0release_*_3299062.bytes manifests (default: %(default)s)")
    ap.add_argument("--new-ver", default="3273853", help="Version suffix of new_<ver>_unique/vi.json (empty string disables that block; default: %(default)s)")
    args = ap.parse_args(argv)
    orig_pool = read_orig(args.pool_rel, args.pool_sha, live=args.live)
    orig_table = read_orig(args.table_rel, args.table_sha, live=args.live)
    jp_kids = extract_live_jp_kids(orig_pool, orig_table)
    trans_map = sanitize_translations(work_dir=args.work, new_ver=args.new_ver)
    print(f"Loaded {len(trans_map)} translations for {len(jp_kids)} non-empty JP kids")
    pool_mp = args.live / f".res/raw_base_package/ManifestFiles/0release_raw_base_package_{args.manifest_ver}.bytes"
    table_mp = args.live / f".res/raw_streaming_package/ManifestFiles/0release_raw_streaming_package_{args.manifest_ver}.bytes"
    kid_map, _ = build_pool(trans_map, jp_kids, args.pool_sha, pool_rel=args.pool_rel, out_dir=args.pay, manifest_path=pool_mp, live=args.live)
    build_table(kid_map, args.table_sha, table_rel=args.table_rel, out_dir=args.pay, manifest_path=table_mp, live=args.live)


if __name__ == "__main__":
    main()
