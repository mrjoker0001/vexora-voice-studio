#!/usr/bin/env python3
"""Export FACodec synthetic tensor snapshots from an Android app's private files."""
import json
import pathlib
import subprocess
import sys

PACKAGE = "com.kbsoftware.vexoravoicestudio.facodecpoc"
REMOTE = "files/facodec-tensor-snapshot"
EXPECTED = {
    "source_waveform", "reference_waveform", "source_encoder_features",
    "source_mel", "aligned_mel", "source_vq_ids",
    "reference_encoder_features", "reference_speaker_embedding", "decoder_waveform",
}


def adb_read(path: str) -> bytes:
    result = subprocess.run(
        ["adb", "-s", "emulator-5554", "exec-out", "run-as", PACKAGE,
         "cat", f"{REMOTE}/{path}"],
        check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
    )
    return result.stdout


def main() -> int:
    if len(sys.argv) != 2:
        raise SystemExit("usage: export_facodec_android_snapshot.py OUTPUT_DIR")
    output = pathlib.Path(sys.argv[1])
    output.mkdir(parents=True, exist_ok=True)
    manifest_bytes = adb_read("manifest.jsonl")
    entries = [json.loads(line) for line in manifest_bytes.decode("utf-8").splitlines() if line]
    if len(entries) != len(EXPECTED) or {entry.get("name") for entry in entries} != EXPECTED:
        raise ValueError("Android snapshot manifest does not contain the exact nine expected tensors.")
    (output / "manifest.jsonl").write_bytes(manifest_bytes)
    for entry in entries:
        filename = entry.get("file")
        if not isinstance(filename, str) or pathlib.PurePath(filename).name != filename:
            raise ValueError("Unsafe Android snapshot filename.")
        if filename not in {f"{name}.f32le" for name in EXPECTED} | {"source_vq_ids.i64le"}:
            raise ValueError(f"Unexpected Android snapshot payload: {filename}")
        payload = adb_read(filename)
        expected_bytes = int(entry["elements"]) * (8 if entry["dtype"] == "INT64" else 4)
        if len(payload) != expected_bytes:
            raise ValueError(f"Payload size mismatch for {filename}: {len(payload)} != {expected_bytes}")
        (output / filename).write_bytes(payload)
        print(f"Exported {filename}: {len(payload)} bytes")
    print(f"Exported {len(entries)} verified synthetic tensors to {output}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
