# -*- coding: utf-8 -*-
"""Fast Track-1 Dict-Only release builder (~4-5 MB dictionaries without rebuilding 300 MB zips/installers)."""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys

HERE = Path(__file__).resolve().parent
REPO = HERE.parent
DIST = REPO / "dist"
PAYLOAD = REPO / "payload-vi"
LATEST_PATH = REPO / "latest-vi.json"
DIST_LATEST_PATH = DIST / "latest-vi.json"
SUMS_PATH = DIST / "SHA256SUMS.txt"


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        while True:
            chunk = f.read(65536)
            if not chunk:
                break
            h.update(chunk)
    return h.hexdigest()


def run_step(cmd: list[str], label: str) -> str:
    res = subprocess.run(cmd, cwd=str(REPO), capture_output=True, text=True, encoding="utf-8")
    if res.returncode != 0:
        raise RuntimeError(f"{label} failed (rc={res.returncode}):\n{res.stdout}\n{res.stderr}")
    return res.stdout.strip()


def build_dict_meta(
    filename: str,
    path: Path,
    base_dl: str,
    repo_slug: str,
    mirror_base: str,
) -> dict:
    primary_url = f"{base_dl}/{filename}"
    latest_dl = f"https://github.com/{repo_slug}/releases/latest/download/{filename}"
    mirrors: list[str] = []
    if latest_dl != primary_url:
        mirrors.append(latest_dl)
    if mirror_base:
        m_url = f"{mirror_base.rstrip('/')}/{filename}"
        if m_url != primary_url and m_url not in mirrors:
            mirrors.append(m_url)
    return {
        "filename": filename,
        "size": path.stat().st_size,
        "sha256": sha256_file(path),
        "url": primary_url,
        "mirror_urls": mirrors,
    }


def refresh_sums_dicts(dict_files: list[Path]) -> None:
    if not SUMS_PATH.is_file():
        return
    names = {p.name for p in dict_files}
    lines = [
        line for line in SUMS_PATH.read_text(encoding="ascii").splitlines()
        if line.strip() and not any(line.endswith(" " + n) for n in names)
    ]
    for p in dict_files:
        lines.append(f"{sha256_file(p)}  {p.name}")
    SUMS_PATH.write_text("\n".join(lines) + "\n", encoding="ascii")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", required=True, help="Release tag for the dict update (e.g. v1.0.36-dict1)")
    parser.add_argument("--notes", default="", help="Optional release notes override")
    parser.add_argument("--mirror-base", default=os.environ.get("RELEASE_MIRROR_BASE", ""))
    parser.add_argument("--publish", action="store_true", help="Create/upload dict-only GitHub Release via gh CLI")
    parser.add_argument("--dry-run", action="store_true", help="Build and run QA without modifying latest-vi.json or publishing")
    args = parser.parse_args()

    # 1. Rebuild VID1 dictionaries with glossary + manual overrides
    build_out = run_step([sys.executable, str(HERE / "build_vi_dicts.py")], "build_vi_dicts.py")
    # 2. Run automated QA gate (aborts on any hard error)
    qa_out = run_step([sys.executable, str(HERE / "qa_vi_dict.py")], "qa_vi_dict.py")
    qa_json = json.loads(qa_out)

    jp_src = PAYLOAD / "vi-dict-jp.bin.gz"
    tw_src = PAYLOAD / "vi-dict-tw.bin.gz"
    for p in (jp_src, tw_src):
        if not p.is_file():
            raise FileNotFoundError(p)

    if args.dry_run:
        print(json.dumps({
            "dry_run": True,
            "version": args.version,
            "qa": qa_json,
            "dict_jp": {"size": jp_src.stat().st_size, "sha256": sha256_file(jp_src)},
            "dict_tw": {"size": tw_src.stat().st_size, "sha256": sha256_file(tw_src)},
        }, ensure_ascii=False, indent=2))
        return 0

    if not LATEST_PATH.is_file():
        raise FileNotFoundError(f"Missing {LATEST_PATH}")
    latest = json.loads(LATEST_PATH.read_text(encoding="utf-8-sig"))
    repo_slug = latest.get("repo", "shimakazevn/Azur-Promilia-Vietnamese-Translation-Script")
    base_dl = f"https://github.com/{repo_slug}/releases/download/{args.version}"
    mirror_base = (args.mirror_base or "").strip()

    DIST.mkdir(parents=True, exist_ok=True)
    jp_dst = DIST / "vi-dict-jp.bin.gz"
    tw_dst = DIST / "vi-dict-tw.bin.gz"
    shutil.copy2(jp_src, jp_dst)
    shutil.copy2(tw_src, tw_dst)

    jp_meta = build_dict_meta("vi-dict-jp.bin.gz", jp_dst, base_dl, repo_slug, mirror_base)
    tw_meta = build_dict_meta("vi-dict-tw.bin.gz", tw_dst, base_dl, repo_slug, mirror_base)

    latest["dict_version"] = args.version
    latest["published_at"] = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    latest["dict_jp"] = jp_meta
    latest["dict_tw"] = tw_meta
    if isinstance(latest.get("android"), dict):
        latest["android"]["dict"] = jp_meta
    if args.notes.strip():
        latest["notes"] = args.notes.strip()

    latest_txt = json.dumps(latest, indent=2, ensure_ascii=False) + "\n"
    LATEST_PATH.write_text(latest_txt, encoding="utf-8")
    DIST_LATEST_PATH.write_text(latest_txt, encoding="utf-8")
    refresh_sums_dicts([jp_dst, tw_dst])

    if args.publish:
        assets = [str(jp_dst), str(tw_dst), str(DIST_LATEST_PATH)]
        if SUMS_PATH.is_file():
            assets.append(str(SUMS_PATH))
        title = f"Azur Promilia Viet Hoa Dict Update {args.version}"
        notes_text = args.notes.strip() or f"Cap nhat tu dien Viet hoa Dong {args.version} (JP & TW)."
        run_step(
            ["gh", "release", "create", args.version, *assets, "--title", title, "--notes", notes_text],
            "gh release create",
        )

    print(json.dumps({
        "dict_release_ready": True,
        "published": args.publish,
        "dict_version": args.version,
        "dict_jp": jp_meta,
        "dict_tw": tw_meta,
        "build_summary": json.loads(build_out),
    }, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
