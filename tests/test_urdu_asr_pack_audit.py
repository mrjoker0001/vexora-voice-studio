import hashlib
import json
import tempfile
import unittest
from pathlib import Path

from tools.urdu_asr_pack_audit import audit_pack, AuditError


class UrduAsrPackAuditTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.assets = []
        for role in ("encoder", "decoder", "urdu_joiner", "tokens", "bpe"):
            name = role + (".onnx" if role in ("encoder", "decoder", "urdu_joiner") else ".txt")
            payload = ("fixture-" + role).encode()
            (self.root / name).write_bytes(payload)
            self.assets.append({"role": role, "path": name, "size_bytes": len(payload),
                                "sha256": hashlib.sha256(payload).hexdigest()})
        self.manifest = {
            "schema_version": 1,
            "task": "offline_speech_recognition",
            "language": "ur",
            "architecture": "zipformer_transducer",
            "sample_rate_hz": 16000,
            "language_joiner": "ur",
            "model_revision": "test-pinned-revision",
            "license": {"model_license": "CC-BY-4.0", "attribution": "Test attribution",
                        "training_datasets": ["IndicVoices", "Kathbath"]},
            "assets": self.assets,
            "device_validation": "not_tested"
        }
        self.path = self.root / "manifest.json"

    def tearDown(self):
        self.tmp.cleanup()

    def write(self):
        self.path.write_text(json.dumps(self.manifest), encoding="utf-8")

    def test_valid_pack(self):
        self.write()
        self.assertEqual(audit_pack(self.path)["status"], "pass")

    def test_rejects_wrong_task(self):
        self.manifest["task"] = "speech_to_speech_voice_conversion"
        self.write()
        with self.assertRaisesRegex(AuditError, "offline_speech_recognition"):
            audit_pack(self.path)

    def test_rejects_non_urdu_language(self):
        self.manifest["language"] = "en"
        self.write()
        with self.assertRaisesRegex(AuditError, "language must be ur"):
            audit_pack(self.path)

    def test_rejects_auto_joiner(self):
        self.manifest["language_joiner"] = "auto"
        self.write()
        with self.assertRaisesRegex(AuditError, "joiner must be ur"):
            audit_pack(self.path)

    def test_rejects_missing_role(self):
        self.manifest["assets"] = [x for x in self.assets if x["role"] != "bpe"]
        self.write()
        with self.assertRaisesRegex(AuditError, "missing required"):
            audit_pack(self.path)

    def test_rejects_size_tampering(self):
        self.manifest["assets"][0]["size_bytes"] += 1
        self.write()
        with self.assertRaisesRegex(AuditError, "size mismatch"):
            audit_pack(self.path)

    def test_rejects_hash_tampering(self):
        self.manifest["assets"][0]["sha256"] = "0" * 64
        self.write()
        with self.assertRaisesRegex(AuditError, "SHA-256 mismatch"):
            audit_pack(self.path)

    def test_rejects_path_traversal(self):
        self.manifest["assets"][0]["path"] = "../outside.onnx"
        self.write()
        with self.assertRaisesRegex(AuditError, "remain inside"):
            audit_pack(self.path)

    def test_rejects_duplicate_roles(self):
        self.manifest["assets"].append(dict(self.manifest["assets"][0]))
        self.write()
        with self.assertRaisesRegex(AuditError, "duplicate asset role"):
            audit_pack(self.path)

    def test_rejects_symlink_escape(self):
        outside = self.root.parent / (self.root.name + "-outside")
        outside.write_bytes(b"outside")
        link = self.root / "escaped.onnx"
        try:
            link.symlink_to(outside)
        except (OSError, NotImplementedError):
            self.skipTest("symlinks unavailable")
        self.manifest["assets"][0]["path"] = "escaped.onnx"
        self.manifest["assets"][0]["size_bytes"] = outside.stat().st_size
        self.manifest["assets"][0]["sha256"] = hashlib.sha256(outside.read_bytes()).hexdigest()
        self.write()
        with self.assertRaisesRegex(AuditError, "escapes model pack"):
            audit_pack(self.path)

    def test_rejects_unreviewed_license(self):
        self.manifest["license"]["model_license"] = "MIT"
        self.write()
        with self.assertRaisesRegex(AuditError, "CC-BY-4.0"):
            audit_pack(self.path)

    def test_rejects_unvalidated_release_flag(self):
        self.manifest["device_validation"] = "passed"
        self.write()
        with self.assertRaisesRegex(AuditError, "not_tested"):
            audit_pack(self.path)


if __name__ == "__main__":
    unittest.main()
