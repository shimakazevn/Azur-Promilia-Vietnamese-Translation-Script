"""Regression checks for Android deployment manifest CRC32 safety."""
import json
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parent.parent
MANIFESTS = (
    ROOT / 'tools' / 'android-deployment-vi.json',
    ROOT / 'android-installer' / 'app' / 'src' / 'main' / 'assets' / 'android-deployment-vi.json',
)


class TestAndroidManifestCrc(unittest.TestCase):
    def test_every_android_patch_entry_has_valid_crc32(self):
        for path in MANIFESTS:
            with self.subTest(manifest=str(path)):
                plan = json.loads(path.read_text('utf-8-sig'))
                files = plan.get('files')
                self.assertIsInstance(files, list)
                self.assertGreater(len(files), 0)
                for entry in files:
                    rel = entry.get('relative_path', '<unknown>')
                    self.assertIn('crc32', entry, '%s missing crc32' % rel)
                    crc = entry['crc32']
                    self.assertIsInstance(crc, int, '%s crc32 must be int' % rel)
                    self.assertGreaterEqual(crc, 0, '%s crc32 must be unsigned' % rel)
                    self.assertLessEqual(crc, 0xFFFFFFFF, '%s crc32 out of u32 range' % rel)
                    for seg in entry.get('segments', []):
                        self.assertIn('crc32', seg, '%s segment missing crc32' % rel)
                        self.assertGreaterEqual(seg['crc32'], 0)
                        self.assertLessEqual(seg['crc32'], 0xFFFFFFFF)


if __name__ == '__main__':
    unittest.main()
