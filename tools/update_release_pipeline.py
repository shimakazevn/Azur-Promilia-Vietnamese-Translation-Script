# -*- coding: utf-8 -*-
"""One-command auto-update pipeline for Azur Promilia Vietnamese Localization (PC JP & Android JP).

Typical usage:
    python tools/update_release_pipeline.py --dry-run
    python tools/update_release_pipeline.py --version auto
    python tools/update_release_pipeline.py --version v1.0.17 --publish
"""
from __future__ import annotations

import argparse
from array import array
import base64
from datetime import datetime, timedelta, timezone
import gzip
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import sys
import urllib.request
import zlib

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / "tools"
PAYLOAD_VI = ROOT / "payload-vi"
SCRATCH = TOOLS / "logs" / "pipeline_cache"
DEFAULT_PC_GAME = Path(r"E:\YostarGames\AZUPRO_JP")
ANDROID_PKG = "com.Yostar.AzurpromiliaJP"


def _load_deblur_key_hex() -> str:
    """Load base64-encoded DEBLUR_KEY from environment or repo-root .env as hex."""
    val = os.environ.get("DEBLUR_KEY", "").strip()
    if not val and (ROOT / ".env").is_file():
        for raw_line in (ROOT / ".env").read_text(encoding="utf-8-sig").splitlines():
            line = raw_line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            k, v = line.split("=", 1)
            if k.strip() == "DEBLUR_KEY":
                val = v.strip().strip('"').strip("'")
                break
    return base64.b64decode(val).hex() if val else ""


DEBLUR_KEY_HEX = _load_deblur_key_hex()
CDN_BASE = "https://pjs-static.azurpromilia.jp/project-3/jp"
# TW CDN trả file flat (không có thư mục con theo platform) và KHÔNG cần JIMI launcher API.
TW_CDN_BASE = "https://l1-prod-patch-all-p3-cht.jimi-global.com/project-3/cht/windows"

sys.path.insert(0, str(ROOT / "CRC工具" / "crc"))
sys.path.insert(0, str(ROOT / "CRC工具" / "jp_crc"))
sys.path.insert(0, str(ROOT / "CRC工具" / "resource_decode"))

import crcchain as C  # noqa: E402
import nofog  # noqa: E402
import vi_codec as V  # noqa: E402
from build_vi_raw import build_jp_pool_bytes, build_jp_table_bytes, extract_live_jp_kids, read_source_bytes, read_table_index, sanitize_translations, solve_columns  # noqa: E402
from crcpatch import patch_crc  # noqa: E402


class PendingTranslationError(RuntimeError):
    """Raised when newly updated game assets contain untranslated strings."""


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        while chunk := f.read(1048576):
            h.update(chunk)
    return h.hexdigest()


def download_cdn_file(platform: str, filename: str, dest: Path, base: str | None = None, timeout: int = 60) -> Path:
    """Download a genuine original manifest or .r pack from Yostar/TW CDN.

    JP keeps the legacy ``CDN_BASE/<platform>/<filename>`` layout. TW passes
    ``base=TW_CDN_BASE`` because that CDN serves flat filenames.
    """
    dest.parent.mkdir(parents=True, exist_ok=True)
    url_base = base if base is not None else f"{CDN_BASE}/{platform}"
    url = f"{url_base}/{filename}"
    req = urllib.request.Request(url, headers={"User-Agent": "UnityPlayer/2022.3.62f3"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        data = r.read()
    # CDN serves some manifests gzip-encoded; crcchain.parse() needs raw YooAsset bytes.
    if data[:2] == b"\x1f\x8b":
        data = gzip.decompress(data)
    dest.write_bytes(data)
    return dest


def verify_manifest_hash(manifest_bytes: bytes, hash_bytes: bytes, label: str) -> None:
    """Verify CDN .hash is md5(manifest bytes after gunzip), lowercase ASCII."""
    expected = hashlib.md5(manifest_bytes).hexdigest().encode("ascii")
    actual = hash_bytes.strip().lower()
    if actual != expected:
        raise RuntimeError(
            f"Manifest .hash mismatch for {label}: expected {expected.decode('ascii')}, "
            f"got {actual.decode('ascii', 'replace')}"
        )


def run_cmd(cmd: list[str], cwd: Path = ROOT, check: bool = True, timeout: int | None = None) -> subprocess.CompletedProcess:
    try:
        res = subprocess.run(cmd, cwd=str(cwd), stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout)
    except subprocess.TimeoutExpired as exc:
        out = (exc.stdout or b"").decode("utf-8", "replace")
        raise RuntimeError(f"Command timed out after {timeout}s: {' '.join(cmd)}\n{out}") from exc
    out = res.stdout.decode("utf-8", "replace")
    if check and res.returncode != 0:
        raise RuntimeError(f"Command failed ({res.returncode}): {' '.join(cmd)}\n{out}")
    return res


def detect_latest_manifest_ver(manifest_dir: Path, pkg: str) -> str | None:
    if not manifest_dir.is_dir():
        return None
    pat = re.compile(rf"^0release_{re.escape(pkg)}_(\d+)\.bytes$")
    best_ver = -1
    best_str = None
    for p in manifest_dir.iterdir():
        if p.is_file():
            m = pat.match(p.name)
            if m and int(m.group(1)) > best_ver:
                best_ver = int(m.group(1))
                best_str = m.group(1)
    return best_str


def tw_manifest_pack_names(plan: dict) -> list[str]:
    """Derive TW manifest pack names from the current deployment plan, not hardcoded."""
    old_ver = str(plan.get("resource_version", ""))
    pat = re.compile(r"0release_(.+)_(\d+)\.bytes$")
    packs: list[str] = []
    for entry in plan.get("files", []):
        rel = str(entry.get("relative_path", ""))
        m = pat.search(rel)
        if not m or m.group(2) != old_ver:
            continue
        if m.group(1) not in packs:
            packs.append(m.group(1))
    if not packs:
        raise RuntimeError(f"No TW manifest entries found for resource_version={old_ver!r} in tw-deployment-vi.json")
    return packs


def fetch_tw_manifests(tw_ver: str) -> dict:
    """Fetch TW CDN manifests for tw_ver exactly; verify gunzip + .hash MD5."""
    if not re.fullmatch(r"\d+", tw_ver):
        raise ValueError(f"--tw-ver must be digits only, got {tw_ver!r}")

    plan_path = TOOLS / "tw-deployment-vi.json"
    plan = json.loads(plan_path.read_text(encoding="utf-8-sig"))
    old_ver = str(plan["resource_version"])
    packs = tw_manifest_pack_names(plan)
    cache = tw_manifest_dir(tw_ver)
    cache.mkdir(parents=True, exist_ok=True)

    fetched: list[str] = []
    for pkg in packs:
        name = f"0release_{pkg}_{tw_ver}"
        mf_path = cache / f"{name}.bytes"
        hash_path = cache / f"{name}.hash"
        if not mf_path.is_file():
            download_cdn_file("tw", mf_path.name, mf_path, base=TW_CDN_BASE, timeout=180)
            fetched.append(mf_path.name)
        if not hash_path.is_file():
            download_cdn_file("tw", hash_path.name, hash_path, base=TW_CDN_BASE, timeout=180)
            fetched.append(hash_path.name)
        verify_manifest_hash(mf_path.read_bytes(), hash_path.read_bytes(), mf_path.name)

    return {
        "old_ver": old_ver,
        "new_ver": tw_ver,
        "packs": packs,
        "cache": str(cache),
        "fetched_now": fetched,
        "hash_verified": len(packs),
    }


TW_CJK_RE = re.compile(r"[\u3040-\u30ff\u4e00-\u9fff\uf900-\ufaff]")
TW_STORY_TABLES = {"story", "story_convenient", "story_text"}


def tw_manifest_dir(ver: str) -> Path:
    return SCRATCH / "cdn" / "tw" / ver / "manifests"


def tw_pack_dir(ver: str) -> Path:
    return SCRATCH / "cdn" / "tw" / ver / "packs"


def tw_bundle_key(m: dict, bundle_index: int) -> tuple[int, int]:
    return tuple(m["hashes"][m["bundles"][bundle_index]["nameIndex"]])


def tw_old_pack_for_new(old_m: dict, new_m: dict, new_pack_index: int, label: str = "TW") -> int:
    """Locate the old pack corresponding to a new pack by content, then bundle hash."""
    npk = new_m["packs"][new_pack_index]
    direct = [i for i, p in enumerate(old_m["packs"]) if (p["size"], p["crc"]) == (npk["size"], npk["crc"])]
    votes: dict[int, int] = {}
    for bi, b in enumerate(new_m["bundles"]):
        if b["packId"] != new_pack_index:
            continue
        key = tw_bundle_key(new_m, bi)
        for obi, ob in enumerate(old_m["bundles"]):
            if tw_bundle_key(old_m, obi) == key:
                votes[ob["packId"]] = votes.get(ob["packId"], 0) + 1
    if direct:
        return max(direct, key=lambda i: votes.get(i, 0))
    if votes:
        return max(sorted(votes), key=lambda i: votes[i])
    raise PendingTranslationError(
        f"{label} pack {C.name_of(npk)} has no counterpart in the old manifest (size={npk['size']}, crc={npk['crc']})."
    )


def tw_manifest_for_rel(manifests: dict[str, dict], rel: str) -> dict:
    for pkg, m in manifests.items():
        if rel.startswith(f".res/{pkg}/") or rel.startswith(f"StreamingAssets/.res/{pkg}/"):
            return m
    fallback = "default_package" if "default_package" in manifests else next(iter(manifests))
    return manifests[fallback]


def tw_fetch_pack(ver: str, pack_name: str, manifest: dict) -> Path:
    """Download a flat TW .r pack and verify exact size/CRC32 against its manifest."""
    stem = pack_name[:-2] if pack_name.endswith(".r") else pack_name
    filename = f"{stem}.r"
    dest = tw_pack_dir(ver) / filename
    if not dest.is_file():
        download_cdn_file("tw", filename, dest, base=TW_CDN_BASE, timeout=180)
    pi, pk = C.find_pack(manifest, filename)
    data = dest.read_bytes()
    actual_crc = zlib.crc32(data) & 0xFFFFFFFF
    if len(data) != pk["size"] or actual_crc != pk["crc"]:
        raise PendingTranslationError(
            f"TW pack {pack_name} ({ver}) size/crc mismatch vs manifest: "
            f"got {len(data)}/{actual_crc}, expected {pk['size']}/{pk['crc']}"
        )
    return dest


def tw_pool_offsets(pool_plain: bytes) -> list[int]:
    ht = struct.unpack_from("<I", pool_plain, 0)[0]
    st_total, st_base, st_offs, st_start, st_cnt = struct.unpack_from("<5I", pool_plain, ht)
    if ht + st_total != len(pool_plain):
        raise PendingTranslationError(f"TW VStringPool layout unexpected (ht={ht}, total={st_total}, len={len(pool_plain)})")
    return list(struct.unpack_from(f"<{st_cnt}I", pool_plain, st_offs - 4120))


def tw_source_at(pool_plain: bytes, offs: list[int], kid: int) -> str:
    if kid < 0 or kid >= len(offs):
        return ""
    o = offs[kid] - 4120
    if o < 0 or o + 4 > len(pool_plain):
        return ""
    n = struct.unpack_from("<i", pool_plain, o)[0]
    if not 0 < n < 100000:
        return ""
    return pool_plain[o + 4 : o + 4 + n].decode("utf-8", "replace")


def tw_table_rows(table_plain: bytes, lang: str = "cht"):
    si = read_table_index(table_plain)
    if lang not in si[1]:
        raise PendingTranslationError(f"Table has no '{lang}' language (found {sorted(si[1])})")
    for tn, toff in si[1][lang].items():
        p = toff - 4120
        n = struct.unpack_from("<I", table_plain, p)[0]
        ts = p + 4
        _, _, *lens = struct.unpack_from(">6I", table_plain, ts + 8)
        s = ts + 36 + sum(lens)
        _, isz = struct.unpack_from("<II", table_plain, s)
        for pos in range(s + 8 + isz, ts + n, 12):
            rid, kid = struct.unpack_from("<qi", table_plain, pos)
            yield tn, rid, kid


def tw_cht_sources(pool_path: Path, table_path: Path) -> dict[tuple[str, int], str]:
    pool_plain = V.decode_mmap(pool_path.read_bytes())
    table_plain = V.decode_mmap(table_path.read_bytes())
    offs = tw_pool_offsets(pool_plain)
    out: dict[tuple[str, int], str] = {}
    for tn, rid, kid in tw_table_rows(table_plain, "cht"):
        key = (tn, rid)
        if key in out:
            continue
        src = tw_source_at(pool_plain, offs, kid)
        if src:
            out[key] = src
    return out


def tw_jp_vi_by_key() -> dict[tuple[str, int], str]:
    """Read the shipped JP VI pool/table and index translations by (table, row)."""
    plan = json.loads((TOOLS / "jp-deployment-vi.json").read_text(encoding="utf-8-sig"))
    pool_rel = next(
        f["relative_path"] for f in plan["files"]
        if f["relative_path"].startswith(".res/raw_base_package/BundleFiles/")
    )
    table_rel = next(
        f["relative_path"] for f in plan["files"]
        if f["relative_path"].startswith(".res/raw_streaming_package/BundleFiles/")
    )
    pool_plain = V.decode_mmap((PAYLOAD_VI / "jp_game" / pool_rel).read_bytes())
    table_plain = V.decode_mmap((PAYLOAD_VI / "jp_game" / table_rel).read_bytes())
    offs = tw_pool_offsets(pool_plain)
    out: dict[tuple[str, int], str] = {}
    for tn, rid, kid in tw_table_rows(table_plain, "jp"):
        v = tw_source_at(pool_plain, offs, kid)
        if v and (tn, rid) not in out:
            out[(tn, rid)] = v
    return out


def tw_build_translation_map(pool_path: Path, table_path: Path, extra_path: Path) -> tuple[dict, dict, list]:
    """Resolve TW cht rows to existing VI text only; never generate translations."""
    if not extra_path.is_file():
        raise FileNotFoundError(f"TW VI extra dictionary not found: {extra_path}")
    jp_by_key = tw_jp_vi_by_key()
    extra = json.loads(extra_path.read_text(encoding="utf-8"))
    san = sanitize_translations()

    pool_plain = V.decode_mmap(pool_path.read_bytes())
    table_plain = V.decode_mmap(table_path.read_bytes())
    offs = tw_pool_offsets(pool_plain)
    row_vi: dict[tuple[str, int], str] = {}
    unresolved: list[dict] = []
    kinds = {"jp_key": 0, "tw_extra": 0, "jp_text": 0, "passthrough": 0}
    for tn, rid, kid in tw_table_rows(table_plain, "cht"):
        key = (tn, rid)
        if key in row_vi:
            continue
        src = tw_source_at(pool_plain, offs, kid)
        if not src:
            continue
        check_src = src[:-2] if tn == "library_readings" and rid == 86011015070976 and src.endswith('"},') else src
        v = jp_by_key.get(key)
        kind = "jp_key"
        if not (v and not TW_CJK_RE.search(v)):
            if check_src in extra:
                v, kind = extra[check_src], "tw_extra"
            elif src in san:
                v, kind = san[src], "jp_text"
            elif not TW_CJK_RE.search(src):
                v, kind = src, "passthrough"
            else:
                unresolved.append({"table": tn, "row_id": rid, "source": src})
                continue
        if src.count("|") == 1 and v.count("|") == 0 and tn in TW_STORY_TABLES:
            v = v + "|" + v
        kinds[kind] += 1
        row_vi[key] = v

    coverage = {
        "jp_keys": len(jp_by_key),
        "tw_extra": len(extra),
        "jp_text": len(san),
        "rows": len(row_vi),
        "unique_vi": len(set(row_vi.values())),
        "kinds": kinds,
        "unresolved": len(unresolved),
        "extra_path": str(extra_path),
    }
    return row_vi, coverage, unresolved


def analyze_tw_update(
    tw_ver: str,
    dry_run: bool,
    new_report: dict | None = None,
    include_translation_map: bool = False,
    tw_extra_path: Path | None = None,
) -> dict:
    """Analyze TW CDN manifests against tw-deployment-vi.json without raising the final guard.

    The returned dict keeps private ``_`` keys for the later auto-rebuild steps.
    Use ``guard_tw_update()`` for the legacy fetch+diff+guard behavior.
    """
    plan_path = TOOLS / "tw-deployment-vi.json"
    plan = json.loads(plan_path.read_text(encoding="utf-8-sig"))
    old_ver = str(plan["resource_version"])
    new_report = new_report or fetch_tw_manifests(tw_ver)
    packs = list(new_report["packs"])
    old_report = fetch_tw_manifests(old_ver)
    if old_report["packs"] != packs:
        raise PendingTranslationError(
            f"TW manifest pack set changed: old={old_report['packs']}, new={packs}. Manual rebuild required."
        )

    def load(pkg: str, ver: str) -> dict:
        return C.parse((tw_manifest_dir(ver) / f"0release_{pkg}_{ver}.bytes").read_bytes())

    old_m = {pkg: load(pkg, old_ver) for pkg in packs}
    new_m = {pkg: load(pkg, tw_ver) for pkg in packs}
    default_pkg = "default_package" if "default_package" in packs else packs[-1]
    old_names = {C.name_of(p): p for m in old_m.values() for p in m["packs"]}
    new_names = {C.name_of(p): p for m in new_m.values() for p in m["packs"]}
    packs_added = sorted(set(new_names) - set(old_names))
    packs_removed = sorted(set(old_names) - set(new_names))

    file_status: list[dict] = []
    raw_pack_pairs: list[tuple[str, str, str, str]] = []  # (pkg, old_name, new_name, rel)
    for entry in plan["files"]:
        rel = entry["relative_path"]
        if "ManifestFiles" in rel:
            file_status.append({"relative_path": rel, "status": "MANIFEST"})
            continue
        om = tw_manifest_for_rel(old_m, rel)
        nm = tw_manifest_for_rel(new_m, rel)
        base = Path(rel).name
        new_pack_indices = [i for i, p in enumerate(nm["packs"]) if C.name_of(p) == base]
        if new_pack_indices:
            new_pi = new_pack_indices[0]
            old_pi = tw_old_pack_for_new(om, nm, new_pi)
            op, np = om["packs"][old_pi], nm["packs"][new_pi]
            status = "UNCHANGED" if (op["size"], op["crc"]) == (np["size"], np["crc"]) else "CHANGED"
            file_status.append({
                "relative_path": rel,
                "status": status,
                "old_name": C.name_of(op),
                "new_name": C.name_of(np),
            })
            if rel.startswith((".res/raw_base_package/", ".res/raw_streaming_package/")):
                pkg = "raw_base_package" if "raw_base_package" in rel else "raw_streaming_package"
                raw_pack_pairs.append((pkg, C.name_of(op), C.name_of(np), rel))
            continue

        if "crc32" in entry:
            size, crc = int(entry["size"]), int(entry["crc32"])
        else:
            size, crc = int(entry["size"]), -1
        old_bis = [i for i, b in enumerate(om["bundles"]) if b["size"] == size and b["crc"] == crc] if crc >= 0 else []
        if not old_bis:
            # Built-in/static files are not tracked by the TW CDN manifest. Verify
            # the shipped VI payload itself instead of treating them as changed.
            local = PAYLOAD_VI / "tw_game" / rel
            if not local.is_file():
                raise PendingTranslationError(f"TW built-in payload file missing: {local}")
            data = local.read_bytes()
            if (len(data) != size or (crc >= 0 and (zlib.crc32(data) & 0xFFFFFFFF) != crc)
                    or sha256_bytes(data) != str(entry.get("target_sha256", ""))):
                raise PendingTranslationError(f"TW built-in payload file changed vs deployment plan: {rel}")
            file_status.append({"relative_path": rel, "status": "BUILTIN_OK"})
            continue
        key = tw_bundle_key(om, old_bis[0])
        new_bis = [i for i, b in enumerate(nm["bundles"]) if tw_bundle_key(nm, i) == key]
        if not new_bis and rel.startswith((".res/raw_base_package/", ".res/raw_streaming_package/")):
            if 0 <= old_bis[0] < len(nm["bundles"]):
                new_bis = [old_bis[0]]
        if not new_bis:
            file_status.append({"relative_path": rel, "status": "REMOVED"})
            continue
        nb = nm["bundles"][new_bis[0]]
        status = "UNCHANGED" if nb["size"] == size and nb["crc"] == crc else "CHANGED"
        new_name = C.name_of(nm["packs"][nb["packId"]])
        file_status.append({
            "relative_path": rel,
            "status": status,
            "old_name": base,
            "new_name": new_name,
            "old_bundle": old_bis[0],
            "new_bundle": new_bis[0],
        })
        if rel.startswith((".res/raw_base_package/", ".res/raw_streaming_package/")):
            pkg = "raw_base_package" if "raw_base_package" in rel else "raw_streaming_package"
            raw_pack_pairs.append((pkg, base, new_name, rel))

    pool_old = pool_new = table_old = table_new = None
    for pkg, old_name, new_name, rel in raw_pack_pairs:
        old_path = tw_fetch_pack(old_ver, old_name, old_m[pkg])
        new_path = tw_fetch_pack(tw_ver, new_name, new_m[pkg])
        try:
            si = read_table_index(V.decode_mmap(new_path.read_bytes()))
            has_cht = "cht" in si[1]
        except Exception:
            has_cht = False
        if has_cht:
            table_old, table_new = old_path, new_path
        else:
            pool_old, pool_new = old_path, new_path
    if not (pool_old and pool_new and table_old and table_new):
        raise PendingTranslationError(
            "Could not locate TW pool/table packs from manifest content; refusing to guess pack names."
        )

    old_rows = tw_cht_sources(pool_old, table_old)
    new_rows = tw_cht_sources(pool_new, table_new)
    new_keys = sorted(set(new_rows) - set(old_rows))
    changed_keys = sorted(k for k in set(new_rows) & set(old_rows) if old_rows[k] != new_rows[k])
    pending = [
        {
            "table": k[0],
            "row_id": k[1],
            "old_source": old_rows.get(k, ""),
            "new_source": new_rows[k],
        }
        for k in new_keys + changed_keys
        if TW_CJK_RE.search(new_rows[k])
    ]

    translation_map: dict[tuple[str, int], str] = {}
    translation_report: dict = {"skipped": True}
    if include_translation_map:
        extra_path = tw_extra_path or TOOLS / "tw_extra_vi.json"
        translation_map, translation_report, unresolved = tw_build_translation_map(pool_new, table_new, extra_path)
        pending = [
            p for p in pending
            if (p["table"], p["row_id"]) not in translation_map
            or TW_CJK_RE.search(translation_map[(p["table"], p["row_id"])])
        ]
        seen_pending = {(p["table"], p["row_id"], p["new_source"]) for p in pending}
        for item in unresolved:
            key = (item["table"], item["row_id"])
            sig = (item["table"], item["row_id"], item["source"])
            if sig in seen_pending:
                continue
            seen_pending.add(sig)
            pending.append({
                "table": item["table"],
                "row_id": item["row_id"],
                "old_source": old_rows.get(key, ""),
                "new_source": item["source"],
            })

    structural = [
        f for f in file_status
        if f["status"] not in ("UNCHANGED", "MANIFEST", "BUILTIN_OK")
    ]
    report = {
        "old_ver": old_ver,
        "new_ver": tw_ver,
        "packs_added": packs_added,
        "packs_removed": packs_removed,
        "file_status": file_status,
        "cht_rows_old": len(old_rows),
        "cht_rows_new": len(new_rows),
        "pending_strings": len(pending),
        "translation": translation_report,
        "dry_run": dry_run,
        "pending": pending,
        "structural_changes": structural,
        "_row_vi": translation_map,
        "_packs": packs,
        "_old_manifests": old_m,
        "_new_manifests": new_m,
        "_pool_old": str(pool_old) if pool_old else None,
        "_pool_new": str(pool_new) if pool_new else None,
        "_table_old": str(table_old) if table_old else None,
        "_table_new": str(table_new) if table_new else None,
        "_raw_pack_pairs": raw_pack_pairs,
    }
    return report


def tw_public_report(report: dict) -> dict:
    """Strip private analysis keys before putting a report into CLI summary."""
    return {
        k: v for k, v in report.items()
        if not k.startswith("_") and k not in ("pending", "structural_changes")
    }


def tw_raise_if_pending(report: dict) -> None:
    pending = report.get("pending", [])
    if not pending:
        return
    tw_ver = str(report["new_ver"])
    export = tw_pack_dir(tw_ver) / f"pending_translation_{tw_ver}.json"
    export.parent.mkdir(parents=True, exist_ok=True)
    export.write_text(json.dumps(pending, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    report["pending_export"] = str(export)
    raise PendingTranslationError(
        f"Found {len(pending)} new/changed untranslated TW strings in {tw_ver}; exported to {export}. "
        "No auto-translation performed."
    )


def guard_tw_update(report: dict) -> dict:
    """Legacy behavior: stop on untranslated strings or any structural change."""
    tw_raise_if_pending(report)

    structural = report.get("structural_changes", [])
    packs_added = report.get("packs_added", [])
    packs_removed = report.get("packs_removed", [])
    if structural or packs_added or packs_removed or report.get("old_ver") != report.get("new_ver"):
        raise PendingTranslationError(
            f"TW {report.get('old_ver')} -> {report.get('new_ver')} changes {len(structural)} payload file(s), "
            f"{len(packs_added)} added pack(s), {len(packs_removed)} removed pack(s). "
            "Manual rebuild required (auto-rebuild is a separate task)."
        )
    return tw_public_report(report)


def tw_staging_dir(ver: str) -> Path:
    return SCRATCH / "tw_rebuild" / ver / "staging"


def tw_write_staged_file(staging: Path, rel: str, data: bytes) -> Path:
    out = staging / rel
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_bytes(data)
    return out


def tw_payload_files(plan: dict) -> list[Path]:
    root = PAYLOAD_VI / "tw_game"
    return [root / e["relative_path"] for e in plan.get("files", [])]


def tw_backup_payload(plan: dict, tw_ver: str) -> dict:
    backup_root = SCRATCH / f"tw_{tw_ver}_backup_before_apply"
    latest = backup_root / "latest"
    previous = backup_root / "previous"
    if previous.exists():
        shutil.rmtree(previous)
    if latest.exists():
        latest.replace(previous)
    latest.mkdir(parents=True, exist_ok=True)
    copied = []
    for src in tw_payload_files(plan):
        if not src.is_file():
            continue
        rel = src.relative_to(PAYLOAD_VI / "tw_game")
        dst = latest / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dst)
        copied.append(str(rel))
    plan_backup = latest / "tw-deployment-vi.json"
    plan_backup.write_text((TOOLS / "tw-deployment-vi.json").read_text(encoding="utf-8"), encoding="utf-8", newline="\n")
    return {"backup_dir": str(latest), "previous_dir": str(previous) if previous.exists() else None, "files": len(copied)}


def tw_promote_staging(rebuild_report: dict, tw_ver: str) -> dict:
    if not rebuild_report.get("ok"):
        raise PendingTranslationError("Refusing to promote TW staging: rebuild verification not 14/14 OK")
    plan = rebuild_report["expected_plan"]
    staging = Path(rebuild_report["staging_dir"])
    plan_path = TOOLS / "tw-deployment-vi.json"
    old_plan = json.loads(plan_path.read_text(encoding="utf-8-sig")) if plan_path.is_file() else plan
    backup = tw_backup_payload(old_plan, tw_ver)

    changed = []
    for entry in plan["files"]:
        rel = entry["relative_path"]
        src = staging / rel
        dst = PAYLOAD_VI / "tw_game" / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        data = src.read_bytes()
        before = dst.read_bytes() if dst.is_file() else None
        if before != data:
            dst.write_bytes(data)
            changed.append(rel)

    new_rels = {e["relative_path"] for e in plan["files"]}
    for old_e in old_plan.get("files", []):
        old_rel = old_e["relative_path"]
        if old_rel not in new_rels and ("/BundleFiles/" in old_rel or "/ManifestFiles/" in old_rel):
            stale = PAYLOAD_VI / "tw_game" / old_rel
            if stale.is_file():
                stale.unlink()

    plan_txt = json.dumps(plan, ensure_ascii=False, indent=2) + "\n"
    before_plan = plan_path.read_text(encoding="utf-8") if plan_path.is_file() else None
    plan_changed = before_plan != plan_txt
    if plan_changed:
        plan_path.write_text(plan_txt, encoding="utf-8", newline="\n")

    payload_checks = tw_compare_dir(PAYLOAD_VI / "tw_game", plan, missing_error="missing_in_payload")
    ok = all(c["ok"] for c in payload_checks)
    if not ok:
        bad = [c for c in payload_checks if not c["ok"]]
        raise PendingTranslationError(f"TW payload post-verify failed: {bad[:3]}")

    # C.verify for rebuilt packs present in staging.
    for pkg in ("raw_base_package", "raw_streaming_package"):
        mf_rel = f".res/{pkg}/ManifestFiles/0release_{pkg}_{tw_ver}.bytes"
        mf = (PAYLOAD_VI / "tw_game" / mf_rel).read_bytes()
        pack_rel = next(e["relative_path"] for e in plan["files"] if e["relative_path"].startswith(f".res/{pkg}/BundleFiles/"))
        errs = C.verify(mf, PAYLOAD_VI / "tw_game" / pack_rel)
        if errs:
            raise PendingTranslationError(f"TW post-verify C.verify failed for {pack_rel}: {errs}")

    def_mf = (PAYLOAD_VI / "tw_game" / f".res/default_package/ManifestFiles/0release_default_package_{tw_ver}.bytes").read_bytes()
    ast_rel = next(e["relative_path"] for e in plan["files"] if e["relative_path"].startswith(".res/default_package/BundleFiles/"))
    ast_errs = C.verify(def_mf, PAYLOAD_VI / "tw_game" / ast_rel)
    if ast_errs:
        raise PendingTranslationError(f"TW post-verify C.verify failed for {ast_rel}: {ast_errs}")

    return {
        "backup": backup,
        "changed_files": changed,
        "plan_changed": plan_changed,
        "payload_ok": ok,
        "payload_checks": payload_checks,
    }


def tw_copy_payload_to_staging(staging: Path, rel: str) -> Path:
    src = PAYLOAD_VI / "tw_game" / rel
    if not src.is_file():
        raise FileNotFoundError(f"TW payload file missing: {src}")
    return tw_write_staged_file(staging, rel, src.read_bytes())


def tw_build_pool_bytes(pool_src: Path, row_vi: dict[tuple[str, int], str]) -> tuple[bytes, dict[str, int]]:
    pool_raw = pool_src.read_bytes()
    pool_plain = V.decode_mmap(pool_raw)
    ht, b0, os0, hs0, cap0, cnt0 = struct.unpack_from("<6I", pool_plain, 0)
    st_total, st_base, st_offs, st_start, st_cnt = struct.unpack_from("<5I", pool_plain, ht)
    if cnt0 != st_cnt or ht + st_total != len(pool_plain):
        raise PendingTranslationError("TW pool layout unexpected; refusing to rebuild")

    b_offs = struct.unpack_from(f"<{cap0}I", pool_plain, struct.unpack_from("<6I", pool_plain, 0)[2] - 4120)
    items: list[tuple[int, int]] = []
    for bo in b_offs:
        if bo == 0:
            continue
        p = bo - 4120
        n = struct.unpack_from("<I", pool_plain, p)[0]
        for j in range(n):
            h, k = struct.unpack_from("<Qi", pool_plain, p + 4 + 12 * j)
            items.append((h, k))

    old_string_offsets = array("I")
    old_string_offsets.frombytes(pool_plain[st_offs - 4120 : st_start - 4120])
    old_payload = pool_plain[st_start - 4120 :]
    vi_to_new: dict[str, int] = {}
    new_rel_offsets: list[int] = []
    new_payload = bytearray()
    cur_end = len(old_payload)
    for v in dict.fromkeys(row_vi.values()):
        nid = cnt0 + len(vi_to_new)
        vi_to_new[v] = nid
        b = v.encode("utf-8")
        new_rel_offsets.append(cur_end)
        new_payload += struct.pack("<i", len(b)) + b
        cur_end += 4 + len(b)
    new_cnt = cnt0 + len(vi_to_new)
    full_payload = bytes(old_payload) + bytes(new_payload)
    string_total = 20 + 4 * new_cnt + len(full_payload)
    desired = len(pool_raw) - 4120
    hash_total = desired - string_total

    chosen = None
    for cap in (1048573, 786433, 524287, 393209, 262139, 196597, 131071, 65521):
        occupied = len({h % cap for h, _ in items})
        used = 24 + 4 * cap + 4 * occupied + 12 * len(items)
        if hash_total - used >= 4:
            chosen = (cap, used)
            break
    if chosen is None:
        raise PendingTranslationError(f"TW pool hash capacity does not fit (hash_total={hash_total})")
    cap, used = chosen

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

    new_string_start = 4120 + hash_total + 20 + 4 * new_cnt
    delta = new_string_start - st_start
    all_offsets = array("I", (x + delta for x in old_string_offsets))
    all_offsets.extend(new_string_start + rel for rel in new_rel_offsets)

    raw_plain = (
        struct.pack("<6I", hash_total, 4120, 4144, hash_start, cap, new_cnt)
        + offsets.tobytes()
        + bytes(bucket_payload)
        + bytes(hash_total - used)
        + struct.pack("<5I", string_total, 4120 + hash_total, 4120 + hash_total + 20, new_string_start, new_cnt)
        + all_offsets.tobytes()
        + full_payload
    )
    if len(raw_plain) != desired:
        raise PendingTranslationError(f"TW rebuilt pool size mismatch: got {len(raw_plain)}, want {desired}")

    cand = bytearray(V.encode_mmap(raw_plain, pool_raw))
    target_crc = zlib.crc32(pool_raw) & 0xFFFFFFFF
    if not patch_crc(cand, target_crc, 4120 + used):
        raise PendingTranslationError("TW pool CRC patch failed")
    return bytes(cand), vi_to_new


def tw_build_table_bytes(table_src: Path, row_vi: dict[tuple[str, int], str], vi_to_new: dict[str, int]) -> bytes:
    orig_raw = table_src.read_bytes()
    source_plain = V.decode_mmap(orig_raw)
    plain = bytearray(source_plain)
    si_new = read_table_index(source_plain)

    row_kid = {rk: vi_to_new[v] for rk, v in row_vi.items() if v in vi_to_new}
    for tn, toff in si_new[1]["cht"].items():
        p = toff - 4120
        n = struct.unpack_from("<I", plain, p)[0]
        ts = p + 4
        _, _, *lens = struct.unpack_from(">6I", plain, ts + 8)
        s = ts + 36 + sum(lens)
        _, isz = struct.unpack_from("<II", plain, s)
        for pos in range(s + 8 + isz, ts + n, 12):
            rk = (tn, struct.unpack_from("<q", plain, pos)[0])
            nk = row_kid.get(rk)
            if nk is not None:
                struct.pack_into("<i", plain, pos + 8, nk)

    n_idx = struct.unpack_from("<I", plain, 0)[0]
    pos, entries = 4, []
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

    cand = bytearray(V.encode_mmap(bytes(plain), orig_raw))
    base_crc = zlib.crc32(cand) & 0xFFFFFFFF
    cols = []
    for a, b, repl in swaps:
        q, r = 4120 + a, 4120 + b
        saved = bytes(cand[q:r])
        diff = bytes(x ^ y for x, y in zip(plain[a:b], repl))
        cand[q:r] = bytes(x ^ y for x, y in zip(saved, diff))
        cols.append((zlib.crc32(cand) & 0xFFFFFFFF) ^ base_crc)
        cand[q:r] = saved

    orig_crc = zlib.crc32(orig_raw) & 0xFFFFFFFF
    mask, rank = solve_columns(cols, orig_crc ^ base_crc)
    for i, (a, b, repl) in enumerate(swaps):
        if (mask >> i) & 1:
            plain[a:b] = repl
    assert read_table_index(bytes(plain)) == si_new

    final = V.encode_mmap(bytes(plain), orig_raw)
    if len(final) != len(orig_raw) or (zlib.crc32(final) & 0xFFFFFFFF) != orig_crc:
        raise PendingTranslationError(f"TW table CRC/size patch failed (rank={rank})")
    return final


def tw_find_changed_ast_bundle(old_ast_pack: Path, new_ast_pack: Path, old_m: dict, new_m: dict) -> tuple[int, int]:
    old_pi, _ = C.find_pack(old_m, old_ast_pack.name)
    new_pi, _ = C.find_pack(new_m, new_ast_pack.name)
    old_segs = C.segments(old_m, old_pi)
    new_segs = C.segments(new_m, new_pi)
    changed = []
    for bi, _, _ in old_segs:
        ob = old_m["bundles"][bi]
        nbis = [ni for ni, _, _ in new_segs if tw_bundle_key(new_m, ni) == tw_bundle_key(old_m, bi)]
        if not nbis:
            continue
        nbi = nbis[0]
        nb = new_m["bundles"][nbi]
        if (ob["size"], ob["crc"]) != (nb["size"], nb["crc"]):
            changed.append((bi, nbi))
    if len(changed) != 1:
        raise PendingTranslationError(
            f"Expected exactly 1 changed AST bundle by hash key, got {len(changed)} for {old_ast_pack.name} -> {new_ast_pack.name}"
        )
    return changed[0]


def tw_manifest_ranges_for_ast(old_mf: dict, new_mf_bytes: bytes, pack_index: int, changed_bundle: int) -> list[dict]:
    bpos = old_mf["bundle_count_offset"] + 4 + changed_bundle * 56
    ppos = old_mf["pack_count_offset"] + 4 + pack_index * 48
    ranges = [
        {"offset": bpos, "length": 8, "target_hex": new_mf_bytes[bpos:bpos + 8].hex()},
        {"offset": bpos + 8, "length": 4, "target_hex": new_mf_bytes[bpos + 8:bpos + 12].hex()},
    ]
    for bi2, _, _ in C.segments(old_mf, pack_index):
        if bi2 > changed_bundle:
            op = old_mf["bundle_count_offset"] + 4 + bi2 * 56 + 36
            ranges.append({"offset": op, "length": 8, "target_hex": new_mf_bytes[op:op + 8].hex()})
    ranges += [
        {"offset": ppos + 32, "length": 8, "target_hex": new_mf_bytes[ppos + 32:ppos + 40].hex()},
        {"offset": ppos + 44, "length": 4, "target_hex": new_mf_bytes[ppos + 44:ppos + 48].hex()},
    ]
    return ranges


def tw_compare_dir(root: Path, plan: dict, missing_error: str = "missing_file") -> list[dict]:
    checks = []
    for entry in plan.get("files", []):
        rel = entry["relative_path"]
        p = root / rel
        if not p.is_file():
            checks.append({"relative_path": rel, "ok": False, "error": missing_error})
            continue
        data = p.read_bytes()
        actual = {
            "size": len(data),
            "crc32": zlib.crc32(data) & 0xFFFFFFFF,
            "sha256": sha256_bytes(data),
        }
        exp = {
            "size": int(entry["size"]),
            "crc32": int(entry["crc32"]),
            "sha256": str(entry["target_sha256"]),
        }
        ok = actual == exp
        item = {"relative_path": rel, "ok": ok, "actual": actual, "expected": exp}
        if not ok:
            item["error"] = "mismatch"
        checks.append(item)
    return checks


def tw_compare_staging(staging: Path, plan: dict) -> list[dict]:
    return tw_compare_dir(staging, plan, missing_error="missing_in_staging")


def tw_expected_plan(
    old_plan: dict,
    tw_ver: str,
    staging: Path,
    pack_renames: dict[str, str] | None = None,
    source_paths: dict[str, Path] | None = None,
    ast_manifest_ranges: list[dict] | None = None,
) -> dict:
    """Build expected deployment plan for staging verification/promotion."""
    plan = json.loads(json.dumps(old_plan, ensure_ascii=False))
    plan["resource_version"] = str(tw_ver)
    plan["status"] = "ready"
    old_ver = str(old_plan.get("resource_version", ""))
    if old_ver and old_ver in str(plan.get("backup_dir", "")):
        plan["backup_dir"] = str(plan["backup_dir"]).replace(old_ver, str(tw_ver))
    ver_re = re.compile(rf"(?<=_){re.escape(old_ver)}(?=\.(?:bytes|hash)$)")
    renames = pack_renames or {}
    srcs = source_paths or {}
    def_mf_rel = f".res/default_package/ManifestFiles/0release_default_package_{tw_ver}.bytes"
    new_files = []
    for entry in plan.get("files", []):
        orig_rel = entry["relative_path"]
        rel = renames.get(orig_rel, ver_re.sub(str(tw_ver), orig_rel))
        src = staging / rel
        if not src.is_file():
            # allow unchanged non-manifest files that kept old relative path
            src_old = staging / orig_rel
            if src_old.is_file():
                rel = orig_rel
                src = src_old
            else:
                raise FileNotFoundError(f"Staging missing expected file for plan: {rel}")
        data = src.read_bytes()
        entry["relative_path"] = rel
        entry["size"] = len(data)
        entry["crc32"] = zlib.crc32(data) & 0xFFFFFFFF
        if rel in srcs and srcs[rel].is_file():
            entry["source_sha256"] = sha256_file(srcs[rel])
        entry["target_sha256"] = sha256_bytes(data)
        if "manifest_hash_for" in entry:
            entry["manifest_hash_for"] = rel.replace(".hash", ".bytes")
        if rel == def_mf_rel and ast_manifest_ranges is not None:
            entry["manifest_ranges"] = ast_manifest_ranges
        new_files.append(entry)
    plan["files"] = new_files
    return plan


def rebuild_tw_payload(tw_ver: str, analysis: dict, plan: dict) -> dict:
    """Rebuild TW VI payload into staging and compare against tw-deployment-vi.json."""
    tw_raise_if_pending(analysis)
    row_vi = analysis.get("_row_vi") or {}
    if not row_vi:
        raise PendingTranslationError("TW rebuild requested without translation map; set include_translation_map=True")

    staging = tw_staging_dir(tw_ver)
    if staging.exists():
        shutil.rmtree(staging)
    staging.mkdir(parents=True, exist_ok=True)

    old_m = analysis["_old_manifests"]
    new_m = analysis["_new_manifests"]
    pool_new_path = Path(analysis["_pool_new"])
    table_new_path = Path(analysis["_table_new"])

    def _pkg_for_pack(pack_path: Path) -> str:
        name = pack_path.name
        for pkg, m in new_m.items():
            try:
                C.find_pack(m, name)
                return pkg
            except ValueError:
                continue
        raise PendingTranslationError(f"Cannot locate manifest package for TW pack: {name}")

    pool_pkg = _pkg_for_pack(pool_new_path)
    table_pkg = _pkg_for_pack(table_new_path)

    old_pool_rel = next(e["relative_path"] for e in plan["files"] if e["relative_path"].startswith(".res/raw_base_package/BundleFiles/"))
    pool_rel = f".res/{pool_pkg}/BundleFiles/{pool_new_path.name}"
    pool_bytes, vi_to_new = tw_build_pool_bytes(pool_new_path, row_vi)
    tw_write_staged_file(staging, pool_rel, pool_bytes)
    pool_mf = (tw_manifest_dir(tw_ver) / f"0release_{pool_pkg}_{tw_ver}.bytes").read_bytes()
    pool_errs = C.verify(pool_mf, staging / pool_rel)
    if pool_errs:
        raise PendingTranslationError(f"TW pool verify failed: {pool_errs}")

    old_table_rel = next(e["relative_path"] for e in plan["files"] if e["relative_path"].startswith(".res/raw_streaming_package/BundleFiles/"))
    table_rel = f".res/{table_pkg}/BundleFiles/{table_new_path.name}"
    table_bytes = tw_build_table_bytes(table_new_path, row_vi, vi_to_new)
    tw_write_staged_file(staging, table_rel, table_bytes)
    table_mf = (tw_manifest_dir(tw_ver) / f"0release_{table_pkg}_{tw_ver}.bytes").read_bytes()
    table_errs = C.verify(table_mf, staging / table_rel)
    if table_errs:
        raise PendingTranslationError(f"TW table verify failed: {table_errs}")

    # AST rebuild by content/hash key, handling rotated AST pack & bundle index changes.
    old_def_mf_path = tw_manifest_dir(analysis["old_ver"]) / f"0release_default_package_{analysis['old_ver']}.bytes"
    new_def_mf_path = tw_manifest_dir(tw_ver) / f"0release_default_package_{tw_ver}.bytes"
    old_def_mf_bytes = old_def_mf_path.read_bytes()
    new_def_mf_bytes = new_def_mf_path.read_bytes()
    old_def_m = old_m["default_package"]
    new_def_m = new_m["default_package"]

    old_ast_entry = next(e for e in plan["files"] if e["relative_path"].startswith(".res/default_package/BundleFiles/"))
    old_ast_rel = old_ast_entry["relative_path"]
    old_ast_name = Path(old_ast_rel).name
    old_vi_ast_path = PAYLOAD_VI / "tw_game" / old_ast_rel
    if not old_vi_ast_path.is_file():
        raise FileNotFoundError(f"Old TW VI AST pack missing: {old_vi_ast_path}")
    old_vi_def_mf_path = PAYLOAD_VI / "tw_game" / f".res/default_package/ManifestFiles/0release_default_package_{analysis['old_ver']}.bytes"
    old_vi_def_m = C.parse(old_vi_def_mf_path.read_bytes()) if old_vi_def_mf_path.is_file() else old_def_m

    old_ast_pack_path = tw_fetch_pack(analysis["old_ver"], old_ast_name, old_def_m)
    old_pi_m, _ = C.find_pack(old_def_m, old_ast_name)
    try:
        C.find_pack(new_def_m, old_ast_name)
        new_ast_name = old_ast_name
    except ValueError:
        new_by_key = {tw_bundle_key(new_def_m, ni): ni for ni in range(len(new_def_m["bundles"]))}
        pack_votes: dict[str, int] = {}
        for bi, _, _ in C.segments(old_def_m, old_pi_m):
            ni = new_by_key.get(tw_bundle_key(old_def_m, bi))
            if ni is not None:
                pname = C.name_of(new_def_m["packs"][new_def_m["bundles"][ni]["packId"]])
                pack_votes[pname] = pack_votes.get(pname, 0) + 1
        if not pack_votes:
            raise PendingTranslationError(f"Could not locate rotated TW AST pack for {old_ast_name} in {tw_ver}")
        new_ast_name = max(pack_votes, key=pack_votes.get)

    target_ast_rel = f".res/default_package/BundleFiles/{new_ast_name}"
    new_ast_pack_path = tw_fetch_pack(tw_ver, new_ast_name, new_def_m)
    new_pi_m, _ = C.find_pack(new_def_m, new_ast_name)

    vi_diff_bis = [
        bi for bi, _, _ in C.segments(old_def_m, old_pi_m)
        if (old_def_m["bundles"][bi]["size"], old_def_m["bundles"][bi]["crc"])
        != (old_vi_def_m["bundles"][bi]["size"], old_vi_def_m["bundles"][bi]["crc"])
    ]
    ast_unchanged = False
    if vi_diff_bis and new_ast_name == old_ast_name:
        old_ast_bi = vi_diff_bis[0]
        nbis = [ni for ni, _, _ in C.segments(new_def_m, new_pi_m) if tw_bundle_key(new_def_m, ni) == tw_bundle_key(old_def_m, old_ast_bi)]
        if nbis:
            ob = old_def_m["bundles"][old_ast_bi]
            nb = new_def_m["bundles"][nbis[0]]
            if (ob["size"], ob["crc"]) == (nb["size"], nb["crc"]):
                ast_unchanged = True

    ast_manifest_ranges: list[dict] | None = None
    if ast_unchanged:
        tw_copy_payload_to_staging(staging, target_ast_rel)
        for ext in ("bytes", "hash"):
            rel = f".res/default_package/ManifestFiles/0release_default_package_{tw_ver}.{ext}"
            tw_copy_payload_to_staging(staging, rel)
        rep = {"skipped": "ast_unchanged"}
    else:
        import UnityPy

        if len(vi_diff_bis) == 1:
            old_ast_bi = vi_diff_bis[0]
        else:
            changed = []
            for bi, _, _ in C.segments(old_def_m, old_pi_m):
                ob = old_def_m["bundles"][bi]
                nbis = [ni for ni, _, _ in C.segments(new_def_m, new_pi_m) if tw_bundle_key(new_def_m, ni) == tw_bundle_key(old_def_m, bi)]
                if nbis and (ob["size"], ob["crc"]) != (new_def_m["bundles"][nbis[0]]["size"], new_def_m["bundles"][nbis[0]]["crc"]):
                    changed.append((bi, nbis[0]))
            if len(changed) != 1:
                raise PendingTranslationError(
                    f"Expected exactly 1 changed AST bundle, got {len(changed)} (vi_diff={len(vi_diff_bis)}) for {old_ast_name} -> {new_ast_name}"
                )
            old_ast_bi = changed[0][0]

        nbis = [ni for ni, _, _ in C.segments(new_def_m, new_pi_m) if tw_bundle_key(new_def_m, ni) == tw_bundle_key(old_def_m, old_ast_bi)]
        if len(nbis) == 1:
            new_ast_bi = nbis[0]
        else:
            new_pack_bytes_orig = new_ast_pack_path.read_bytes()
            ast_cands = []
            for ni, off, sz in C.segments(new_def_m, new_pi_m):
                try:
                    env_n = UnityPy.load(new_pack_bytes_orig[off:off + sz])
                except Exception:
                    continue
                if any(o.type.name == "MonoBehaviour" and o.read_typetree().get("m_Name") == "ast_staticTextKeyConfig" for o in env_n.objects):
                    ast_cands.append(ni)
            if len(ast_cands) != 1:
                raise PendingTranslationError(f"Could not uniquely identify ast_staticTextKeyConfig in {new_ast_name}: {ast_cands}")
            new_ast_bi = ast_cands[0]

        old_orig_pi, _ = C.find_pack(old_def_m, old_ast_name)
        old_orig_seg = next(s for s in C.segments(old_def_m, old_orig_pi) if s[0] == old_ast_bi)
        old_orig_env = UnityPy.load(old_ast_pack_path.read_bytes()[old_orig_seg[1]:old_orig_seg[1] + old_orig_seg[2]])
        old_orig_map = {
            e["key"]: e["value"]
            for e in next(o for o in old_orig_env.objects if o.type.name == "MonoBehaviour").read_typetree().get("list", [])
        }
        new_seg = next(s for s in C.segments(new_def_m, new_pi_m) if s[0] == new_ast_bi)
        new_env = UnityPy.load(new_ast_pack_path.read_bytes()[new_seg[1]:new_seg[1] + new_seg[2]])
        new_orig_map = {
            e["key"]: e["value"]
            for e in next(o for o in new_env.objects if o.type.name == "MonoBehaviour").read_typetree().get("list", [])
        }

        old_vi_pi, _ = C.find_pack(old_vi_def_m, old_ast_name)
        old_vi_seg_meta = next(s for s in C.segments(old_vi_def_m, old_vi_pi) if s[0] == old_ast_bi)
        vi_seg = old_vi_ast_path.read_bytes()[old_vi_seg_meta[1]:old_vi_seg_meta[1] + old_vi_seg_meta[2]]

        added_keys = {k: v for k, v in new_orig_map.items() if k not in old_orig_map and TW_CJK_RE.search(v or "")}
        ast_vi_map = jp_ast_vi_map()
        extra_ast_miss = {k: v for k, v in added_keys.items() if k not in ast_vi_map}
        if extra_ast_miss:
            out_ast = tw_pack_dir(tw_ver) / f"pending_ast_{tw_ver}.json"
            out_ast.parent.mkdir(parents=True, exist_ok=True)
            out_ast.write_text(json.dumps(extra_ast_miss, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
            raise PendingTranslationError(f"Found {len(extra_ast_miss)} new untranslated TW AST keys -> {out_ast}")

        new_pack_bytes, rebuilt_def_mf, rebuilt_def_hash, rep = C.rebuild(new_def_mf_bytes, new_ast_pack_path, {new_ast_bi: vi_seg})
        tw_write_staged_file(staging, target_ast_rel, new_pack_bytes)
        ast_errs = C.verify(rebuilt_def_mf, staging / target_ast_rel)
        if ast_errs:
            raise PendingTranslationError(f"TW AST verify failed: {ast_errs}")
        tw_write_staged_file(staging, f".res/default_package/ManifestFiles/0release_default_package_{tw_ver}.bytes", rebuilt_def_mf)
        tw_write_staged_file(staging, f".res/default_package/ManifestFiles/0release_default_package_{tw_ver}.hash", rebuilt_def_hash)
        ast_manifest_ranges = tw_manifest_ranges_for_ast(new_def_m, rebuilt_def_mf, new_pi_m, new_ast_bi)

    for pkg in ("raw_base_package", "raw_streaming_package"):
        mf_bytes = (tw_manifest_dir(tw_ver) / f"0release_{pkg}_{tw_ver}.bytes").read_bytes()
        hash_bytes = (tw_manifest_dir(tw_ver) / f"0release_{pkg}_{tw_ver}.hash").read_bytes()
        tw_write_staged_file(staging, f".res/{pkg}/ManifestFiles/0release_{pkg}_{tw_ver}.bytes", mf_bytes)
        tw_write_staged_file(staging, f".res/{pkg}/ManifestFiles/0release_{pkg}_{tw_ver}.hash", hash_bytes)

    pack_renames = {old_pool_rel: pool_rel, old_table_rel: table_rel, old_ast_rel: target_ast_rel}
    source_paths = {
        pool_rel: pool_new_path,
        table_rel: table_new_path,
        target_ast_rel: new_ast_pack_path,
        f".res/raw_base_package/ManifestFiles/0release_raw_base_package_{tw_ver}.bytes": tw_manifest_dir(tw_ver) / f"0release_raw_base_package_{tw_ver}.bytes",
        f".res/raw_base_package/ManifestFiles/0release_raw_base_package_{tw_ver}.hash": tw_manifest_dir(tw_ver) / f"0release_raw_base_package_{tw_ver}.hash",
        f".res/raw_streaming_package/ManifestFiles/0release_raw_streaming_package_{tw_ver}.bytes": tw_manifest_dir(tw_ver) / f"0release_raw_streaming_package_{tw_ver}.bytes",
        f".res/raw_streaming_package/ManifestFiles/0release_raw_streaming_package_{tw_ver}.hash": tw_manifest_dir(tw_ver) / f"0release_raw_streaming_package_{tw_ver}.hash",
        f".res/default_package/ManifestFiles/0release_default_package_{tw_ver}.bytes": new_def_mf_path,
        f".res/default_package/ManifestFiles/0release_default_package_{tw_ver}.hash": tw_manifest_dir(tw_ver) / f"0release_default_package_{tw_ver}.hash",
    }

    # Copy built-in/static payload files as-is from current payload.
    for entry in plan.get("files", []):
        rel = entry["relative_path"]
        mapped = pack_renames.get(rel, rel)
        if (staging / mapped).exists():
            continue
        if "ManifestFiles" in rel:
            continue
        tw_copy_payload_to_staging(staging, rel)

    expected_plan = tw_expected_plan(
        plan,
        tw_ver,
        staging,
        pack_renames=pack_renames,
        source_paths=source_paths,
        ast_manifest_ranges=ast_manifest_ranges,
    )
    checks = tw_compare_dir(staging, expected_plan, missing_error="missing_in_staging")
    ok_count = sum(1 for c in checks if c["ok"])
    return {
        "staging_dir": str(staging),
        "ok": ok_count == len(checks),
        "ok_count": ok_count,
        "total": len(checks),
        "checks": checks,
        "ast": rep,
        "expected_plan": expected_plan,
    }


def diff_tw_manifests(tw_ver: str, dry_run: bool, new_report: dict | None = None) -> dict:
    """Backward-compatible fetch+diff+guard entry point."""
    return guard_tw_update(analyze_tw_update(tw_ver, dry_run, new_report))


# ---- JP raw auto-rebuild (CDN-only, no local game) ----
# Mirrors the TW rebuild path above (fetch -> analyze -> rebuild staging ->
# verify 11/11 -> backup/apply). JP deltas vs TW:
#   * JP manifests are NOT plan files (they live in readonly_files), so the
#     expected plan stays 11 files and post-verify reads manifests from the
#     CDN cache (jp_manifest_dir), never from the payload dir.
#   * JP plan entries carry "segments" (+ "patched_segments" for the AST
#     pack); segment CRC32 is recomputed from the staged VI bytes, never
#     copied from the original manifest.
#   * resources.assets has no "crc32" key in the JP plan: compare size +
#     SHA256 only.
#   * The pending guard is kid-keyed (extract_live_jp_kids), not
#     (table, row)-keyed; the translation map IS sanitize_translations().
JP_PACKS = ("raw_base_package", "raw_streaming_package", "default_package")
JP_AST_PATH_ID = -1792657902486032720


def jp_manifest_dir(ver: str) -> Path:
    # Keep the existing flat layout (main() already downloads JP manifests
    # here); TW uses a "manifests/" subdir, JP does not. Cosmetic only.
    return SCRATCH / "cdn" / "windows" / ver


def jp_pack_dir(ver: str) -> Path:
    return SCRATCH / "cdn" / "windows" / ver / "packs"


def fetch_jp_manifests(jp_ver: str) -> dict:
    """Fetch JP CDN manifests for jp_ver exactly; verify gunzip + .hash MD5."""
    if not re.fullmatch(r"\d+", jp_ver):
        raise ValueError(f"--pc-ver must be digits only, got {jp_ver!r}")

    plan_path = TOOLS / "jp-deployment-vi.json"
    plan = json.loads(plan_path.read_text(encoding="utf-8-sig"))
    old_ver = str(plan["resource_version"])
    packs = list(JP_PACKS)
    cache = jp_manifest_dir(jp_ver)
    cache.mkdir(parents=True, exist_ok=True)

    fetched: list[str] = []
    for pkg in packs:
        name = f"0release_{pkg}_{jp_ver}"
        mf_path = cache / f"{name}.bytes"
        hash_path = cache / f"{name}.hash"
        if not mf_path.is_file():
            download_cdn_file("windows", mf_path.name, mf_path, timeout=180)
            fetched.append(mf_path.name)
        if not hash_path.is_file():
            download_cdn_file("windows", hash_path.name, hash_path, timeout=180)
            fetched.append(hash_path.name)
        verify_manifest_hash(mf_path.read_bytes(), hash_path.read_bytes(), mf_path.name)

    return {
        "old_ver": old_ver,
        "new_ver": jp_ver,
        "packs": packs,
        "cache": str(cache),
        "fetched_now": fetched,
        "hash_verified": len(packs),
    }


def jp_fetch_pack(ver: str, pack_name: str, manifest: dict) -> Path:
    """Download a flat JP .r pack and verify exact size/CRC32 against its manifest."""
    stem = pack_name[:-2] if pack_name.endswith(".r") else pack_name
    filename = f"{stem}.r"
    dest = jp_pack_dir(ver) / filename
    if not dest.is_file():
        download_cdn_file("windows", filename, dest, timeout=180)
    try:
        pi, pk = C.find_pack(manifest, filename)
    except ValueError as exc:
        raise PendingTranslationError(f"JP pack {pack_name} ({ver}) not found in its manifest: {exc}") from exc
    data = dest.read_bytes()
    actual_crc = zlib.crc32(data) & 0xFFFFFFFF
    if len(data) != pk["size"] or actual_crc != pk["crc"]:
        raise PendingTranslationError(
            f"JP pack {pack_name} ({ver}) size/crc mismatch vs manifest: "
            f"got {len(data)}/{actual_crc}, expected {pk['size']}/{pk['crc']}"
        )
    return dest


def jp_ast_vi_map() -> dict:
    """Load the AST JP->VI key map (repo scratch first, Gemini fallback).

    Same lookup as check_ast_and_rebuild; do not "fix" the fallback path
    here, it is Hieu's live WORK location.
    """
    ast_vi_path = ROOT / "scratch/vi_build/ast_vi.json"
    if not ast_vi_path.is_file():
        ast_vi_path = Path(r"C:\Users\Shimakaze\.gemini\antigravity\brain\6277206b-4249-4355-8158-74755c1fe94b\scratch\vi_build\ast_vi.json")
    return json.loads(ast_vi_path.read_text(encoding="utf-8")) if ast_vi_path.is_file() else {}


def jp_ast_pending(old_m: dict, new_m: dict, plan: dict, jp_ver: str) -> list[dict]:
    """New untranslated AST keys if the AST bundle changed; [] if unchanged.

    The AST bundle is located by bundle key from the plan's
    patched_segments (never by hardcoded bundle index). A changed AST
    segment is UnityPy-scanned for ast_staticTextKeyConfig keys and
    compared with ast_vi.json, mirroring check_ast_and_rebuild.
    """
    ast_entry = next(e for e in plan["files"] if e["relative_path"].startswith(".res/default_package/BundleFiles/"))
    patched = ast_entry.get("patched_segments") or []
    if not patched:
        raise PendingTranslationError("JP AST entry has no patched_segments; cannot locate the AST bundle.")
    old_ast_bi = patched[0]["bundle_index"]
    old_def_m = old_m["default_package"]
    new_def_m = new_m["default_package"]
    key = tw_bundle_key(old_def_m, old_ast_bi)
    new_bis = [i for i, b in enumerate(new_def_m["bundles"]) if tw_bundle_key(new_def_m, i) == key]
    if not new_bis:
        raise PendingTranslationError("JP AST bundle vanished in the new manifest; manual rebuild required.")
    new_ast_bi = new_bis[0]
    ob = old_def_m["bundles"][old_ast_bi]
    nb = new_def_m["bundles"][new_ast_bi]
    if (ob["size"], ob["crc"]) == (nb["size"], nb["crc"]):
        return []

    import UnityPy

    ast_name = Path(ast_entry["relative_path"]).name
    new_ast_pack = jp_fetch_pack(jp_ver, ast_name, new_def_m)
    new_pi, _ = C.find_pack(new_def_m, ast_name)
    seg = next(s for s in C.segments(new_def_m, new_pi) if s[0] == new_ast_bi)
    seg_bytes = new_ast_pack.read_bytes()[seg[1] : seg[1] + seg[2]]
    env = UnityPy.load(seg_bytes)
    ast_obj = next((o for o in env.objects if o.path_id == JP_AST_PATH_ID), None)
    if ast_obj is None:
        raise PendingTranslationError("JP AST bundle changed but holds no ast_staticTextKeyConfig; manual rebuild required.")
    cur_map = {e["key"]: e["value"] for e in ast_obj.read_typetree().get("list", [])}
    ast_vi = jp_ast_vi_map()
    missing = {k: v for k, v in cur_map.items() if k not in ast_vi and TW_CJK_RE.search(v or "")}
    if not missing:
        return []
    out = SCRATCH / "pc" / jp_ver / "new_ast_strings.json"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(missing, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return [{"table": "ast", "row_id": k, "old_source": "", "new_source": v} for k, v in sorted(missing.items())]


def analyze_jp_raw_update(jp_ver: str, dry_run: bool, new_report: dict | None = None) -> dict:
    """Analyze JP CDN manifests against jp-deployment-vi.json without raising the final guard.

    Mirrors analyze_tw_update. The returned dict keeps private ``_`` keys
    for the later auto-rebuild steps. JP always builds the translation map
    (it IS the pending guard); there is no include_translation_map flag.
    """
    plan_path = TOOLS / "jp-deployment-vi.json"
    plan = json.loads(plan_path.read_text(encoding="utf-8-sig"))
    old_ver = str(plan["resource_version"])
    new_report = new_report or fetch_jp_manifests(jp_ver)
    packs = list(new_report["packs"])
    old_report = fetch_jp_manifests(old_ver)
    if old_report["packs"] != packs:
        raise PendingTranslationError(
            f"JP manifest pack set changed: old={old_report['packs']}, new={packs}. Manual rebuild required."
        )

    def load(pkg: str, ver: str) -> dict:
        return C.parse((jp_manifest_dir(ver) / f"0release_{pkg}_{ver}.bytes").read_bytes())

    old_m = {pkg: load(pkg, old_ver) for pkg in packs}
    new_m = {pkg: load(pkg, jp_ver) for pkg in packs}
    old_names = {C.name_of(p): p for m in old_m.values() for p in m["packs"]}
    new_names = {C.name_of(p): p for m in new_m.values() for p in m["packs"]}
    packs_added = sorted(set(new_names) - set(old_names))
    packs_removed = sorted(set(old_names) - set(new_names))

    file_status: list[dict] = []
    raw_pack_pairs: list[tuple[str, str, str, str]] = []  # (pkg, old_name, new_name, rel)
    for entry in plan["files"]:
        rel = entry["relative_path"]
        if "ManifestFiles" in rel:
            file_status.append({"relative_path": rel, "status": "MANIFEST"})
            continue
        om = tw_manifest_for_rel(old_m, rel)
        nm = tw_manifest_for_rel(new_m, rel)
        base = Path(rel).name
        new_pack_indices = [i for i, p in enumerate(nm["packs"]) if C.name_of(p) == base]
        if new_pack_indices:
            new_pi = new_pack_indices[0]
            old_pi = tw_old_pack_for_new(om, nm, new_pi, label="JP")
            op, np = om["packs"][old_pi], nm["packs"][new_pi]
            status = "UNCHANGED" if (op["size"], op["crc"]) == (np["size"], np["crc"]) else "CHANGED"
            file_status.append({
                "relative_path": rel,
                "status": status,
                "old_name": C.name_of(op),
                "new_name": C.name_of(np),
            })
            if rel.startswith((".res/raw_base_package/", ".res/raw_streaming_package/")):
                pkg = "raw_base_package" if "raw_base_package" in rel else "raw_streaming_package"
                raw_pack_pairs.append((pkg, C.name_of(op), C.name_of(np), rel))
            continue

        # Basename not in the new manifest: try bundle-key matching, then
        # fall back to verifying the shipped VI payload against the plan
        # (built-in/static files are not tracked by the resource manifest).
        # resources.assets has no "crc32" key: compare size + SHA256 only.
        if "crc32" in entry:
            size, crc = int(entry["size"]), int(entry["crc32"])
            old_bis = [i for i, b in enumerate(om["bundles"]) if b["size"] == size and b["crc"] == crc]
            if old_bis:
                key = tw_bundle_key(om, old_bis[0])
                new_bis = [i for i, b in enumerate(nm["bundles"]) if tw_bundle_key(nm, i) == key]
                if not new_bis and rel.startswith((".res/raw_base_package/", ".res/raw_streaming_package/")):
                    seg_idx = entry.get("segments", [{}])[0].get("bundle_index", old_bis[0])
                    if 0 <= int(seg_idx) < len(nm["bundles"]):
                        new_bis = [int(seg_idx)]
                if not new_bis:
                    file_status.append({"relative_path": rel, "status": "REMOVED"})
                    continue
                nb = nm["bundles"][new_bis[0]]
                status = "UNCHANGED" if nb["size"] == size and nb["crc"] == crc else "CHANGED"
                file_status.append({
                    "relative_path": rel,
                    "status": status,
                    "old_bundle": old_bis[0],
                    "new_bundle": new_bis[0],
                })
                if rel.startswith((".res/raw_base_package/", ".res/raw_streaming_package/")):
                    pkg = "raw_base_package" if "raw_base_package" in rel else "raw_streaming_package"
                    new_name = C.name_of(nm["packs"][nb["packId"]])
                    raw_pack_pairs.append((pkg, base, new_name, rel))
                continue
        local = PAYLOAD_VI / "jp_game" / rel
        if not local.is_file():
            raise PendingTranslationError(f"JP built-in payload file missing: {local}")
        data = local.read_bytes()
        crc_ok = True
        if "crc32" in entry:
            crc_ok = (zlib.crc32(data) & 0xFFFFFFFF) == int(entry["crc32"])
        if len(data) != int(entry["size"]) or not crc_ok or sha256_bytes(data) != str(entry.get("target_sha256", "")):
            raise PendingTranslationError(f"JP built-in payload file changed vs deployment plan: {rel}")
        file_status.append({"relative_path": rel, "status": "BUILTIN_OK"})

    pool_old = pool_new = table_old = table_new = None
    for pkg, old_name, new_name, rel in raw_pack_pairs:
        old_path = jp_fetch_pack(old_ver, old_name, old_m[pkg])
        new_path = jp_fetch_pack(jp_ver, new_name, new_m[pkg])
        try:
            si = read_table_index(V.decode_mmap(new_path.read_bytes()))
            has_jp = "jp" in si[1]
        except Exception:
            has_jp = False
        if has_jp:
            table_old, table_new = old_path, new_path
        else:
            pool_old, pool_new = old_path, new_path
    if not (pool_old and pool_new and table_old and table_new):
        raise PendingTranslationError(
            "Could not locate JP pool/table packs from manifest content; refusing to guess pack names."
        )

    old_kids = extract_live_jp_kids(read_source_bytes(pool_old), read_source_bytes(table_old))
    new_kids = extract_live_jp_kids(read_source_bytes(pool_new), read_source_bytes(table_new))
    # Pass the target version explicitly as the upper bound: sanitize_translations
    # loads base + EVERY new_* delta with version <= jp_ver, so strings
    # translated in older deltas stay translated (they are not dropped).
    trans_map = sanitize_translations(new_ver=jp_ver)
    new_kid_ids = sorted(set(new_kids) - set(old_kids))
    changed_kid_ids = sorted(k for k in set(new_kids) & set(old_kids) if old_kids[k] != new_kids[k])
    pending: list[dict] = []
    for kid in new_kid_ids + changed_kid_ids:
        src = new_kids[kid]
        if TW_CJK_RE.search(src) and src not in trans_map:
            pending.append({"kid": kid, "old_source": old_kids.get(kid, ""), "new_source": src})

    pending.extend(jp_ast_pending(old_m, new_m, plan, jp_ver))

    structural = [
        f for f in file_status
        if f["status"] not in ("UNCHANGED", "MANIFEST", "BUILTIN_OK")
    ]
    report = {
        "old_ver": old_ver,
        "new_ver": jp_ver,
        "packs_added": packs_added,
        "packs_removed": packs_removed,
        "file_status": file_status,
        "jp_kids_old": len(old_kids),
        "jp_kids_new": len(new_kids),
        "pending_strings": len(pending),
        "dry_run": dry_run,
        "pending": pending,
        "structural_changes": structural,
        "_trans_map": trans_map,
        "_old_kids": old_kids,
        "_new_kids": new_kids,
        "_packs": packs,
        "_old_manifests": old_m,
        "_new_manifests": new_m,
        "_pool_old": str(pool_old) if pool_old else None,
        "_pool_new": str(pool_new) if pool_new else None,
        "_table_old": str(table_old) if table_old else None,
        "_table_new": str(table_new) if table_new else None,
        "_raw_pack_pairs": raw_pack_pairs,
    }
    return report


def jp_public_report(report: dict) -> dict:
    """Strip private analysis keys before putting a report into CLI summary."""
    return {
        k: v for k, v in report.items()
        if not k.startswith("_") and k not in ("pending", "structural_changes")
    }


def jp_raise_if_pending(report: dict) -> None:
    pending = report.get("pending", [])
    if not pending:
        return
    jp_ver = str(report["new_ver"])
    export = jp_pack_dir(jp_ver) / f"pending_translation_{jp_ver}.json"
    export.parent.mkdir(parents=True, exist_ok=True)
    export.write_text(json.dumps(pending, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    report["pending_export"] = str(export)
    raise PendingTranslationError(
        f"Found {len(pending)} new/changed untranslated JP strings in {jp_ver}; exported to {export}. "
        "No auto-translation performed."
    )


def jp_staging_dir(ver: str) -> Path:
    return SCRATCH / "jp_rebuild" / ver / "staging"


def jp_payload_files(plan: dict) -> list[Path]:
    root = PAYLOAD_VI / "jp_game"
    return [root / e["relative_path"] for e in plan.get("files", [])]


def jp_copy_payload_to_staging(staging: Path, rel: str) -> Path:
    src = PAYLOAD_VI / "jp_game" / rel
    if not src.is_file():
        raise FileNotFoundError(f"JP payload file missing: {src}")
    return tw_write_staged_file(staging, rel, src.read_bytes())


def jp_backup_payload(plan: dict, jp_ver: str) -> dict:
    backup_root = SCRATCH / f"jp_{jp_ver}_backup_before_apply"
    latest = backup_root / "latest"
    previous = backup_root / "previous"
    if previous.exists():
        shutil.rmtree(previous)
    if latest.exists():
        latest.replace(previous)
    latest.mkdir(parents=True, exist_ok=True)
    copied = []
    for src in jp_payload_files(plan):
        if not src.is_file():
            continue
        rel = src.relative_to(PAYLOAD_VI / "jp_game")
        dst = latest / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dst)
        copied.append(str(rel))
    plan_backup = latest / "jp-deployment-vi.json"
    plan_backup.write_text((TOOLS / "jp-deployment-vi.json").read_text(encoding="utf-8"), encoding="utf-8", newline="\n")
    return {"backup_dir": str(latest), "previous_dir": str(previous) if previous.exists() else None, "files": len(copied)}


def jp_compare_dir(root: Path, plan: dict, missing_error: str = "missing_file") -> list[dict]:
    """Per plan entry: size + SHA256, plus CRC32 only when the entry has one.

    resources.assets has no "crc32" key in the JP plan (tw_compare_dir
    would raise KeyError on it); do not invent one.
    """
    checks = []
    for entry in plan.get("files", []):
        rel = entry["relative_path"]
        p = root / rel
        if not p.is_file():
            checks.append({"relative_path": rel, "ok": False, "error": missing_error})
            continue
        data = p.read_bytes()
        actual = {"size": len(data), "sha256": sha256_bytes(data)}
        exp = {"size": int(entry["size"]), "sha256": str(entry["target_sha256"])}
        if "crc32" in entry:
            actual["crc32"] = zlib.crc32(data) & 0xFFFFFFFF
            exp["crc32"] = int(entry["crc32"])
        ok = actual == exp
        item = {"relative_path": rel, "ok": ok, "actual": actual, "expected": exp}
        if not ok:
            item["error"] = "mismatch"
        checks.append(item)
    return checks


def jp_plan_segments(manifest: dict, rel: str, staged_data: bytes) -> list[dict] | None:
    """Segments for a plan entry: bundle layout from the manifest, CRC32 from staged bytes.

    Returns None when rel is not tracked by the manifest (leave the plan
    segments unchanged). Never copy the original manifest's CRC32: the
    staged file is the VI pack, whose CRC32 differs from the original.
    """
    try:
        segs, _pk = get_manifest_segs(manifest, rel)
    except ValueError:
        return None
    return [
        {
            "bundle_index": s["bundle_index"],
            "offset": s["offset"],
            "size": s["size"],
            "crc32": zlib.crc32(staged_data[s["offset"] : s["offset"] + s["size"]]) & 0xFFFFFFFF,
        }
        for s in segs
    ]


def jp_expected_plan(
    old_plan: dict,
    jp_ver: str,
    staging: Path,
    new_m: dict,
    ast_rep: dict,
    pack_renames: dict[str, str] | None = None,
    source_paths: dict[str, Path] | None = None,
) -> dict:
    """Build expected deployment plan for JP staging verification/promotion."""
    plan = json.loads(json.dumps(old_plan, ensure_ascii=False))
    plan["resource_version"] = str(jp_ver)
    plan["status"] = "ready"
    old_ver = str(old_plan.get("resource_version", ""))
    if old_ver and old_ver in str(plan.get("backup_dir", "")):
        plan["backup_dir"] = str(plan["backup_dir"]).replace(old_ver, str(jp_ver))
    ver_re = re.compile(rf"(?<=_){re.escape(old_ver)}(?=\.(?:bytes|hash)$)")
    renames = pack_renames or {}
    srcs = source_paths or {}
    ast_rel_raw = next(
        (e["relative_path"] for e in plan.get("files", []) if e["relative_path"].startswith(".res/default_package/BundleFiles/")),
        None,
    )
    ast_rel = renames.get(ast_rel_raw, ast_rel_raw) if ast_rel_raw else None
    # Rebuilt default manifest (AST-changed case) lives in staging; the
    # original new manifest is used for every other entry.
    ast_manifest = None
    if ast_rep.get("changed"):
        rebuilt_mf_path = staging / f".res/default_package/ManifestFiles/0release_default_package_{jp_ver}.bytes"
        if rebuilt_mf_path.is_file():
            ast_manifest = C.parse(rebuilt_mf_path.read_bytes())
    new_files = []
    for entry in plan.get("files", []):
        orig_rel = entry["relative_path"]
        rel = renames.get(orig_rel, ver_re.sub(str(jp_ver), orig_rel))
        src = staging / rel
        if not src.is_file():
            src_old = staging / orig_rel
            if src_old.is_file():
                rel = orig_rel
                src = src_old
            else:
                raise FileNotFoundError(f"Staging missing expected file for plan: {rel}")
        data = src.read_bytes()
        entry["relative_path"] = rel
        entry["size"] = len(data)
        if "crc32" in entry:
            entry["crc32"] = zlib.crc32(data) & 0xFFFFFFFF
        if rel in srcs and srcs[rel].is_file():
            entry["source_sha256"] = sha256_file(srcs[rel])
        entry["target_sha256"] = sha256_bytes(data)
        if "manifest" in entry and old_ver in entry["manifest"]:
            entry["manifest"] = entry["manifest"].replace(old_ver, jp_ver)
        if "segments" in entry:
            manifest = ast_manifest if (rel == ast_rel and ast_manifest is not None) else tw_manifest_for_rel(new_m, rel)
            segs = jp_plan_segments(manifest, rel, data)
            if segs is not None:
                entry["segments"] = segs
            if "patched_segments" in entry and entry.get("segments"):
                if ast_rep.get("changed") and ast_rep.get("new_bi") is not None:
                    target_bi = ast_rep["new_bi"]
                elif entry["patched_segments"]:
                    target_bi = entry["patched_segments"][0]["bundle_index"]
                else:
                    target_bi = None
                if target_bi is not None:
                    seg = next((s for s in entry["segments"] if s["bundle_index"] == target_bi), None)
                    if seg is None:
                        raise PendingTranslationError(f"JP AST expected plan has no segment for bundle {target_bi}")
                    entry["patched_segments"] = [seg]
        new_files.append(entry)
    plan["files"] = new_files
    # readonly_files are left untouched: with no local game they cannot be
    # re-hashed (ApplicationFootPrint / BuildinCatalog are local-only).
    # The normal local-game update_pc_deployment refreshes them later.
    return plan


def rebuild_jp_raw_payload(jp_ver: str, analysis: dict, plan: dict) -> dict:
    """Rebuild JP VI payload into staging and compare against jp-deployment-vi.json."""
    jp_raise_if_pending(analysis)
    # Built-ins (StreamingAssets / resources.assets) only change on CLIENT
    # updates, never on resource updates. A CHANGED built-in here means the
    # client changed: refuse to ship the stale copy, handle it manually.
    for f in analysis.get("file_status", []):
        if f["status"] == "CHANGED" and (f["relative_path"].startswith("StreamingAssets/") or f["relative_path"] == "resources.assets"):
            raise PendingTranslationError(
                f"JP built-in payload file changed in {jp_ver}: {f['relative_path']}. "
                "Built-ins only change on client updates; manual rebuild required."
            )
    trans_map = analysis.get("_trans_map") or {}
    if not trans_map:
        raise PendingTranslationError("JP rebuild requested without translation map")

    staging = jp_staging_dir(jp_ver)
    if staging.exists():
        shutil.rmtree(staging)
    staging.mkdir(parents=True, exist_ok=True)

    old_m = analysis["_old_manifests"]
    new_m = analysis["_new_manifests"]
    pool_new_path = Path(analysis["_pool_new"])
    table_new_path = Path(analysis["_table_new"])

    def _pkg_for_pack(pack_path: Path) -> str:
        # pkg from manifest content, never path-inferred (the table pack
        # path contains no "raw_streaming_package" substring).
        name = pack_path.name
        for pkg, m in new_m.items():
            try:
                C.find_pack(m, name)
                return pkg
            except ValueError:
                continue
        raise PendingTranslationError(f"Cannot locate manifest package for JP pack: {name}")

    pool_pkg = _pkg_for_pack(pool_new_path)
    table_pkg = _pkg_for_pack(table_new_path)

    try:
        pool_bytes, kid_map, _vi_to_new = build_jp_pool_bytes(
            read_source_bytes(pool_new_path), trans_map, analysis["_new_kids"]
        )
    except AssertionError as exc:
        raise PendingTranslationError(f"JP pool rebuild failed (layout changed?): {exc}") from exc
    old_pool_rel = next(e["relative_path"] for e in plan["files"] if e["relative_path"].startswith(".res/raw_base_package/BundleFiles/"))
    pool_rel = f".res/{pool_pkg}/BundleFiles/{pool_new_path.name}"
    tw_write_staged_file(staging, pool_rel, pool_bytes)
    pool_mf = (jp_manifest_dir(jp_ver) / f"0release_{pool_pkg}_{jp_ver}.bytes").read_bytes()
    pool_errs = C.verify(pool_mf, staging / pool_rel)
    if pool_errs:
        raise PendingTranslationError(f"JP pool verify failed: {pool_errs}")

    try:
        table_bytes, _rank, _swapped = build_jp_table_bytes(read_source_bytes(table_new_path), kid_map)
    except AssertionError as exc:
        raise PendingTranslationError(f"JP table rebuild failed (layout changed?): {exc}") from exc
    old_table_rel = next(e["relative_path"] for e in plan["files"] if e["relative_path"].startswith(".res/raw_streaming_package/BundleFiles/"))
    table_rel = f".res/{table_pkg}/BundleFiles/{table_new_path.name}"
    tw_write_staged_file(staging, table_rel, table_bytes)
    table_mf = (jp_manifest_dir(jp_ver) / f"0release_{table_pkg}_{jp_ver}.bytes").read_bytes()
    table_errs = C.verify(table_mf, staging / table_rel)
    if table_errs:
        raise PendingTranslationError(f"JP table verify failed: {table_errs}")

    # AST rebuild by content/hash key, no hardcoded bundle index/name.
    old_def_mf_path = jp_manifest_dir(analysis["old_ver"]) / f"0release_default_package_{analysis['old_ver']}.bytes"
    new_def_mf_path = jp_manifest_dir(jp_ver) / f"0release_default_package_{jp_ver}.bytes"
    old_def_mf_bytes = old_def_mf_path.read_bytes()
    new_def_mf_bytes = new_def_mf_path.read_bytes()
    old_def_m = old_m["default_package"]
    new_def_m = new_m["default_package"]

    old_ast_entry = next(e for e in plan["files"] if e["relative_path"].startswith(".res/default_package/BundleFiles/"))
    old_ast_name = Path(old_ast_entry["relative_path"]).name
    old_vi_ast_path = PAYLOAD_VI / "jp_game" / old_ast_entry["relative_path"]
    if not old_vi_ast_path.is_file():
        raise FileNotFoundError(f"Old JP VI AST pack missing: {old_vi_ast_path}")

    old_ast_pack_path = jp_fetch_pack(analysis["old_ver"], old_ast_name, old_def_m)
    target_ast_rel = old_ast_entry["relative_path"]
    new_ast_name = Path(target_ast_rel).name
    new_ast_pack_path = jp_fetch_pack(jp_ver, new_ast_name, new_def_m)

    changed = []
    old_pi_m, _ = C.find_pack(old_def_m, old_ast_name)
    new_pi_m, _ = C.find_pack(new_def_m, new_ast_name)
    for bi, _, _ in C.segments(old_def_m, old_pi_m):
        ob = old_def_m["bundles"][bi]
        nbis = [ni for ni, _, _ in C.segments(new_def_m, new_pi_m) if tw_bundle_key(new_def_m, ni) == tw_bundle_key(old_def_m, bi)]
        if not nbis:
            continue
        nb = new_def_m["bundles"][nbis[0]]
        if (ob["size"], ob["crc"]) != (nb["size"], nb["crc"]):
            changed.append((bi, nbis[0]))

    if not changed:
        # Same-version or unchanged AST: keep current VI payload file.
        jp_copy_payload_to_staging(staging, target_ast_rel)
        ast_rep = {"skipped": "ast_unchanged"}
    else:
        if len(changed) != 1:
            raise PendingTranslationError(
                f"Expected exactly 1 changed AST bundle by hash key, got {len(changed)} for {old_ast_name} -> {new_ast_name}"
            )
        old_ast_bi, new_ast_bi = changed[0]
        old_pi, _ = C.find_pack(C.parse(old_def_mf_bytes), old_ast_name)
        old_seg = next(s for s in C.segments(C.parse(old_def_mf_bytes), old_pi) if s[0] == old_ast_bi)
        vi_seg = old_vi_ast_path.read_bytes()[old_seg[1] : old_seg[1] + old_seg[2]]

        new_pack_bytes, rebuilt_def_mf, rebuilt_def_hash, rep = C.rebuild(new_def_mf_bytes, new_ast_pack_path, {new_ast_bi: vi_seg})
        tw_write_staged_file(staging, target_ast_rel, new_pack_bytes)
        ast_errs = C.verify(rebuilt_def_mf, staging / target_ast_rel)
        if ast_errs:
            raise PendingTranslationError(f"JP AST verify failed: {ast_errs}")
        tw_write_staged_file(staging, f".res/default_package/ManifestFiles/0release_default_package_{jp_ver}.bytes", rebuilt_def_mf)
        tw_write_staged_file(staging, f".res/default_package/ManifestFiles/0release_default_package_{jp_ver}.hash", rebuilt_def_hash)
        ast_rep = {"changed": True, "old_bi": old_ast_bi, "new_bi": new_ast_bi, "rebuild": rep}

    pack_renames = {old_pool_rel: pool_rel, old_table_rel: table_rel}
    source_paths = {pool_rel: pool_new_path, table_rel: table_new_path}
    if ast_rep.get("changed"):
        source_paths[target_ast_rel] = new_ast_pack_path

    # Copy built-in/static payload files as-is from current payload.
    # (Manifests are NOT plan files for JP, so nothing is staged here
    # except the rebuilt default manifest above, used by post-verify.)
    for entry in plan.get("files", []):
        rel = entry["relative_path"]
        mapped = pack_renames.get(rel, rel)
        if (staging / mapped).exists():
            continue
        if "ManifestFiles" in rel:
            continue
        jp_copy_payload_to_staging(staging, rel)

    expected_plan = jp_expected_plan(
        plan,
        jp_ver,
        staging,
        new_m,
        ast_rep,
        pack_renames=pack_renames,
        source_paths=source_paths,
    )
    if str(analysis.get("old_ver")) == str(jp_ver):
        # Same-version rebuild must reproduce the shipped payload
        # byte-for-byte. The expected-plan compare below is tautological
        # (expected_plan is derived from staging, so it always passes);
        # compare against the OLD plan here so a dropped/changed string is
        # caught instead of promoted. (3299062 once lost 2,118 pool strings
        # to an incomplete trans_map and the tautological check passed it.)
        old_checks = jp_compare_dir(staging, plan, missing_error="missing_in_staging")
        bad_old = [c for c in old_checks if not c["ok"]]
        if bad_old:
            raise PendingTranslationError(
                f"JP same-version rebuild for {jp_ver} does not reproduce shipped payload: {bad_old[:3]}"
            )
    checks = jp_compare_dir(staging, expected_plan, missing_error="missing_in_staging")
    ok_count = sum(1 for c in checks if c["ok"])
    return {
        "staging_dir": str(staging),
        "ok": ok_count == len(checks),
        "ok_count": ok_count,
        "total": len(checks),
        "checks": checks,
        "ast": ast_rep,
        "expected_plan": expected_plan,
    }


def jp_promote_staging(rebuild_report: dict, jp_ver: str) -> dict:
    ok_count = rebuild_report.get("ok_count", 0)
    total = rebuild_report.get("total", 0)
    if not rebuild_report.get("ok"):
        raise PendingTranslationError(f"Refusing to promote JP staging: rebuild verification not {ok_count}/{total} OK")
    plan = rebuild_report["expected_plan"]
    staging = Path(rebuild_report["staging_dir"])
    plan_path = TOOLS / "jp-deployment-vi.json"
    old_plan = json.loads(plan_path.read_text(encoding="utf-8-sig")) if plan_path.is_file() else plan
    backup = jp_backup_payload(old_plan, jp_ver)

    changed = []
    for entry in plan["files"]:
        rel = entry["relative_path"]
        src = staging / rel
        dst = PAYLOAD_VI / "jp_game" / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        data = src.read_bytes()
        before = dst.read_bytes() if dst.is_file() else None
        if before != data:
            dst.write_bytes(data)
            changed.append(rel)

    new_rels = {e["relative_path"] for e in plan["files"]}
    for old_e in old_plan.get("files", []):
        old_rel = old_e["relative_path"]
        if old_rel not in new_rels and "/BundleFiles/" in old_rel:
            stale = PAYLOAD_VI / "jp_game" / old_rel
            if stale.is_file():
                stale.unlink()

    plan_txt = json.dumps(plan, ensure_ascii=False, indent=2) + "\n"
    before_plan = plan_path.read_text(encoding="utf-8") if plan_path.is_file() else None
    plan_changed = before_plan != plan_txt
    if plan_changed:
        plan_path.write_text(plan_txt, encoding="utf-8", newline="\n")

    payload_checks = jp_compare_dir(PAYLOAD_VI / "jp_game", plan, missing_error="missing_in_payload")
    ok = all(c["ok"] for c in payload_checks)
    if not ok:
        bad = [c for c in payload_checks if not c["ok"]]
        raise PendingTranslationError(f"JP payload post-verify failed: {bad[:3]}")

    # C.verify for rebuilt packs. JP manifests are NOT in the payload dir:
    # pool/table verify against the CDN cache, AST against the rebuilt
    # manifest in staging (changed case) or the CDN cache (unchanged case).
    for pkg in ("raw_base_package", "raw_streaming_package"):
        mf = (jp_manifest_dir(jp_ver) / f"0release_{pkg}_{jp_ver}.bytes").read_bytes()
        pack_rel = next(e["relative_path"] for e in plan["files"] if e["relative_path"].startswith(f".res/{pkg}/BundleFiles/"))
        errs = C.verify(mf, PAYLOAD_VI / "jp_game" / pack_rel)
        if errs:
            raise PendingTranslationError(f"JP post-verify C.verify failed for {pack_rel}: {errs}")

    ast_rel = next(e["relative_path"] for e in plan["files"] if e["relative_path"].startswith(".res/default_package/BundleFiles/"))
    ast_rep = rebuild_report.get("ast") or {}
    if ast_rep.get("changed"):
        # Rebuilt pack: verify against the rebuilt manifest from staging.
        def_mf = (staging / f".res/default_package/ManifestFiles/0release_default_package_{jp_ver}.bytes").read_bytes()
        ast_errs = C.verify(def_mf, PAYLOAD_VI / "jp_game" / ast_rel)
        if ast_errs:
            raise PendingTranslationError(f"JP post-verify C.verify failed for {ast_rel}: {ast_errs}")
    # AST unchanged: the pack is copied as-is from the current payload and
    # already verified by jp_compare_dir (size/crc32/SHA256 vs the plan).
    # No manifest on disk matches the VI AST pack (C.rebuild does not
    # CRC-patch; it writes a new manifest, and JP payloads carry no
    # manifests), so there is nothing meaningful to C.verify here.

    return {
        "backup": backup,
        "changed_files": changed,
        "plan_changed": plan_changed,
        "payload_ok": ok,
        "payload_checks": payload_checks,
    }


def load_pc_manifests(pc_data: Path, ver: str) -> dict[str, dict]:
    manifests = {}
    for pkg in ("raw_base_package", "raw_streaming_package", "default_package"):
        mp = pc_data / f".res/{pkg}/ManifestFiles/0release_{pkg}_{ver}.bytes"
        if not mp.is_file():
            latest_ver = detect_latest_manifest_ver(pc_data / f".res/{pkg}/ManifestFiles", pkg)
            if latest_ver:
                mp = pc_data / f".res/{pkg}/ManifestFiles/0release_{pkg}_{latest_ver}.bytes"
        if not mp.is_file():
            raise FileNotFoundError(f"Missing PC manifest: {mp}")
        manifests[pkg] = C.parse(mp)
        cache_dir = SCRATCH / "pc" / ver
        cache_dir.mkdir(parents=True, exist_ok=True)
        shutil.copy2(mp, cache_dir / mp.name)
    st_pat = list((pc_data / "StreamingAssets/.res/static_package").glob("0release_static_package_*.bytes"))
    if st_pat:
        manifests["static_package"] = C.parse(st_pat[0])
    return manifests


def get_manifest_segs(m: dict, rel: str) -> tuple[list[dict], dict]:
    pi, pk = C.find_pack(m, rel)
    segs = [
        {"bundle_index": bi, "offset": off, "size": sz, "crc32": m["bundles"][bi]["crc"]}
        for bi, off, sz in C.segments(m, pi)
    ]
    return segs, pk


def find_changed_default_packs(pc_data: Path, new_m: dict, new_ver: str, old_ver: str) -> list[Path]:
    """Identify newly updated .r packs in .res/default_package/BundleFiles fast."""
    bf_dir = pc_data / ".res/default_package/BundleFiles"
    old_cache = SCRATCH / "pc" / old_ver / f"0release_default_package_{old_ver}.bytes"
    if old_cache.is_file() and old_ver != new_ver:
        old_m = C.parse(old_cache)
        old_sigs = {(p["size"], p["crc"]) for p in old_m["packs"]}
        changed = []
        # Fast map by (size, crc) vs files on disk matching new_m packs not in old_sigs
        needed_sizes = {pk["size"] for pk in new_m["packs"] if (pk["size"], pk["crc"]) not in old_sigs}
        for p in sorted(bf_dir.glob("*.r")):
            if p.stat().st_size in needed_sizes:
                data = p.read_bytes()
                if (len(data), zlib.crc32(data) & 0xFFFFFFFF) not in old_sigs:
                    changed.append(p)
        return changed

    # Fallback: use newest manifest mtime minus 1 hour window
    m_path = pc_data / f".res/default_package/ManifestFiles/0release_default_package_{new_ver}.bytes"
    cutoff = m_path.stat().st_mtime - 3600
    cands = sorted([p for p in bf_dir.glob("*.r") if p.stat().st_mtime >= cutoff], key=lambda x: x.name)
    if not cands:
        cands = sorted(bf_dir.glob("*.r"), key=lambda x: x.stat().st_mtime, reverse=True)[:80]
    return cands


def update_pc_deblur(
    pc_data: Path,
    new_m: dict,
    new_ver: str,
    old_ver: str,
    dry_run: bool,
) -> dict:
    """Verify kept Deblur packs and rebuild any replaced packs via nofog.py."""
    plan_path = TOOLS / "jp-deblur-deployment.json"
    plan = json.loads(plan_path.read_text(encoding="utf-8-sig"))
    deblur_dir = PAYLOAD_VI / "jp_deblur"
    kept, missing = [], []

    for item in plan["files"]:
        rp = item["relative_path"]
        in_m = False
        try:
            C.find_pack(new_m, rp)
            in_m = True
        except ValueError:
            in_m = False
        is_builtin = rp.startswith("StreamingAssets/") and (pc_data / rp).is_file()
        if in_m or is_builtin:
            kept.append(item)
        else:
            missing.append(item)

    if not missing:
        if plan.get("resource_version") != new_ver and not dry_run:
            plan["resource_version"] = new_ver
            plan_path.write_text(json.dumps(plan, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
        return {"changed": False, "kept": len(kept), "rebuilt": []}

    cands = find_changed_default_packs(pc_data, new_m, new_ver, old_ver)
    print(f"[Deblur] {len(missing)} replaced pack(s); scanning {len(cands)} updated bundles...")
    if dry_run:
        return {"changed": True, "kept": len(kept), "missing": [x["relative_path"] for x in missing], "scan_count": len(cands)}

    if not DEBLUR_KEY_HEX:
        raise RuntimeError("Missing DEBLUR_KEY; configure base64 DEBLUR_KEY in repo-root .env")
    nofog.setup(DEBLUR_KEY_HEX)
    work_out = SCRATCH / "pc" / new_ver / "deblur_out"
    if work_out.exists():
        shutil.rmtree(work_out)
    work_out.mkdir(parents=True, exist_ok=True)

    rebuilt = []
    for src in cands:
        rel = f".res/default_package/BundleFiles/{src.name}"
        try:
            pi, _ = C.find_pack(new_m, rel)
        except ValueError:
            continue
        ok = nofog.process_file(src, work_out)
        if not ok:
            raise RuntimeError(f"Deblur slot overflow or failure on {rel}")
        dst = work_out / src.name
        src_sha = sha256_file(src)
        dst_sha = sha256_file(dst)
        if dst_sha == src_sha:
            continue
        dst_b = dst.read_bytes()
        for bi, off, sz in C.segments(new_m, pi):
            if (zlib.crc32(dst_b[off : off + sz]) & 0xFFFFFFFF) != new_m["bundles"][bi]["crc"]:
                raise RuntimeError(f"Segment CRC mismatch after nofog on {rel} bi={bi}")
        rebuilt.append({
            "relative_path": rel,
            "kind": "bundle_container",
            "size": len(dst_b),
            "crc32": zlib.crc32(dst_b) & 0xFFFFFFFF,
            "source_sha256": src_sha,
            "target_sha256": dst_sha,
        })
        pay_dst = deblur_dir / rel
        pay_dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(dst, pay_dst)

    for old_item in missing:
        old_p = deblur_dir / old_item["relative_path"]
        if old_p.is_file():
            old_p.unlink()

    kept_by_rel = {f["relative_path"]: f for f in kept}
    for r in rebuilt:
        kept_by_rel[r["relative_path"]] = r
    plan["resource_version"] = new_ver
    plan["files"] = list(kept_by_rel.values())
    plan_path.write_text(json.dumps(plan, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    return {"changed": True, "kept": len(kept), "rebuilt": [r["relative_path"] for r in rebuilt]}


def find_new_ast_bundle(pc_data: Path, new_m: dict, new_ver: str, old_ver: str) -> tuple[str, int, int, int]:
    """Locate `.res/default_package/BundleFiles/*.r` containing ast_staticTextKeyConfig."""
    import UnityPy

    cands = find_changed_default_packs(pc_data, new_m, new_ver, old_ver)
    for p in cands:
        rel = f".res/default_package/BundleFiles/{p.name}"
        try:
            pi, _ = C.find_pack(new_m, rel)
        except ValueError:
            continue
        data = p.read_bytes()
        for bi, off, sz in C.segments(new_m, pi):
            try:
                env = UnityPy.load(data[off : off + sz])
            except Exception:
                continue
            for o in env.objects:
                if o.path_id == -1792657902486032720:
                    return rel, bi, off, sz
    raise FileNotFoundError("Could not find ast_staticTextKeyConfig in changed default_package bundles")


def check_ast_and_rebuild(
    pc_root: Path,
    pc_data: Path,
    new_m: dict,
    new_ver: str,
    old_ver: str,
    old_ast_entry: dict,
    dry_run: bool,
) -> dict:
    """Recover clean source and verify/rebuild VI AST bundle when AST pack rotated."""
    import UnityPy

    rel, ast_bi, ast_off, ast_sz = find_new_ast_bundle(pc_data, new_m, new_ver, old_ver)
    live_bytes = (pc_data / rel).read_bytes()
    seg_bytes = live_bytes[ast_off : ast_off + ast_sz]

    ast_vi_path = ROOT / "scratch/vi_build/ast_vi.json"
    if not ast_vi_path.is_file():
        ast_vi_path = Path(r"C:\Users\Shimakaze\.gemini\antigravity\brain\6277206b-4249-4355-8158-74755c1fe94b\scratch\vi_build\ast_vi.json")
    ast_vi = json.loads(ast_vi_path.read_text(encoding="utf-8")) if ast_vi_path.is_file() else {}

    env = UnityPy.load(seg_bytes)
    ast_obj = next(o for o in env.objects if o.path_id == -1792657902486032720)
    tt = ast_obj.read_typetree()
    cur_map = {e["key"]: e["value"] for e in tt.get("list", [])}

    # Check if YooAsset kept our modded VI segment during an in-place game update
    vi_matches = sum(1 for k, v in cur_map.items() if k in ast_vi and v == ast_vi[k])
    already_vi = len(cur_map) > 0 and (vi_matches / len(cur_map)) > 0.8

    missing_keys = {k: v for k, v in cur_map.items() if k not in ast_vi and re.search(r"[\u3040-\u30ff\u4e00-\u9fff]", v or "")}
    if missing_keys:
        out_new = SCRATCH / "pc" / new_ver / "new_ast_strings.json"
        out_new.parent.mkdir(parents=True, exist_ok=True)
        out_new.write_text(json.dumps(missing_keys, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        raise PendingTranslationError(f"Found {len(missing_keys)} untranslated AST keys -> {out_new}")

    if dry_run:
        return {"new_rel": rel, "ast_bi": ast_bi, "entries": len(cur_map), "already_vi": already_vi}

    segs, pk = get_manifest_segs(new_m, rel)
    if already_vi:
        # Recover clean original segment from local backup if (size, crc) matches
        bk_file = pc_root / ".vi-jp-crc-readonly-3219598-backup" / old_ast_entry["relative_path"]
        old_segs_sz = [s for s in old_ast_entry.get("segments", []) if s["size"] == ast_sz and s["crc32"] == new_m["bundles"][ast_bi]["crc"]]
        if not bk_file.is_file() or not old_segs_sz:
            raise PendingTranslationError(f"{rel} on disk already has VI AST; clean backup needed to compute exact source_sha256.")
        bk_bytes = bk_file.read_bytes()
        os_seg = old_segs_sz[0]
        orig_seg = bk_bytes[os_seg["offset"] : os_seg["offset"] + os_seg["size"]]
        orig_pack = bytearray(live_bytes)
        orig_pack[ast_off : ast_off + ast_sz] = orig_seg
        src_sha = sha256_bytes(bytes(orig_pack))
        targ_bytes = live_bytes
    else:
        src_sha = sha256_bytes(live_bytes)
        for item in tt["list"]:
            if item["key"] in ast_vi:
                item["value"] = ast_vi[item["key"]]
        ast_obj.save_typetree(tt)
        raw_sf = next(iter(env.files.values())).save(packer="lz4")
        repacked_seg = V.repack_unityfs(seg_bytes, raw_sf, len(seg_bytes), blocksize=262144)
        out_pack = bytearray(live_bytes)
        out_pack[ast_off : ast_off + ast_sz] = repacked_seg
        if (zlib.crc32(out_pack) & 0xFFFFFFFF) != pk["crc"]:
            raise RuntimeError(f"Pack CRC mismatch after AST repack on {rel}")
        targ_bytes = bytes(out_pack)

    old_pay = PAYLOAD_VI / "jp_game" / old_ast_entry["relative_path"]
    if old_pay.is_file():
        old_pay.unlink()
    new_pay = PAYLOAD_VI / "jp_game" / rel
    new_pay.parent.mkdir(parents=True, exist_ok=True)
    new_pay.write_bytes(targ_bytes)

    return {
        "new_entry": {
            "relative_path": rel,
            "kind": "bundle_container",
            "size": pk["size"],
            "source_sha256": src_sha,
            "target_sha256": sha256_bytes(targ_bytes),
            "crc32": pk["crc"],
            "manifest": f".res/default_package/ManifestFiles/0release_default_package_{new_ver}.bytes",
            "segments": segs,
            "patched_segments": [s for s in segs if s["bundle_index"] == ast_bi],
        }
    }


def update_pc_deployment(pc_root: Path, new_ver: str, dry_run: bool) -> dict:
    """Inspect and update PC JP VI + Deblur deployment configs for new_ver."""
    pc_data = pc_root / "AzurPromiliaJP_Data"
    plan_path = TOOLS / "jp-deployment-vi.json"
    plan = json.loads(plan_path.read_text(encoding="utf-8-sig"))
    old_ver = str(plan["resource_version"])
    manifests = load_pc_manifests(pc_data, new_ver)

    deblur_res = update_pc_deblur(pc_data, manifests["default_package"], new_ver, old_ver, dry_run)

    # Check raw_base / raw_streaming first so any untranslated strings abort early
    for pkg, key in (("raw_base_package", "heqmts9"), ("raw_streaming_package", "5g1m5b")):
        entry = next((f for f in plan["files"] if pkg in f["relative_path"]), None)
        if entry:
            try:
                C.find_pack(manifests[pkg], entry["relative_path"])
            except ValueError:
                raise PendingTranslationError(
                    f"{pkg} bundle ({entry['relative_path']}) changed in {new_ver}. "
                    "Inspect new string pool/table via CRC工具/jp_crc/build_vi_raw.py before releasing."
                )

    new_files = []
    vi_changes = []
    for entry in plan["files"]:
        rp = entry["relative_path"]
        if rp == "resources.assets" or (rp.startswith("StreamingAssets/") and "static_package" not in rp and "default_package" in rp):
            if "static_package" not in rp and rp != "resources.assets":
                try:
                    segs, _ = get_manifest_segs(manifests["default_package"], rp)
                    if entry.get("segments") != segs:
                        if not dry_run:
                            entry["segments"] = segs
                        vi_changes.append(f"updated_segments:{rp}")
                except ValueError:
                    pass
            new_files.append(entry)
            continue

        pkg = next((k for k in ("raw_base_package", "raw_streaming_package", "default_package", "static_package") if k in rp), None)
        m = manifests[pkg]
        try:
            segs, pk = get_manifest_segs(m, rp)
            if pk["size"] != entry["size"] or pk["crc"] != entry["crc32"]:
                raise ValueError("size/crc changed")
            if not dry_run:
                if "manifest" in entry and old_ver in entry["manifest"]:
                    entry["manifest"] = entry["manifest"].replace(old_ver, new_ver)
                entry["segments"] = segs
            new_files.append(entry)
        except ValueError:
            if pkg == "default_package":
                ast_res = check_ast_and_rebuild(pc_root, pc_data, m, new_ver, old_ver, entry, dry_run)
                vi_changes.append(f"rebuilt_ast:{ast_res.get('new_entry', {}).get('relative_path', ast_res.get('new_rel'))}")
                new_files.append(ast_res.get("new_entry", entry))
            else:
                raise

    stale_ro = any(
        rf.get("relative_path", "").startswith((".res/raw_base_package/", ".res/raw_streaming_package/", ".res/default_package/"))
        and re.search(r"_\d+\.(?:bytes|hash)$", rf.get("relative_path", ""))
        and not rf["relative_path"].endswith((f"_{new_ver}.bytes", f"_{new_ver}.hash"))
        for rf in plan.get("readonly_files", [])
    )
    if not dry_run and (new_ver != old_ver or vi_changes or deblur_res.get("changed") or stale_ro):
        plan["resource_version"] = new_ver
        plan["created_at"] = datetime.now(timezone(timedelta(hours=7))).isoformat()
        plan["files"] = new_files
        plan["target_note"] = f"All {len(new_files)} JP {new_ver} Vietnamese payload files are built and verified (exact size + CRC32 + segment CRC32)."
        for rf in plan["readonly_files"]:
            if rf.get("relative_path", "").startswith((".res/raw_base_package/", ".res/raw_streaming_package/", ".res/default_package/")):
                rf["relative_path"] = re.sub(r"(?<=_)\d+(?=\.(?:bytes|hash)$)", new_ver, rf["relative_path"])
            p = pc_data / rf["relative_path"]
            if not p.is_file():
                raise FileNotFoundError(f"Missing PC readonly baseline: {p}")
            rf["sha256"] = sha256_file(p)
        plan_path.write_text(json.dumps(plan, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")

    return {"old_ver": old_ver, "new_ver": new_ver, "vi_changes": vi_changes, "deblur": deblur_res}


def detect_android_state(serial: str | None) -> tuple[str | None, str | None]:
    """Return (adb_serial, latest_resource_version) if an Android device with game data is attached."""
    try:
        res = run_cmd(["adb", "devices"], check=False)
    except FileNotFoundError:
        return None, None
    devs = [ln.split()[0] for ln in res.stdout.decode("utf-8", "replace").splitlines() if "\tdevice" in ln]
    if not devs:
        return None, None
    dev = serial if serial in devs else devs[0]
    remote_dir = f"/sdcard/Android/data/{ANDROID_PKG}/files/.res/default_package/ManifestFiles"
    ls_res = subprocess.run(["adb", "-s", dev, "shell", f"ls '{remote_dir}' 2>/dev/null"], stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    txt = ls_res.stdout.decode("utf-8", "replace")
    vers = [int(m.group(1)) for m in re.finditer(r"0release_default_package_(\d+)\.bytes", txt)]
    return (dev, str(max(vers))) if vers else (dev, None)


def update_android_deblur(
    serial: str | None,
    new_m: dict,
    new_ver: str,
    old_ver: str,
    fetch_cdn: bool,
    dry_run: bool,
    pc_game: Path | None = None,
) -> dict:
    """Verify kept Android Uncensored packs and rebuild rotated packs via nofog.py."""
    plan_path = TOOLS / "android-deblur-deployment.json"
    if not plan_path.is_file():
        return {"skipped": True}
    plan = json.loads(plan_path.read_text(encoding="utf-8-sig"))
    deblur_dir = PAYLOAD_VI / "android_deblur"
    kept, missing = [], []

    for item in plan.get("files", []):
        rp = item["relative_path"]
        try:
            _, pk = C.find_pack(new_m, rp)
            if pk["size"] == item["size"] and pk["crc"] == item["crc32"]:
                kept.append(item)
            else:
                missing.append(item)
        except ValueError:
            missing.append(item)

    if not missing:
        if plan.get("resource_version") != new_ver and not dry_run:
            plan["resource_version"] = new_ver
            plan_path.write_text(json.dumps(plan, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
        return {"changed": False, "kept": len(kept), "rebuilt": []}

    # Locate candidate Android pack IDs via changed packs vs old manifest, plus PC nameIndex hints if available.
    cand_pids: set[int] = set()
    old_cache = SCRATCH / "android" / old_ver / "manifests" / f"0release_default_package_{old_ver}.bytes"
    if old_cache.is_file() and old_ver != new_ver:
        old_m = C.parse(old_cache)
        old_sigs = {(p["size"], p["crc"]) for p in old_m["packs"]}
        for pi, pk in enumerate(new_m["packs"]):
            if (pk["size"], pk["crc"]) not in old_sigs:
                cand_pids.add(pi)

    if pc_game is not None and (TOOLS / "jp-deblur-deployment.json").is_file():
        pc_data = pc_game / "AzurPromiliaJP_Data"
        jp_deb = json.loads((TOOLS / "jp-deblur-deployment.json").read_text(encoding="utf-8-sig"))
        jp_ver = str(jp_deb.get("resource_version", ""))
        pc_mf = pc_data / f".res/default_package/ManifestFiles/0release_default_package_{jp_ver}.bytes"
        if pc_mf.is_file():
            pm = C.parse(pc_mf)
            mod_nameidx: set[int] = set()
            for jf in jp_deb.get("files", []):
                rp_j = jf["relative_path"]
                orig_j = pc_data / rp_j
                deb_j = PAYLOAD_VI / "jp_deblur" / rp_j
                if orig_j.is_file() and deb_j.is_file():
                    try:
                        pi_j, _ = C.find_pack(pm, rp_j)
                    except ValueError:
                        continue
                    ob_j, db_j = orig_j.read_bytes(), deb_j.read_bytes()
                    for bi_j, off_j, sz_j in C.segments(pm, pi_j):
                        if ob_j[off_j:off_j + sz_j] != db_j[off_j:off_j + sz_j]:
                            mod_nameidx.add(pm["bundles"][bi_j]["nameIndex"])
            hint_pids = {b["packId"] for b in new_m["bundles"] if b["nameIndex"] in mod_nameidx}
            if hint_pids:
                cand_pids = (cand_pids & hint_pids) if cand_pids else hint_pids

    print(f"[Android Uncensored] {len(missing)} replaced pack(s); scanning {len(cand_pids)} candidate(s)...")
    if dry_run:
        return {"changed": True, "kept": len(kept), "missing": [x["relative_path"] for x in missing], "scan_count": len(cand_pids)}

    if not DEBLUR_KEY_HEX:
        raise RuntimeError("Missing DEBLUR_KEY; configure base64 DEBLUR_KEY in repo-root .env")
    nofog.setup(DEBLUR_KEY_HEX)
    work_in = SCRATCH / "android" / new_ver / "deblur_in"
    work_out = SCRATCH / "android" / new_ver / "deblur_out"
    for d in (work_in, work_out):
        if d.exists():
            shutil.rmtree(d)
        d.mkdir(parents=True, exist_ok=True)

    rebuilt = []
    for pid in sorted(cand_pids):
        pk = new_m["packs"][pid]
        pname = C.name_of(pk)
        rel = f"default_package/BundleFiles/{pname}"
        src = work_in / pname
        if serial:
            run_cmd(["adb", "-s", serial, "pull", f"/sdcard/Android/data/{ANDROID_PKG}/files/.res/{rel}", str(src)], check=False)
        if not src.is_file() and fetch_cdn:
            download_cdn_file("android", pname, src)
        if not src.is_file():
            continue
        ok = nofog.process_file(src, work_out)
        if not ok:
            raise RuntimeError(f"Android nofog failed on {rel}")
        dst = work_out / pname
        src_sha, dst_sha = sha256_file(src), sha256_file(dst)
        if dst_sha == src_sha:
            continue
        dst_b = dst.read_bytes()
        if len(dst_b) != pk["size"] or (zlib.crc32(dst_b) & 0xFFFFFFFF) != pk["crc"]:
            raise RuntimeError(f"Pack CRC mismatch after Android nofog on {rel}")
        for bi, off, sz in C.segments(new_m, pid):
            if (zlib.crc32(dst_b[off:off + sz]) & 0xFFFFFFFF) != new_m["bundles"][bi]["crc"]:
                raise RuntimeError(f"Segment CRC mismatch after Android nofog on {rel} bi={bi}")
        rebuilt.append({
            "relative_path": rel,
            "size": len(dst_b),
            "crc32": zlib.crc32(dst_b) & 0xFFFFFFFF,
            "source_sha256": src_sha,
            "target_sha256": dst_sha,
        })
        pay_dst = deblur_dir / rel
        pay_dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(dst, pay_dst)

    for old_item in missing:
        old_p = deblur_dir / old_item["relative_path"]
        if old_p.is_file():
            old_p.unlink()

    by_rel = {f["relative_path"]: f for f in kept}
    for r in rebuilt:
        by_rel[r["relative_path"]] = r
    plan["resource_version"] = new_ver
    plan["files"] = list(by_rel.values())
    plan_path.write_text(json.dumps(plan, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    return {"changed": True, "kept": len(kept), "rebuilt": [r["relative_path"] for r in rebuilt]}


def update_android_deployment(
    serial: str | None,
    an_ver: str | None,
    dry_run: bool,
    fetch_cdn: bool = False,
    pc_game: Path | None = None,
) -> dict:
    """Verify Android 328xxxx packs against pulled device manifests and sync configs."""
    plan_path = TOOLS / "android-deployment-vi.json"
    perf_path = TOOLS / "android-perf-vi.json"
    apk_asset = ROOT / "android-installer/app/src/main/assets/android-deployment-vi.json"
    plan = json.loads(plan_path.read_text(encoding="utf-8-sig"))
    old_ver = str(plan["resource_version"])

    if not an_ver:
        return {"skipped": True, "old_ver": old_ver, "new_ver": old_ver}
    if an_ver == old_ver:
        return {"changed": False, "old_ver": old_ver, "new_ver": an_ver}

    orig_dir = SCRATCH / "android" / an_ver / "manifests"
    orig_dir.mkdir(parents=True, exist_ok=True)
    manifests = {}
    for pkg in ("raw_base_package", "raw_streaming_package", "default_package"):
        fname = f"0release_{pkg}_{an_ver}.bytes"
        local_m = orig_dir / fname
        if not local_m.is_file():
            if not serial:
                raise FileNotFoundError(f"Missing cached Android manifest {local_m} and no ADB device attached")
            run_cmd(["adb", "-s", serial, "pull", f"/sdcard/Android/data/{ANDROID_PKG}/files/.res/{pkg}/ManifestFiles/{fname}", str(local_m)])
        manifests[pkg] = C.parse(local_m)

    for entry in plan["files"]:
        rp = entry["relative_path"]
        pkg = rp.split("/", 1)[0]
        m = manifests[pkg]
        try:
            segs, pk = get_manifest_segs(m, rp)
        except ValueError:
            raise PendingTranslationError(f"Android pack changed in {an_ver}: {rp}. Manual rebuild required.")
        if pk["size"] != entry["size"] or pk["crc"] != entry["crc32"]:
            raise PendingTranslationError(f"Android pack size/crc changed in {an_ver}: {rp}. Manual rebuild required.")
        entry["manifest"] = f"{pkg}/ManifestFiles/0release_{pkg}_{an_ver}.bytes"
        entry["segments"] = segs

    if not dry_run:
        plan["resource_version"] = an_ver
        out_txt = json.dumps(plan, ensure_ascii=False, indent=2) + "\n"
        plan_path.write_text(out_txt, encoding="utf-8", newline="\n")
        apk_asset.write_text(out_txt, encoding="utf-8", newline="\n")

        perf = json.loads(perf_path.read_text(encoding="utf-8-sig"))
        perf["resource_version"] = an_ver
        perf_path.write_text(json.dumps(perf, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")

        main_java = ROOT / "android-installer/app/src/main/java/vn/shimakaze/azurpromiliavi/MainActivity.java"
        if main_java.is_file():
            jtxt = main_java.read_text(encoding="utf-8")
            jtxt = re.sub(r'(an\.put\("resource_version",\s*")\d+("\))', rf"\g<1>{an_ver}\2", jtxt)
            main_java.write_text(jtxt, encoding="utf-8", newline="\n")

    deblur_report = update_android_deblur(
        serial, manifests["default_package"], an_ver, old_ver, fetch_cdn, dry_run, pc_game=pc_game
    )
    return {"changed": True, "old_ver": old_ver, "new_ver": an_ver, "deblur": deblur_report}


def bump_version(cur_ver: str) -> str:
    m = re.match(r"^(v?\d+\.\d+\.)(\d+)$", cur_ver.strip())
    if m:
        return f"{m.group(1)}{int(m.group(2)) + 1}"
    # Fallback to installer's CurrentInstallerVersion if latest-vi.json had a dev tag
    cs = (ROOT / "installer/AzurPromiliaViInstaller.cs").read_text(encoding="utf-8")
    cm = re.search(r'CurrentInstallerVersion\s*=\s*"([^"]+)"', cs)
    if cm:
        m2 = re.match(r"^(v?\d+\.\d+\.)(\d+)$", cm.group(1).strip())
        if m2:
            return f"{m2.group(1)}{int(m2.group(2)) + 1}"
    raise ValueError(f"Cannot auto-increment version '{cur_ver}'; pass --version explicitly")


def sync_installer_and_docs(release_ver: str, jp_ver: str, an_ver: str) -> None:
    """Update installer version/deblur fallback, docs, and recompile Setup EXE."""
    ver_num = release_ver.lstrip("v")
    asm_ver = ver_num if ver_num.count(".") >= 3 else f"{ver_num}.0"

    cs_path = ROOT / "installer/AzurPromiliaViInstaller.cs"
    cs = cs_path.read_text(encoding="utf-8")
    cs = re.sub(r'AssemblyVersion\("[^"]+"\)', f'AssemblyVersion("{asm_ver}")', cs)
    cs = re.sub(r'AssemblyFileVersion\("[^"]+"\)', f'AssemblyFileVersion("{asm_ver}")', cs)
    cs = re.sub(r'(CurrentInstallerVersion\s*=\s*")[^"]+(")', rf'\g<1>{release_ver}\2', cs)
    cs = re.sub(r'(MakeButton\("JP \()\d+(\)")', rf'\g<1>{jp_ver}\2', cs)
    cs = re.sub(r'(Nhật Bản JP \(Resource )\d+(\))', rf'\g<1>{jp_ver}\2', cs)

    dplan = json.loads((TOOLS / "jp-deblur-deployment.json").read_text(encoding="utf-8-sig"))
    lines = ["        private static readonly string[][] FallbackDeblurEntries = new[]", "        {"]
    for i, item in enumerate(dplan["files"]):
        rel_win = item["relative_path"].replace("/", "\\")
        comma = "," if i < len(dplan["files"]) - 1 else ""
        lines.append(f'            new[] {{ @"{rel_win}", "{item["source_sha256"]}", "{item["target_sha256"]}" }}{comma}')
    lines.append("        };")
    block = "\n".join(lines)
    cs = re.sub(
        r"        private static readonly string\[\]\[\] FallbackDeblurEntries = new\[\]\s*\{.*?\n        \};",
        block.replace("\\", "\\\\"),
        cs,
        flags=re.DOTALL,
    )
    cs_path.write_text(cs, encoding="utf-8", newline="\r\n")

    readme = (ROOT / "README.md").read_text(encoding="utf-8")
    readme = re.sub(r"(JP PC `)\d+(`)", rf"\g<1>{jp_ver}\2", readme)
    readme = re.sub(r"(AZUPRO_JP` `)\d+(`)", rf"\g<1>{jp_ver}\2", readme)
    readme = re.sub(r"(JP PC Game \(`AZUPRO_JP`\) \| Resource `)\d+(`)", rf"\g<1>{jp_ver}\2", readme)
    readme = re.sub(r"(Android `)\d+(`)", rf"\g<1>{an_ver}\2", readme)
    readme = re.sub(r"(Resource `)\d+(`, Không cần Root)", rf"\g<1>{an_ver}\2", readme)
    readme = re.sub(r"(JP Android Game \(`com\.Yostar\.AzurpromiliaJP`\) \| Resource `)\d+(`)", rf"\g<1>{an_ver}\2", readme)
    readme = re.sub(r"(AzurPromilia-Localization-(?:Full|TW|Android)-vi-)v[\d.]+(\.zip)", rf"\g<1>{release_ver}\2", readme)
    readme = re.sub(r"(--version )v[\d.]+( --language vi)", rf"\g<1>{release_ver}\2", readme)
    (ROOT / "README.md").write_text(readme, encoding="utf-8", newline="\n")

    treadme = (TOOLS / "README.md").read_text(encoding="utf-8")
    treadme = re.sub(r"(Bỏ làm mờ JP `)\d+(`)", rf"\g<1>{jp_ver}\2", treadme)
    treadme = re.sub(r"(ADB \(`)\d+(`\))", rf"\g<1>{an_ver}\2", treadme)
    treadme = re.sub(r"(JP PC \(`)\d+(`\))", rf"\g<1>{jp_ver}\2", treadme)
    treadme = re.sub(r"(Android \(`)\d+(`\))", rf"\g<1>{an_ver}\2", treadme)
    (TOOLS / "README.md").write_text(treadme, encoding="utf-8", newline="\n")

    lcfg = json.loads((TOOLS / "language.json").read_text(encoding="utf-8-sig"))
    lcfg["notes"]["vi"] = re.sub(r"(JP PC \()\d+(\))", rf"\g<1>{jp_ver}\2", lcfg["notes"]["vi"])
    lcfg["notes"]["vi"] = re.sub(r"(Android Shizuku/ADB \()\d+(\))", rf"\g<1>{an_ver}\2", lcfg["notes"]["vi"])
    (TOOLS / "language.json").write_text(json.dumps(lcfg, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--version", default="auto", help="Release tag (e.g. v1.0.17 or 'auto')")
    ap.add_argument("--pc-game", type=Path, default=DEFAULT_PC_GAME, help="Path to AZUPRO_JP folder")
    ap.add_argument("--pc-ver", default=None, help="Explicit PC JP resource_version (used with --fetch-cdn)")
    ap.add_argument("--android-ver", default=None, help="Explicit Android JP resource_version (used with --fetch-cdn)")
    ap.add_argument("--tw-ver", default=None, help="Explicit TW resource_version (requires --fetch-cdn; no auto-detect, no JIMI API)")
    ap.add_argument("--tw-rebuild", action="store_true", help="Opt in to TW auto-rebuild (requires --fetch-cdn --tw-ver)")
    ap.add_argument("--tw-rebuild-apply", action="store_true", help="Promote verified TW staging to payload-vi/tw_game (requires --tw-rebuild)")
    ap.add_argument("--tw-extra-vi", type=Path, default=TOOLS / "tw_extra_vi.json", help="Path to TW extra VI dictionary JSON (default: tools/tw_extra_vi.json)")
    ap.add_argument("--jp-rebuild", action="store_true", help="Opt in to JP raw auto-rebuild (requires --fetch-cdn --pc-ver)")
    ap.add_argument("--jp-rebuild-apply", action="store_true", help="Promote verified JP staging to payload-vi/jp_game (requires --jp-rebuild)")
    ap.add_argument("--fetch-cdn", action="store_true", help="Fetch clean original manifests/packs from Yostar/TW CDN")
    ap.add_argument("--android-serial", default=None, help="ADB device serial (optional)")
    ap.add_argument("--skip-pc", action="store_true")
    ap.add_argument("--skip-android", action="store_true")
    ap.add_argument("--skip-setup", action="store_true", help="Skip recompiling AzurPromilia-VI-Setup.exe")
    ap.add_argument("--skip-tests", action="store_true")
    ap.add_argument("--verify-pixel", action="store_true", help="Apply and verify Android VI via ADB")
    ap.add_argument("--dry-run", action="store_true", help="Inspect & diff only without editing repo")
    ap.add_argument("--publish", action="store_true", help="Commit, push, and create GitHub Release")
    args = ap.parse_args()

    if args.tw_rebuild_apply and not args.tw_rebuild:
        raise ValueError("--tw-rebuild-apply requires --tw-rebuild")
    if args.tw_rebuild:
        if not args.fetch_cdn or args.tw_ver is None:
            raise ValueError("--tw-rebuild requires --fetch-cdn --tw-ver")
        if args.publish and not args.tw_rebuild_apply:
            raise ValueError("--publish with --tw-rebuild requires --tw-rebuild-apply so payload is promoted only after staging+post-verify pass")
    if args.jp_rebuild_apply and not args.jp_rebuild:
        raise ValueError("--jp-rebuild-apply requires --jp-rebuild")
    if args.jp_rebuild:
        if not args.fetch_cdn or args.pc_ver is None:
            raise ValueError("--jp-rebuild requires --fetch-cdn --pc-ver")
        if args.publish and not args.jp_rebuild_apply:
            raise ValueError("--publish with --jp-rebuild requires --jp-rebuild-apply so payload is promoted only after staging+post-verify pass")
    if args.tw_rebuild and args.jp_rebuild:
        raise ValueError("--tw-rebuild and --jp-rebuild cannot be combined in one run; rebuild one track at a time")

    tw_report: dict = {"skipped": True}
    tw_analysis: dict | None = None
    if args.tw_ver is not None:
        if not args.fetch_cdn:
            raise ValueError("--tw-ver requires --fetch-cdn (TW has no local game folder to detect from)")
        if not re.fullmatch(r"\d+", args.tw_ver):
            raise ValueError(f"--tw-ver must be digits only, got {args.tw_ver!r}")
        fetched = fetch_tw_manifests(args.tw_ver)
        tw_extra_path = args.tw_extra_vi
        if not tw_extra_path.is_absolute():
            tw_extra_path = (ROOT / tw_extra_path).resolve()
        if args.tw_rebuild:
            tw_analysis = analyze_tw_update(
                args.tw_ver,
                True,
                fetched,
                include_translation_map=True,
                tw_extra_path=tw_extra_path,
            )
            tw_raise_if_pending(tw_analysis)
            tw_plan = json.loads((TOOLS / "tw-deployment-vi.json").read_text(encoding="utf-8-sig"))
            rebuild_report = rebuild_tw_payload(args.tw_ver, tw_analysis, tw_plan)
            tw_report = tw_public_report(tw_analysis)
            tw_report.update({
                "rebuild_requested": True,
                "rebuild_status": "staging_compared",
                "rebuild": {
                    "staging_dir": rebuild_report["staging_dir"],
                    "ok": rebuild_report["ok"],
                    "ok_count": rebuild_report["ok_count"],
                    "total": rebuild_report["total"],
                    "checks": rebuild_report["checks"],
                    "ast": rebuild_report.get("ast"),
                },
            })
            if args.tw_rebuild_apply:
                apply_report = tw_promote_staging(rebuild_report, args.tw_ver)
                tw_report["rebuild_status"] = "applied" if apply_report["payload_ok"] else "apply_failed"
                tw_report["apply"] = {
                    "backup_dir": apply_report["backup"]["backup_dir"],
                    "previous_backup_dir": apply_report["backup"]["previous_dir"],
                    "changed_files": apply_report["changed_files"],
                    "plan_changed": apply_report["plan_changed"],
                    "payload_ok": apply_report["payload_ok"],
                    "payload_ok_count": sum(1 for c in apply_report["payload_checks"] if c["ok"]),
                    "payload_total": len(apply_report["payload_checks"]),
                }
        else:
            tw_report.update(diff_tw_manifests(args.tw_ver, args.dry_run, fetched))

    latest_path = ROOT / "latest-vi.json"
    cur_latest = json.loads(latest_path.read_text(encoding="utf-8-sig")) if latest_path.is_file() else {}
    cur_rel_ver = cur_latest.get("version", "v1.0.16")
    rel_ver = bump_version(cur_rel_ver) if args.version == "auto" else args.version

    if tw_analysis is not None:
        applied = bool(args.tw_rebuild_apply and tw_report.get("apply", {}).get("payload_ok"))
        if not tw_report.get("rebuild", {}).get("ok", False):
            raise SystemExit(2)
        if args.tw_rebuild_apply and not applied:
            raise SystemExit(2)
        if not applied or not args.publish:
            summary = {
                "target_release": rel_ver,
                "pc": {"skipped": True},
                "android": {"skipped": True},
                "tw": tw_report,
                "dry_run": not applied,
                "forced_dry_run": not applied,
                "blocked": None if applied else "TW rebuild wrote staging only; no payload/deployment JSON/publish was modified.",
            }
            if applied:
                summary["note"] = "TW staging promoted to payload-vi/tw_game after 14/14 staging+payload verification. No publish/build/release executed."
            print(json.dumps(summary, ensure_ascii=False, indent=2))
            return
        # Applied + publish requested: fall through to normal publish flow.
        # Guards above already enforced: fetch, analyze (no pending), staging 14/14, apply post-verify 14/14.

    jp_report: dict = {"skipped": True}
    jp_analysis: dict | None = None
    if args.jp_rebuild:
        if not re.fullmatch(r"\d+", str(args.pc_ver)):
            raise ValueError(f"--pc-ver must be digits only, got {args.pc_ver!r}")
        fetched_jp = fetch_jp_manifests(args.pc_ver)
        jp_analysis = analyze_jp_raw_update(args.pc_ver, True, fetched_jp)
        jp_raise_if_pending(jp_analysis)
        jp_plan = json.loads((TOOLS / "jp-deployment-vi.json").read_text(encoding="utf-8-sig"))
        jp_rebuild_report = rebuild_jp_raw_payload(args.pc_ver, jp_analysis, jp_plan)
        jp_report = jp_public_report(jp_analysis)
        jp_report.update({
            "rebuild_requested": True,
            "rebuild_status": "staging_compared",
            "rebuild": {
                "staging_dir": jp_rebuild_report["staging_dir"],
                "ok": jp_rebuild_report["ok"],
                "ok_count": jp_rebuild_report["ok_count"],
                "total": jp_rebuild_report["total"],
                "checks": jp_rebuild_report["checks"],
                "ast": jp_rebuild_report.get("ast"),
            },
        })
        if args.jp_rebuild_apply:
            jp_apply_report = jp_promote_staging(jp_rebuild_report, args.pc_ver)
            jp_report["rebuild_status"] = "applied" if jp_apply_report["payload_ok"] else "apply_failed"
            jp_report["apply"] = {
                "backup_dir": jp_apply_report["backup"]["backup_dir"],
                "previous_backup_dir": jp_apply_report["backup"]["previous_dir"],
                "changed_files": jp_apply_report["changed_files"],
                "plan_changed": jp_apply_report["plan_changed"],
                "payload_ok": jp_apply_report["payload_ok"],
                "payload_ok_count": sum(1 for c in jp_apply_report["payload_checks"] if c["ok"]),
                "payload_total": len(jp_apply_report["payload_checks"]),
            }

    if jp_analysis is not None:
        jp_applied = bool(args.jp_rebuild_apply and jp_report.get("apply", {}).get("payload_ok"))
        if not jp_report.get("rebuild", {}).get("ok", False):
            raise SystemExit(2)
        if args.jp_rebuild_apply and not jp_applied:
            raise SystemExit(2)
        if not jp_applied or not args.publish:
            jp_summary = {
                "target_release": rel_ver,
                "pc": jp_report,
                "android": {"skipped": True},
                "tw": tw_report,
                "dry_run": not jp_applied,
                "forced_dry_run": not jp_applied,
                "blocked": None if jp_applied else "JP rebuild wrote staging only; no payload/deployment JSON/publish was modified.",
            }
            if jp_applied:
                ok_c = jp_report["apply"]["payload_ok_count"]
                tot_c = jp_report["apply"]["payload_total"]
                jp_summary["note"] = f"JP staging promoted to payload-vi/jp_game after {ok_c}/{tot_c} staging+payload verification. No publish/build/release executed."
            print(json.dumps(jp_summary, ensure_ascii=False, indent=2))
            return
        # Applied + publish requested: fall through to normal publish flow.
        # Guards above already enforced: fetch, analyze (no pending),
        # staging 11/11, apply post-verify 11/11. Pass --skip-pc when no
        # local game is installed, or the PC block below fails detecting
        # the version.

    pc_report = {"skipped": True}
    if not args.skip_pc:
        pc_data = args.pc_game / "AzurPromiliaJP_Data"
        pc_ver = args.pc_ver or detect_latest_manifest_ver(pc_data / ".res/default_package/ManifestFiles", "default_package")
        if not pc_ver:
            raise FileNotFoundError(f"Could not detect PC JP manifest version under {pc_data}")
        if args.fetch_cdn:
            cdn_pc = SCRATCH / "cdn" / "windows" / pc_ver
            for pkg in ("raw_base_package", "raw_streaming_package", "default_package"):
                for ext in ("bytes", "hash"):
                    fn = f"0release_{pkg}_{pc_ver}.{ext}"
                    if not (cdn_pc / fn).is_file():
                        download_cdn_file("windows", fn, cdn_pc / fn)
        pc_report = update_pc_deployment(args.pc_game, pc_ver, args.dry_run)
        jp_ver = pc_ver
    else:
        jp_ver = json.loads((TOOLS / "jp-deployment-vi.json").read_text(encoding="utf-8-sig"))["resource_version"]

    an_report = {"skipped": True}
    if not args.skip_android:
        serial, detected_an = detect_android_state(args.android_serial)
        an_ver_target = args.android_ver or detected_an
        if args.fetch_cdn and an_ver_target:
            cdn_an = SCRATCH / "android" / an_ver_target / "manifests"
            for pkg in ("raw_base_package", "raw_streaming_package", "default_package"):
                fn = f"0release_{pkg}_{an_ver_target}.bytes"
                if not (cdn_an / fn).is_file():
                    download_cdn_file("android", fn, cdn_an / fn)
        an_report = update_android_deployment(serial, an_ver_target, args.dry_run, fetch_cdn=args.fetch_cdn, pc_game=args.pc_game)
        an_ver = an_report["new_ver"]
    else:
        serial = None
        an_ver = json.loads((TOOLS / "android-deployment-vi.json").read_text(encoding="utf-8-sig"))["resource_version"]

    summary = {"target_release": rel_ver, "pc": pc_report, "android": an_report, "tw": tw_report, "dry_run": args.dry_run}
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    if args.dry_run:
        return

    sync_installer_and_docs(rel_ver, jp_ver, an_ver)
    if not args.skip_setup:
        run_cmd([sys.executable, str(ROOT / "installer/build_installer.py")])

    run_cmd([
        sys.executable, str(ROOT / "build_release.py"),
        "--language", "vi", "--refresh-manifest", "--payload", str(PAYLOAD_VI), "--verify-repo",
    ])
    for ps1 in ("Apply-JPCRCZH.ps1", "Apply-JPDeblur.ps1", "Apply-CRCZH.ps1", "Apply-TWDeblur.ps1"):
        run_cmd(["powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(TOOLS / ps1), "-Action", "ValidatePayload", "-Language", "vi"])

    run_cmd([sys.executable, str(ROOT / "build_release.py"), "--payload", str(PAYLOAD_VI), "--version", rel_ver, "--language", "vi"])

    if args.verify_pixel and serial:
        run_cmd(["powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(TOOLS / "Apply-AndroidVI.ps1"), "-Action", "Apply"])
        run_cmd(["powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(TOOLS / "Apply-AndroidVI.ps1"), "-Action", "Verify"])

    if not args.skip_tests:
        run_cmd([sys.executable, str(ROOT / "tests/run_tests.py")], timeout=900)

    if args.publish:
        dist = ROOT / "dist"
        assets = [
            dist / f"AzurPromilia-Localization-Full-vi-{rel_ver}.zip",
            dist / f"AzurPromilia-Localization-Source-vi-{rel_ver}.zip",
            dist / f"AzurPromilia-Localization-TW-vi-{rel_ver}.zip",
            dist / f"AzurPromilia-Localization-Android-vi-{rel_ver}.zip",
            dist / f"AzurPromilia-Localization-Android-Perf-vi-{rel_ver}.zip",
            dist / f"AzurPromilia-Localization-Android-Uncensored-vi-{rel_ver}.zip",
            dist / "vi-dict-jp.bin.gz",
            dist / "vi-dict-tw.bin.gz",
            ROOT / "AzurPromilia-VI-Setup.exe",
            dist / "latest-vi.json",
            dist / "SHA256SUMS.txt",
        ]
        apk = ROOT / "android-installer/app/build/outputs/apk/release/app-release.apk"
        apk_dist = dist / "AzurPromilia-VI-Mobile.apk"
        if apk_dist.is_file():
            assets.append(apk_dist)
        elif apk.is_file():
            shutil.copy2(apk, apk_dist)
            assets.append(apk_dist)
        run_cmd(["git", "add", "-A"])
        run_cmd(["git", "commit", "-m", f"Release {rel_ver}: JP PC {jp_ver} & Android {an_ver}"])
        run_cmd(["git", "push"])
        notes = json.loads((ROOT / "latest-vi.json").read_text(encoding="utf-8")).get("notes", rel_ver)
        gh_cmd = ["gh", "release", "create", rel_ver, *[str(a) for a in assets if a.is_file()], "--title", f"Azur Promilia Việt Hóa {rel_ver}", "--notes", notes]
        run_cmd(gh_cmd)
        print(f"Published GitHub Release {rel_ver} cleanly!")


if __name__ == "__main__":
    main()
