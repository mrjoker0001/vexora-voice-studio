import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from tools import resolve_hf_snapshot


class ResolveHfSnapshotTests(unittest.TestCase):
    def setUp(self):
        self.commit = "a" * 40
        self.metadata = {
            "sha": self.commit,
            "siblings": [
                {"rfilename": path} for path in resolve_hf_snapshot.REQUIRED_FILES
            ],
        }

    @patch("tools.resolve_hf_snapshot.download_and_hash")
    @patch("tools.resolve_hf_snapshot.fetch_json")
    def test_resolves_commit_and_fingerprints_all_required_files(self, fetch, download):
        fetch.return_value = self.metadata
        download.side_effect = [(123 + i, f"{i:064x}") for i in range(5)]
        with tempfile.TemporaryDirectory() as tmp:
            report = resolve_hf_snapshot.build_report(
                "Henil1/indic-lekhan", "main", Path(tmp)
            )
        self.assertEqual(report["resolved_commit"], self.commit)
        self.assertEqual(
            [item["path"] for item in report["files"]],
            list(resolve_hf_snapshot.REQUIRED_FILES),
        )
        self.assertEqual([item["size_bytes"] for item in report["files"]], [123, 124, 125, 126, 127])
        self.assertEqual(len(report["files"][0]["sha256"]), 64)
        self.assertEqual(download.call_count, len(resolve_hf_snapshot.REQUIRED_FILES))

    @patch("tools.resolve_hf_snapshot.fetch_json")
    def test_rejects_unpinned_or_invalid_commit(self, fetch):
        fetch.return_value = {"sha": "main", "siblings": []}
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaisesRegex(RuntimeError, "full 40-character commit SHA"):
                resolve_hf_snapshot.build_report(
                    "Henil1/indic-lekhan", "main", Path(tmp)
                )

    @patch("tools.resolve_hf_snapshot.fetch_json")
    def test_rejects_missing_required_file(self, fetch):
        fetch.return_value = {
            "sha": self.commit,
            "siblings": [{"rfilename": path} for path in resolve_hf_snapshot.REQUIRED_FILES[:-1]],
        }
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaisesRegex(RuntimeError, "Required snapshot files are missing"):
                resolve_hf_snapshot.build_report(
                    "Henil1/indic-lekhan", "main", Path(tmp)
                )


if __name__ == "__main__":
    unittest.main()
