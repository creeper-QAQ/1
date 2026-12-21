"""Fixtures for the PC-side verifier only. No examples are packaged in the app."""
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from verify_export import check

class VerifyTest(unittest.TestCase):
    def test_round_trip_and_tamper(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            source = root / "report.md"
            source.write_bytes(b"field report")
            item = {"path": source.name, "savedName": source.name, "bytes": source.stat().st_size,
                    "sha256": hashlib.sha256(source.read_bytes()).hexdigest()}
            manifest = root / "export_manifest.json"
            manifest.write_text(json.dumps({"bytes": item["bytes"], "files": [item]}), encoding="utf-8")
            self.assertEqual(check(root), 0)
            source.write_bytes(b"field Report")
            self.assertEqual(check(root), 1)
            source.unlink()
            self.assertEqual(check(root), 1)

    def test_refuse_paths_outside_export(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            (root / "export_manifest.json").write_text(
                json.dumps({"files": [{"path": "../outside"}]}), encoding="utf-8")
            with self.assertRaises(ValueError):
                check(root)

if __name__ == "__main__":
    unittest.main()
