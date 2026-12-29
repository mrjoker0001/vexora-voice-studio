import json
import tempfile
import unittest
from pathlib import Path

import numpy as np

from tools.compare_facodec_tensors import FLOAT_TENSORS, INT64_TENSORS, compare


class FacodecTensorCompareTests(unittest.TestCase):
    def write_fixture(self, root: Path, changed_vq=False, changed_float=False):
        snapshot = root / "android"
        snapshot.mkdir()
        tensors = {}
        entries = []
        for name in sorted(FLOAT_TENSORS):
            value = np.asarray([0.25, -0.5, 0.75], dtype=np.float32)
            tensors[name] = value
            actual = value.copy()
            if changed_float and name == "decoder_waveform":
                actual[0] += 0.02
            filename = name + ".f32le"
            actual.astype("<f4").tofile(snapshot / filename)
            entries.append({
                "name": name, "dtype": "FLOAT", "shape": [3],
                "elements": 3, "file": filename,
            })
        for name in sorted(INT64_TENSORS):
            value = np.asarray([1, 2, 3], dtype=np.int64)
            tensors[name] = value
            actual = value.copy()
            if changed_vq:
                actual[1] = 9
            filename = name + ".i64le"
            actual.astype("<i8").tofile(snapshot / filename)
            entries.append({
                "name": name, "dtype": "INT64", "shape": [3],
                "elements": 3, "file": filename,
            })
        (snapshot / "manifest.jsonl").write_text(
            "".join(json.dumps(entry) + "\n" for entry in entries),
            encoding="utf-8",
        )
        reference = root / "reference.npz"
        np.savez(reference, **tensors)
        return reference, snapshot

    def test_identical_float_and_int64_tensors_pass_strict(self):
        with tempfile.TemporaryDirectory() as tmp:
            reference, snapshot = self.write_fixture(Path(tmp))
            report = compare(reference, snapshot, 1e-4, 1e-4)
            self.assertTrue(report["strict_pass"])
            self.assertEqual(len(report["tensors"]), 9)

    def test_float_difference_is_reported_without_hiding_error(self):
        with tempfile.TemporaryDirectory() as tmp:
            reference, snapshot = self.write_fixture(Path(tmp), changed_float=True)
            report = compare(reference, snapshot, 1e-4, 1e-4)
            self.assertFalse(report["strict_pass"])
            row = next(item for item in report["tensors"] if item["name"] == "decoder_waveform")
            self.assertGreater(row["max_abs_error"], 0.01)
            self.assertFalse(row["allclose"])

    def test_vq_ids_require_exact_equality(self):
        with tempfile.TemporaryDirectory() as tmp:
            reference, snapshot = self.write_fixture(Path(tmp), changed_vq=True)
            report = compare(reference, snapshot, 1e-4, 1e-4)
            self.assertFalse(report["strict_pass"])
            row = next(item for item in report["tensors"] if item["name"] == "source_vq_ids")
            self.assertFalse(row["exact_match"])
            self.assertEqual(row["mismatched_elements"], 1)

    def test_shape_mismatch_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            reference, snapshot = self.write_fixture(Path(tmp))
            manifest = snapshot / "manifest.jsonl"
            entries = [json.loads(line) for line in manifest.read_text().splitlines()]
            entries[0]["shape"] = [1, 3]
            manifest.write_text("".join(json.dumps(x) + "\n" for x in entries))
            with self.assertRaisesRegex(ValueError, "Shape mismatch"):
                compare(reference, snapshot, 1e-4, 1e-4)

    def test_python_reference_dtype_is_validated(self):
        with tempfile.TemporaryDirectory() as tmp:
            reference, snapshot = self.write_fixture(Path(tmp))
            with np.load(reference) as archive:
                tensors = {name: archive[name] for name in archive.files}
            tensors["decoder_waveform"] = tensors["decoder_waveform"].astype(np.float64)
            np.savez(reference, **tensors)
            with self.assertRaisesRegex(ValueError, "Python reference dtype mismatch"):
                compare(reference, snapshot, 1e-4, 1e-4)

    def test_oversized_shape_is_rejected_without_integer_overflow(self):
        with tempfile.TemporaryDirectory() as tmp:
            reference, snapshot = self.write_fixture(Path(tmp))
            manifest = snapshot / "manifest.jsonl"
            entries = [json.loads(line) for line in manifest.read_text().splitlines()]
            entries[0]["shape"] = [2147483647, 2147483647]
            entries[0]["elements"] = 4611686014132420609
            manifest.write_text("".join(json.dumps(x) + "\\n" for x in entries))
            with self.assertRaisesRegex(ValueError, "10,000,000-element safety limit"):
                compare(reference, snapshot, 1e-4, 1e-4)

    def test_tensor_payload_filename_must_match_name_and_dtype(self):
        with tempfile.TemporaryDirectory() as tmp:
            reference, snapshot = self.write_fixture(Path(tmp))
            manifest = snapshot / "manifest.jsonl"
            entries = [json.loads(line) for line in manifest.read_text().splitlines()]
            entries[0]["file"] = "../outside.f32le"
            manifest.write_text("".join(json.dumps(x) + "\\n" for x in entries))
            with self.assertRaisesRegex(ValueError, "Unsafe, unexpected, or duplicate"):
                compare(reference, snapshot, 1e-4, 1e-4)

    def test_missing_payload_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            reference, snapshot = self.write_fixture(Path(tmp))
            (snapshot / "source_vq_ids.i64le").unlink()
            with self.assertRaisesRegex(FileNotFoundError, "Missing Android tensor payload"):
                compare(reference, snapshot, 1e-4, 1e-4)


if __name__ == "__main__":
    unittest.main()
