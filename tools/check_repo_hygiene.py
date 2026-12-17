# -*- coding: utf-8 -*-
"""Repository security, encoding, mojibake, and JSON schema hygiene checker."""
from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parents[1]

_FORBIDDEN_BASENAMES = {".env", "mmap.env"}
_FORBIDDEN_SUFFIXES = (".env", ".jks", ".keystore", ".p12")

# Secret value assignments (skip explicitly tagged test fixtures)
_SECRET_ASSIGN_RE = re.compile(
    r"""(?:MMAP_KEY|MMAP_IV|DEBLUR_KEY)\s*=\s*["']?([A-Za-z0-9+/=_-]{16,})["']?"""
)

# Typical UTF-8-as-ShiftJIS / UTF-8-as-CP1252 mojibake sequences (written as escapes)
_MOJIBAKE_TOKENS = (
    "\u535c\u9759\u300d",        # broken "Đang"
    "gi\u8623",                  # broken "giải"
    "n\uff83\uff69n",            # broken "nén"
    "\u00c3\u00a1",              # UTF-8 'á' decoded as Latin-1
    "\u00c3\u00a0",              # UTF-8 'à' decoded as Latin-1
    "\u00c4\u2018",              # UTF-8 'đ' decoded as Windows-1252
    "\ufffd",                    # Unicode replacement char
)

_UI_CODE_EXTS = {".java", ".kt", ".cs", ".xml"}
_UTF8_NOBOM_EXTS = {".java", ".kt", ".cs", ".xml", ".py", ".json", ".yml", ".yaml", ".md"}
_TEXT_SCAN_EXTS = _UTF8_NOBOM_EXTS | {".ps1", ".bat", ".txt", ".gradle", ".properties", ".aidl", ".sh"}


def inspect_file_bytes(rel_path: str, data: bytes) -> list[str]:
    """Inspect a single file's bytes for secret leaks, encoding violations, and mojibake."""
    errors: list[str] = []
    posix = rel_path.replace("\\", "/")
    name_lower = Path(posix).name.lower()

    if name_lower in _FORBIDDEN_BASENAMES or any(name_lower.endswith(s) for s in _FORBIDDEN_SUFFIXES):
        errors.append(f"Forbidden secret/keystore file: {posix}")
        return errors

    ext = Path(posix).suffix.lower()

    if ext == ".ps1":
        if not data.startswith(b"\xef\xbb\xbf"):
            errors.append(f"PowerShell script missing UTF-8 BOM (required by PS 5.1): {posix}")
        if b"\n" in data.replace(b"\r\n", b""):
            errors.append(f"PowerShell script contains LF instead of CRLF: {posix}")
    elif ext == ".bat":
        if data.startswith(b"\xef\xbb\xbf"):
            errors.append(f"Batch script must not have UTF-8 BOM: {posix}")
        if b"\n" in data.replace(b"\r\n", b""):
            errors.append(f"Batch script contains LF instead of CRLF: {posix}")
    elif ext in _UTF8_NOBOM_EXTS:
        if ext in _UI_CODE_EXTS and data.startswith(b"\xef\xbb\xbf"):
            errors.append(f"Source file must not have UTF-8 BOM: {posix}")

    if ext in _TEXT_SCAN_EXTS or name_lower == "pre-commit":
        try:
            text = data.decode("utf-8-sig" if ext == ".ps1" else "utf-8")
        except UnicodeDecodeError as exc:
            errors.append(f"Invalid UTF-8 in {posix}: {exc}")
            return errors

        if ext in _UI_CODE_EXTS:
            for tok in _MOJIBAKE_TOKENS:
                if tok in text:
                    errors.append(f"Mojibake sequence {tok!r} detected in {posix}")
                    break
        elif "\ufffd" in text and "check_repo_hygiene.py" not in posix:
            errors.append(f"Unicode replacement character U+FFFD in {posix}")

        for lineno, line in enumerate(text.splitlines(), 1):
            if "hygiene:ignore" in line or "DUMMY_TEST_KEY" in line:
                continue
            m = _SECRET_ASSIGN_RE.search(line)
            if m:
                errors.append(f"Possible hardcoded secret assignment at {posix}:{lineno}")

        if ext == ".json":
            try:
                json.loads(text.lstrip("\ufeff"))
            except json.JSONDecodeError as exc:
                errors.append(f"Invalid JSON in {posix}: {exc}")

    return errors


def _git_files(staged_only: bool) -> list[str]:
    if staged_only:
        cmd = ["git", "diff", "--cached", "--name-only", "--diff-filter=ACMR"]
    else:
        cmd = ["git", "ls-files"]
    out = subprocess.check_output(cmd, cwd=str(REPO), text=True, encoding="utf-8")
    return [line.strip() for line in out.splitlines() if line.strip()]


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--staged", action="store_true", help="Inspect only git staged files (for pre-commit)")
    args = parser.parse_args()

    rel_files = _git_files(args.staged)
    all_errors: list[str] = []
    checked = 0
    for rel in rel_files:
        p = REPO / rel
        if not p.is_file():
            continue
        checked += 1
        all_errors.extend(inspect_file_bytes(rel, p.read_bytes()))

    if all_errors:
        for err in all_errors:
            print(f"[HYGIENE FAIL] {err}", file=sys.stderr)
        return 1

    print(json.dumps({"hygiene_ok": True, "staged": args.staged, "files_checked": checked}, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
