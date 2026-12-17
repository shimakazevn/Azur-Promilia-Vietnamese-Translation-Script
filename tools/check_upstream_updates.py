# -*- coding: utf-8 -*-
"""Upstream game content_build and community ecosystem tracker (AzurPromiliaData / English Patch)."""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import re
import sys
import urllib.request

HERE = Path(__file__).resolve().parent
REPO = HERE.parent

PACKAGES = ("raw_base_package", "raw_streaming_package", "default_package", "static_package")
COMMUNITY_REPOS = (
    "X-Zero-L/AzurPromiliaData",
    "Lani27/azur-promilia-english-patch",
)


def _fetch_json(url: str, timeout: int = 8) -> tuple[dict | list | None, str | None]:
    req = urllib.request.Request(
        url,
        headers={
            "User-Agent": "AzurPromiliaVI-UpstreamWatcher/1.0",
            "Accept": "application/vnd.github+json",
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return json.loads(resp.read().decode("utf-8")), None
    except Exception as exc:
        return None, str(exc)


def read_local_game_builds(data_root: Path) -> dict[str, str]:
    """Read per-package highest 0release_<pkg>_<ver>.bytes from a local *_Data/.res folder."""
    res_dir = data_root / ".res"
    out: dict[str, str] = {}
    if not res_dir.is_dir():
        return out
    for pkg in PACKAGES:
        mf_dir = res_dir / pkg / "ManifestFiles"
        if not mf_dir.is_dir():
            continue
        best_num = -1
        best_str = ""
        pat = re.compile(rf"^0release_{re.escape(pkg)}_(\d+)\.bytes$")
        for p in mf_dir.iterdir():
            m = pat.match(p.name)
            if m:
                v = int(m.group(1))
                if v > best_num:
                    best_num = v
                    best_str = m.group(1)
        if best_str:
            out[pkg] = best_str
    return out


def load_deployment_builds(plan_name: str) -> dict[str, str]:
    p = HERE / plan_name
    if not p.is_file():
        return {}
    doc = json.loads(p.read_text(encoding="utf-8-sig"))
    cb = doc.get("content_build")
    if isinstance(cb, dict):
        return {str(k): str(v) for k, v in cb.items()}
    return {}


def recommend_action(plan_cb: dict[str, str], live_cb: dict[str, str]) -> str:
    if not live_cb:
        return "NO_LOCAL_GAME_DETECTED"
    changed = [pkg for pkg in PACKAGES if plan_cb.get(pkg) and live_cb.get(pkg) and plan_cb[pkg] != live_cb[pkg]]
    if not changed:
        return "NO_CHANGE"
    if changed == ["default_package"]:
        return "DEBLUR_CHECK_ONLY"
    if "raw_base_package" in changed or "raw_streaming_package" in changed:
        return "DICT_ONLY_OK (or FULL_REBUILD_IF_NEW_STRINGS)"
    return "FULL_REBUILD_RECOMMENDED"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jp-game-dir", type=Path, help="Optional JP game root or *_Data path")
    parser.add_argument("--tw-game-dir", type=Path, help="Optional TW game root or *_Data path")
    parser.add_argument("--offline", action="store_true", help="Skip network calls to GitHub")
    args = parser.parse_args()

    jp_plan_cb = load_deployment_builds("jp-deployment-vi.json")
    tw_plan_cb = load_deployment_builds("tw-deployment-vi.json")
    an_plan_cb = load_deployment_builds("android-deployment-vi.json")

    jp_data = None
    if args.jp_game_dir:
        cand = args.jp_game_dir / "AzurPromiliaJP_Data"
        jp_data = cand if cand.is_dir() else args.jp_game_dir
    else:
        for default_root in (Path(r"E:\YostarGames\AZUPRO_JP\AzurPromiliaJP_Data"),):
            if default_root.is_dir():
                jp_data = default_root
                break

    live_jp_cb = read_local_game_builds(jp_data) if jp_data and jp_data.is_dir() else {}

    tw_data = None
    if args.tw_game_dir:
        cand = args.tw_game_dir / "AzurPromilia_Data"
        tw_data = cand if cand.is_dir() else args.tw_game_dir
    live_tw_cb = read_local_game_builds(tw_data) if tw_data and tw_data.is_dir() else {}

    community: dict[str, dict] = {}
    if not args.offline:
        for slug in COMMUNITY_REPOS:
            data, err = _fetch_json(f"https://api.github.com/repos/{slug}/commits?per_page=1")
            if isinstance(data, list) and data:
                c = data[0]
                community[slug] = {
                    "sha": c.get("sha", "")[:8],
                    "date": c.get("commit", {}).get("committer", {}).get("date", ""),
                    "message": c.get("commit", {}).get("message", "").splitlines()[0][:100],
                }
            else:
                community[slug] = {"error": err or "empty"}

    result = {
        "plans": {
            "jp_pc": jp_plan_cb,
            "android_jp": an_plan_cb,
            "tw_pc": tw_plan_cb,
        },
        "local_live": {
            "jp_pc": live_jp_cb,
            "tw_pc": live_tw_cb,
        },
        "recommendations": {
            "jp_pc": recommend_action(jp_plan_cb, live_jp_cb),
            "tw_pc": recommend_action(tw_plan_cb, live_tw_cb),
        },
        "community": community,
    }
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
