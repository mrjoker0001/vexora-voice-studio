import importlib.util
import math
import tempfile
import unittest
import wave
from array import array
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "tools" / "vox_dataset_audit.py"
SPEC = importlib.util.spec_from_file_location("vox_dataset_audit", SCRIPT)
AUDIT = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(AUDIT)


def write_wav(path: Path, samples, channels=1, rate=44100):
    with wave.open(str(path), "wb") as wav:
        wav.setnchannels(channels)
        wav.setsampwidth(2)
        wav.setframerate(rate)
        wav.writeframes(array("h", samples).tobytes())


class VoxDatasetAuditTests(unittest.TestCase):
    def test_clean_speech_like_signal_is_ok(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "clean.wav"
            samples = [int(9000 * math.sin(2 * math.pi * 220 * i / 44100)) for i in range(44100 * 4)]
            write_wav(path, samples)
            result = AUDIT.inspect(path)
            self.assertEqual(result["status"], "OK")
            self.assertEqual(result["channels"], 1)
            self.assertEqual(result["sample_width_bits"], 16)
            self.assertEqual(result["sample_rate_hz"], 44100)

    def test_long_recording_is_processed_across_chunks(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "long.wav"
            samples = [int(7000 * math.sin(2 * math.pi * 180 * i / 44100)) for i in range(AUDIT.CHUNK_FRAMES + (2 * 44100))]
            write_wav(path, samples)
            result = AUDIT.inspect(path)
            self.assertEqual(result["status"], "OK")
            self.assertGreater(result["duration_seconds"], 3.0)

    def test_truncated_pcm_is_an_error(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "truncated.wav"
            write_wav(path, [1000] * 44100 * 4)
            path.write_bytes(path.read_bytes()[:-200])
            result = AUDIT.inspect(path)
            self.assertEqual(result["status"], "ERROR")
            self.assertIn("Incomplete PCM data", result["notes"])

    def test_clipping_is_flagged_for_review(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "clipped.wav"
            write_wav(path, [32767] * 44100 * 4)
            result = AUDIT.inspect(path)
            self.assertEqual(result["status"], "REVIEW")
            self.assertIn("Possible clipping", result["notes"])

    def test_stereo_is_flagged_for_review(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "stereo.wav"
            write_wav(path, [1000, -1000] * 44100 * 2, channels=2)
            result = AUDIT.inspect(path)
            self.assertEqual(result["status"], "REVIEW")
            self.assertIn("Expected mono audio", result["notes"])

    def test_unreadable_file_is_error(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "broken.wav"
            path.write_bytes(b"not a wav")
            result = AUDIT.inspect(path)
            self.assertEqual(result["status"], "ERROR")


if __name__ == "__main__":
    unittest.main()
