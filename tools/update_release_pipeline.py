# -*- coding: utf-8 -*-
"""One-command auto-update pipeline for Azur Promilia Vietnamese Localization (PC JP & Android JP).

Typical usage:
    python tools/update_release_pipeline.py --dry-run
    python tools/update_release_pipeline.py --version auto
    python tools/update_release_pipeline.py --version v1.0.17 --publish
"""
from __future__ import annotations

import argparse
from datetime import datetime, timedelta, timezone
import gzip
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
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
DEBLUR_KEY_HEX = b"REDACTED_DEBLUR_KEY_FROM_ENV".hex()
CDN_BASE = "https://pjs-static.azurpromilia.jp/project-3/jp"

sys.path.insert(0, str(ROOT / "CRC工具" / "crc"))
sys.path.insert(0, str(ROOT / "CRC工具" / "jp_crc"))
sys.path.insert(0, str(ROOT / "CRC工具" / "resource_decode"))

import crcchain as C  # noqa: E402
import nofog  # noqa: E402
import vi_codec as V  # noqa: E402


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


def download_cdn_file(platform: str, filename: str, dest: Path) -> Path:
    """Download a genuine original manifest or .r pack from Yostar CDN."""
    dest.parent.mkdir(parents=True, exist_ok=True)
    url = f"{CDN_BASE}/{platform}/{filename}"
    req = urllib.request.Request(url, headers={"User-Agent": "UnityPlayer/2022.3.62f3"})
    with urllib.request.urlopen(req, timeout=60) as r:
        data = r.read()
    # CDN serves some manifests gzip-encoded; crcchain.parse() needs raw YooAsset bytes.
    if data[:2] == b"\x1f\x8b":
        data = gzip.decompress(data)
    dest.write_bytes(data)
    return dest


def run_cmd(cmd: list[str], cwd: Path = ROOT, check: bool = True) -> subprocess.CompletedProcess:
    res = subprocess.run(cmd, cwd=str(cwd), stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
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


def load_pc_manifests(pc_data: Path, ver: str) -> dict[str, dict]:
    manifests = {}
    for pkg in ("raw_base_package", "raw_streaming_package", "default_package"):
        mp = pc_data / f".res/{pkg}/ManifestFiles/0release_{pkg}_{ver}.bytes"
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

    if not dry_run and (new_ver != old_ver or vi_changes):
        plan["resource_version"] = new_ver
        plan["created_at"] = datetime.now(timezone(timedelta(hours=7))).isoformat()
        plan["files"] = new_files
        plan["target_note"] = f"All {len(new_files)} JP {new_ver} Vietnamese payload files are built and verified (exact size + CRC32 + segment CRC32)."
        for rf in plan["readonly_files"]:
            if old_ver in rf["relative_path"]:
                rf["relative_path"] = rf["relative_path"].replace(old_ver, new_ver)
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


def update_android_deployment(serial: str | None, an_ver: str | None, dry_run: bool) -> dict:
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
        jtxt = main_java.read_text(encoding="utf-8")
        jtxt = re.sub(r'(an\.put\("resource_version",\s*")\d+("\))', rf"\g<1>{an_ver}\2", jtxt)
        main_java.write_text(jtxt, encoding="utf-8", newline="\n")

    return {"changed": True, "old_ver": old_ver, "new_ver": an_ver}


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
    ap.add_argument("--fetch-cdn", action="store_true", help="Fetch clean original manifests/packs from Yostar CDN")
    ap.add_argument("--android-serial", default=None, help="ADB device serial (optional)")
    ap.add_argument("--skip-pc", action="store_true")
    ap.add_argument("--skip-android", action="store_true")
    ap.add_argument("--skip-setup", action="store_true", help="Skip recompiling AzurPromilia-VI-Setup.exe")
    ap.add_argument("--skip-tests", action="store_true")
    ap.add_argument("--verify-pixel", action="store_true", help="Apply and verify Android VI via ADB")
    ap.add_argument("--dry-run", action="store_true", help="Inspect & diff only without editing repo")
    ap.add_argument("--publish", action="store_true", help="Commit, push, and create GitHub Release")
    args = ap.parse_args()

    latest_path = ROOT / "latest-vi.json"
    cur_latest = json.loads(latest_path.read_text(encoding="utf-8-sig")) if latest_path.is_file() else {}
    cur_rel_ver = cur_latest.get("version", "v1.0.16")
    rel_ver = bump_version(cur_rel_ver) if args.version == "auto" else args.version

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
        an_report = update_android_deployment(serial, an_ver_target, args.dry_run)
        an_ver = an_report["new_ver"]
    else:
        serial = None
        an_ver = json.loads((TOOLS / "android-deployment-vi.json").read_text(encoding="utf-8-sig"))["resource_version"]

    summary = {"target_release": rel_ver, "pc": pc_report, "android": an_report, "dry_run": args.dry_run}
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
        run_cmd([sys.executable, str(ROOT / "tests/run_tests.py")])

    if args.publish:
        dist = ROOT / "dist"
        assets = [
            dist / f"AzurPromilia-Localization-Full-vi-{rel_ver}.zip",
            dist / f"AzurPromilia-Localization-Source-vi-{rel_ver}.zip",
            dist / f"AzurPromilia-Localization-TW-vi-{rel_ver}.zip",
            dist / f"AzurPromilia-Localization-Android-vi-{rel_ver}.zip",
            dist / f"AzurPromilia-Localization-Android-Perf-vi-{rel_ver}.zip",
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
