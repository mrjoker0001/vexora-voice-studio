#!/usr/bin/env python3
"""Export FACodec synthetic tensor snapshots from an Android app's private files."""
import json
import pathlib
import subprocess
import sys

PACKAGE = "com.kbsoftware.vexoravoicestudio.facadecpoc"
REMOTE = "files/facodec-tensor-snapshot"
EXPECTED_FILES = {
    "source_waveform_16k": ("FLOAT", "source_waveform_16k.f32le"),
    "reference_waveform_16k": ("FLOAT", "reference_waveform_16k.f32le"),
    "source_encoder_features": ("FLOAT", "source_encoder_features.f32le"),
    "source_mel_20": ("FLOAT", "source_mel_20.f32le"),
    "source_mel_aligned": ("FLOAT", "source_mel_aligned.f32le"),
    "source_vq_ids": ("INT64", "source_vq_ids.i64le"),
    "reference_encoder_features": ("FLOAT", "reference_encoder_features.f32le"),
    "reference_speaker_embedding": ("FLOAT", "reference_speaker_embedding.f32le"),
    "decoder_waveform": ("FLOAT", "decoder_waveform.f32le"),
}


def adb_read(path: str) -> bytes:
    result = subprocess.run(
        ["adb", "-s", "emulator-5554", "exec-out", "run-as", PACKAGE,
         "sh", "-c", 'cat "$1"', "snapshot-export",
         f"/data/user/0/{PACKAGE}/{REMOTE}/{path}"],
        check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
    )
    return result.stdout


def main() -> int:
    if len(sys.argv) != 2:
        raise SystemExit("usage: export_facodec_android_snapshot.py OUTPUT_DIR")
    output = pathlib.Path(sys.argv[1])
    output.mkdir(parents=True, exist_ok=True)
    manifest_bytes = adb_read("manifest.jsonl")
    manifest_text = manifest_bytes.decode("utf-8-sig")
    lines = [line.strip() for line in manifest_text.splitlines() if line.strip()]
    entries = []
    for number, line in enumerate(lines, start=1):
        try:
            entry = json.loads(line)
        except json.JSONDecodeError as error:
            preview = repr(line[:160])
            raise ValueError(
                f"Android snapshot manifest line {number} is not JSON: {preview}"
            ) from error
        if not isinstance(entry, dict):
            raise ValueError(f"Android snapshot manifest line {number} is not an object.")
        entries.append(entry)

    if len(entries) != len(EXPECTED_FILES):
        raise ValueError(
            f"Android snapshot has {len(entries)} manifest entries; "
            f"expected {len(EXPECTED_FILES)}."
        )
    names = [entry.get("name") for entry in entries]
    if len(set(names)) != len(names) or set(names) != set(EXPECTED_FILES):
        raise ValueError("Android snapshot manifest does not contain the exact nine unique tensor names.")

    (output / "manifest.jsonl").write_text(
        "\n".join(json.dumps(entry, separators=(",", ":")) for entry in entries) + "\n",
        encoding="utf-8",
    )
    for entry in entries:
        name = entry["name"]
        expected_dtype, expected_filename = EXPECTED_FILES[name]
        if entry.get("dtype") != expected_dtype or entry.get("file") != expected_filename:
            raise ValueError(f"Unexpected dtype or payload filename for {name}.")
        filename = entry["file"]
        if pathlib.PurePath(filename).name != filename:
            raise ValueError("Unsafe Android snapshot filename.")
        elements = entry.get("elements")
        if not isinstance(elements, int) or isinstance(elements, bool) or not 1 <= elements <= 10_000_000:
            raise ValueError(f"Invalid element count for {name}.")
        shape = entry.get("shape")
        if (not isinstance(shape, list) or not shape
                or any(not isinstance(dim, int) or isinstance(dim, bool) or dim < 1 for dim in shape)):
            raise ValueError(f"Invalid tensor shape for {name}.")
        count = 1
        for dim in shape:
            count *= dim
        if count != elements:
            raise ValueError(f"Shape/element-count mismatch for {name}.")
        payload = adb_read(filename)
        expected_bytes = elements * (8 if expected_dtype == "INT64" else 4)
        if len(payload) != expected_bytes:
            raise ValueError(
                f"Payload size mismatch for {filename}: {len(payload)} != {expected_bytes}"
            )
        (output / filename).write_bytes(payload)
        print(f"Exported {filename}: {len(payload)} bytes")
    print(f"Exported {len(entries)} verified synthetic tensors to {output}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
