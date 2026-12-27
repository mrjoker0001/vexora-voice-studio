import hashlib, json, tempfile, unittest
from pathlib import Path
from tools.vc_model_audit import audit_manifest

class VoiceConversionManifestAuditTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        assets = {"content.bin": b"content encoder fixture", "voice.bin": b"voice model fixture", "vocoder.bin": b"vocoder fixture"}
        for name, content in assets.items():
            (self.root / name).write_bytes(content)
        roles = ["content_encoder", "voice_model", "vocoder"]
        self.manifest = {
            "schema_version": 1, "model_id": "fixture/urdu-vc", "revision": "immutable-test-revision",
            "task": "speech_to_speech_voice_conversion", "languages": ["ur-PK"],
            "source_url": "https://example.org/model", "code_license": "MIT", "weights_license": "CC-BY-4.0",
            "target_voice": {"voice_id": "original-urdu-female-01", "description": "Fictional synthetic Pakistani Urdu feminine voice",
                "provenance": "Original commissioned synthetic voice", "rights_basis": "original_synthetic_voice"},
            "assets": [{"role": role, "path": name, "bytes": len(content), "sha256": hashlib.sha256(content).hexdigest()}
                for role, (name, content) in zip(roles, assets.items())],
            "device_validation": {"status": "not_tested"}}
        self.path = self.root / "manifest.json"
        self.write()

    def tearDown(self):
        self.temp.cleanup()

    def write(self):
        self.path.write_text(json.dumps(self.manifest), encoding="utf-8")

    def test_valid_research_pack_passes(self):
        self.assertEqual(audit_manifest(self.path), [])

    def test_architecture_specific_facodec_asset_roles_pass(self):
        roles = ["content_encoder", "timbre_encoder", "prosody_quantizer", "waveform_decoder"]
        self.manifest["required_asset_roles"] = roles
        for asset, role in zip(self.manifest["assets"], roles[:3]):
            asset["role"] = role
        decoder = b"waveform decoder fixture"
        (self.root / "decoder.bin").write_bytes(decoder)
        self.manifest["assets"].append({"role": "waveform_decoder", "path": "decoder.bin", "bytes": len(decoder), "sha256": hashlib.sha256(decoder).hexdigest()})
        self.write()
        self.assertEqual(audit_manifest(self.path), [])

    def test_architecture_specific_required_role_is_enforced(self):
        self.manifest["required_asset_roles"] = ["content_encoder", "timbre_encoder", "prosody_quantizer", "waveform_decoder"]
        self.manifest["assets"][1]["role"] = "voice_model"
        self.write()
        self.assertTrue(any("timbre_encoder" in e for e in audit_manifest(self.path)))

    def test_tts_task_is_rejected(self):
        self.manifest["task"] = "text_to_speech"; self.write()
        self.assertTrue(any("TTS is not VC" in e for e in audit_manifest(self.path)))

    def test_pakistani_urdu_is_required(self):
        self.manifest["languages"] = ["ur"]; self.write()
        self.assertTrue(any("ur-PK" in e for e in audit_manifest(self.path)))

    def test_modified_asset_fails_hash(self):
        target = self.root / "voice.bin"
        original = target.read_bytes()
        target.write_bytes(bytes([original[0] ^ 1]) + original[1:])
        self.assertTrue(any("SHA-256 mismatch" in e for e in audit_manifest(self.path)))

    def test_missing_asset_is_rejected(self):
        (self.root / "vocoder.bin").unlink()
        self.assertTrue(any("file is missing" in e for e in audit_manifest(self.path)))

    def test_path_traversal_is_rejected(self):
        self.manifest["assets"][0]["path"] = "../outside.bin"; self.write()
        self.assertTrue(any("must remain inside" in e or "must not escape" in e for e in audit_manifest(self.path)))

    def test_unapproved_voice_rights_basis_is_rejected(self):
        self.manifest["target_voice"]["rights_basis"] = "public_video"; self.write()
        self.assertTrue(any("rights_basis" in e for e in audit_manifest(self.path)))

    def test_duplicate_asset_roles_are_rejected(self):
        self.manifest["assets"][1]["role"] = self.manifest["assets"][0]["role"]
        self.write()
        self.assertTrue(any("role is duplicated" in e for e in audit_manifest(self.path)))

    def test_symlink_escape_is_rejected(self):
        with tempfile.TemporaryDirectory() as outside:
            outside_file = Path(outside) / "outside.bin"
            outside_file.write_bytes(b"external asset")
            link = self.root / "escape.bin"
            link.symlink_to(outside_file)
            self.manifest["assets"][0]["path"] = "escape.bin"
            self.manifest["assets"][0]["bytes"] = len(b"external asset")
            self.manifest["assets"][0]["sha256"] = hashlib.sha256(b"external asset").hexdigest()
            self.write()
            self.assertTrue(any("remain inside" in e for e in audit_manifest(self.path)))

    def test_release_gate_requires_device_validation(self):
        self.assertTrue(any("device validation has not passed" in e for e in audit_manifest(self.path, True)))

    def test_passed_validation_requires_evidence(self):
        self.manifest["device_validation"] = {"status": "passed"}; self.write()
        self.assertTrue(any("device_validation.device is required" in e for e in audit_manifest(self.path, True)))

if __name__ == "__main__":
    unittest.main()
