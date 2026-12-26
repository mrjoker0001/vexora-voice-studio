import importlib.util
import tempfile
import unittest
import zipfile
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "tools" / "apk_audit.py"
SPEC = importlib.util.spec_from_file_location("apk_audit", SCRIPT)
AUDIT = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(AUDIT)


class ApkAuditTests(unittest.TestCase):
    def make_apk(self, path, entries=None):
        entries = entries or {
            "AndroidManifest.xml": b"manifest-placeholder",
            "classes.dex": b"non-empty-dex-placeholder",
        }
        with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_STORED) as apk:
            for name, content in entries.items():
                apk.writestr(name, content)
            # Keep the synthetic archive itself above the minimum size.
            apk.writestr("assets/audit-padding.bin", b" " * (70 * 1024))

    def test_valid_apk_structure_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "valid.apk"
            self.make_apk(path)
            result = AUDIT.inspect_apk(path)
            self.assertEqual(result["status"], "OK")
            self.assertIn("classes.dex", result["dex_files"])

    def test_missing_manifest_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "missing.apk"
            self.make_apk(path, {"classes.dex": b"dex"})
            self.assertEqual(AUDIT.inspect_apk(path)["status"], "ERROR")

    def test_missing_dex_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "no-dex.apk"
            self.make_apk(path, {"AndroidManifest.xml": b"manifest"})
            self.assertIn("No Dalvik", AUDIT.inspect_apk(path)["reason"])

    def test_tiny_file_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "tiny.apk"
            path.write_bytes(b"tiny")
            self.assertIn("unexpectedly small", AUDIT.inspect_apk(path)["reason"])

    def test_corrupt_archive_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "broken.apk"
            path.write_bytes(b"x" * 70 * 1024)
            self.assertEqual(AUDIT.inspect_apk(path)["status"], "ERROR")


if __name__ == "__main__":
    unittest.main()
