# -*- coding: utf-8 -*-
"""CI-safe pure-Python unit tests for translation glossary, overrides, QA, and repo hygiene."""
from __future__ import annotations

import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "tools"))

from build_vi_dicts import decode_vid1, encode_vid1  # noqa: E402
from check_repo_hygiene import inspect_file_bytes  # noqa: E402
from normalize_names_vi import apply_glossary, load_manual_overrides  # noqa: E402
from qa_vi_dict import audit_mapping, load_banned_patterns, validate_schemas  # noqa: E402


class TestTranslationQAAndHygiene(unittest.TestCase):
    def test_glossary_normalization_and_tag_safety(self):
        self.assertEqual(
            apply_glossary("寒悠悠とポンポン", "Hàn U U và Bồng Bồng cùng <color=#fff>{0}</color>"),
            "Han Youyou và Pengpeng cùng <color=#fff>{0}</color>",
        )
        # Charle vs Shalle exclude_triggers safety
        self.assertEqual(
            apply_glossary("シャルルとの会話", "Cuộc trò chuyện với Schall"),
            "Cuộc trò chuyện với Schall",
        )
        self.assertEqual(
            apply_glossary("シャルの挨拶", "Lời chào của Schall"),
            "Lời chào của Shalle",
        )

    def test_manual_overrides_and_vid1_roundtrip(self):
        glossary, overrides = validate_schemas()
        self.assertGreaterEqual(len(glossary["rules"]), 36)
        self.assertIn("jp", overrides)
        tw_ov = load_manual_overrides("tw")
        self.assertIn("正在編譯著色器", tw_ov)

        sample = {"テスト{0}": "Thử nghiệm {0}", "寒悠悠": "Han Youyou"}
        blob = encode_vid1(sample)
        self.assertEqual(decode_vid1(blob), sample)

    def test_qa_audit_detects_bad_and_accepts_clean(self):
        glossary, _ = validate_schemas()
        banned = load_banned_patterns(glossary)

        clean_res = audit_mapping({"テスト{0}": "Thử nghiệm {0}", "ポンポン": "Pengpeng"}, banned)
        self.assertEqual(clean_res["hard_errors"], 0)

        bad_res = audit_mapping(
            {
                "テスト{0}": "Mất biến",
                "空": "   ",
                "未翻訳": "Vẫn còn 漢字",
                "寒悠悠": "Hàn U U",
            },
            banned,
        )
        self.assertEqual(bad_res["placeholder_missing_count"], 1)
        self.assertEqual(bad_res["empty_count"], 1)
        self.assertEqual(bad_res["cjk_leftover_count"], 1)
        self.assertEqual(bad_res["banned_term_hits"].get("Hàn U U"), 1)

    def test_hygiene_blocks_secrets_bom_and_mojibake(self):
        # Secret file
        self.assertTrue(inspect_file_bytes(".env", b"MMAP_KEY=DUMMY_TEST_KEY\n"))
        # Hardcoded secret value (constructed dynamically so static hygiene scan ignores this test fixture)
        bad_cfg = ("MMAP_" + 'KEY="ABCDEFGHIJKLMNOPQRSTUVWX"\n').encode("utf-8")
        self.assertTrue(inspect_file_bytes("tools/sample.py", bad_cfg))
        # UTF-8 BOM on Java
        self.assertTrue(inspect_file_bytes("app/Test.java", b"\xef\xbb\xbfclass Test {}\n"))
        # Mojibake token in Java (built from codepoints)
        mojibake = ("class Test { String s = \"\u535c\u9759\u300d\"; }\n").encode("utf-8")
        self.assertTrue(inspect_file_bytes("app/Test.java", mojibake))
        # Clean Kotlin file
        clean_kt = "val label = \"Đã cài đặt Việt Hóa\"\n".encode("utf-8")
        self.assertEqual(inspect_file_bytes("app/Test.kt", clean_kt), [])


if __name__ == "__main__":
    unittest.main()
