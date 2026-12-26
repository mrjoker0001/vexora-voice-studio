import json
import re
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
MANIFEST = ROOT / "examples/urdu-asr-pack/manifest.template.json"
INSTALLER = ROOT / (
    "poc/urdu-asr-android/app/src/main/java/com/kbsoftware/"
    "vexoravoicestudio/asrpoc/IndicLekhanModelInstaller.java"
)


class AndroidModelInstallerMetadataTests(unittest.TestCase):
    def test_installer_matches_audited_manifest(self):
        manifest = json.loads(MANIFEST.read_text(encoding="utf-8"))
        source = INSTALLER.read_text(encoding="utf-8")
        self.assertIn(manifest["model_revision"], source)
        for asset in manifest["assets"]:
            with self.subTest(asset=asset["path"]):
                self.assertIn(asset["sha256"], source)
                self.assertRegex(
                    source,
                    rf'new Asset\("{re.escape(asset["path"])}",\s*'
                    rf'{asset["size_bytes"]}L,',
                )

    def test_installer_is_explicit_and_wifi_gated(self):
        activity = (
            ROOT / "poc/urdu-asr-android/app/src/main/java/com/kbsoftware/"
            "vexoravoicestudio/asrpoc/MainActivity.java"
        ).read_text(encoding="utf-8")
        self.assertIn("TRANSPORT_WIFI", activity)
        self.assertIn("beginModelDownload()", activity)
        self.assertIn("Download verified model (Wi-Fi only)", activity)

    def test_manifest_is_not_marked_device_validated(self):
        manifest = json.loads(MANIFEST.read_text(encoding="utf-8"))
        self.assertEqual(manifest["device_validation"], "not_tested")


if __name__ == "__main__":
    unittest.main()
