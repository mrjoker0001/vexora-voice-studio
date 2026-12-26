#!/usr/bin/env python3
"""Consent-first WAV dataset quality audit for VEXORA VOX.

Standard-library only. Streams PCM in bounded chunks so long recordings do
not need to be loaded fully into memory. This script inspects audio metadata
and basic signal quality; it does not identify speakers, infer consent, or
train a model.
"""
from __future__ import annotations

import argparse
import array
import csv
import math
import sys
import wave
from pathlib import Path

SILENCE_THRESHOLD = 0.015
CLIP_THRESHOLD = 0.999
CHUNK_FRAMES = 65536


def inspect(path: Path) -> dict[str, object]:
    row: dict[str, object] = {
        "file": str(path),
        "status": "OK",
        "sample_rate_hz": "",
        "channels": "",
        "sample_width_bits": "",
        "duration_seconds": "",
        "rms_percent": "",
        "peak_percent": "",
        "silence_percent": "",
        "clipped_percent": "",
        "notes": "",
    }
    notes: list[str] = []
    try:
        with wave.open(str(path), "rb") as wav:
            channels = wav.getnchannels()
            width = wav.getsampwidth()
            rate = wav.getframerate()
            frames = wav.getnframes()
            compression = wav.getcomptype()
            row["sample_rate_hz"] = rate
            row["channels"] = channels
            row["sample_width_bits"] = width * 8
            row["duration_seconds"] = round(frames / rate, 3) if rate else 0

            if compression != "NONE":
                notes.append("Not uncompressed PCM")
            if channels != 1:
                notes.append("Expected mono audio")
            if width != 2:
                notes.append("Expected 16-bit PCM")
            if rate not in (44100, 48000):
                notes.append("Preferred 44100 or 48000 Hz source")
            if frames == 0:
                notes.append("Empty audio")
                row["status"] = "REVIEW"
            elif width == 2 and compression == "NONE":
                sample_count = 0
                silent_count = 0
                clipped_count = 0
                peak = 0
                sum_squares = 0.0
                scale = 32768.0

                while True:
                    raw = wav.readframes(CHUNK_FRAMES)
                    if not raw:
                        break
                    # A partial 16-bit sample indicates damaged PCM data.
                    if len(raw) % 2:
                        row["status"] = "ERROR"
                        notes.append("Truncated PCM sample data")
                        break
                    samples = array.array("h")
                    samples.frombytes(raw)
                    if sys.byteorder != "little":
                        samples.byteswap()
                    sample_count += len(samples)
                    for value in samples:
                        magnitude = abs(value)
                        if magnitude > peak:
                            peak = magnitude
                        normalized = value / scale
                        sum_squares += normalized * normalized
                        if magnitude / scale < SILENCE_THRESHOLD:
                            silent_count += 1
                        if magnitude / scale >= CLIP_THRESHOLD:
                            clipped_count += 1

                expected_samples = frames * channels
                if sample_count != expected_samples:
                    row["status"] = "ERROR"
                    notes.append(
                        f"Incomplete PCM data ({sample_count}/{expected_samples} samples)"
                    )
                if sample_count:
                    rms = math.sqrt(sum_squares / sample_count)
                    row["rms_percent"] = round(rms * 100, 2)
                    row["peak_percent"] = round(peak * 100 / scale, 2)
                    row["silence_percent"] = round(silent_count * 100 / sample_count, 2)
                    row["clipped_percent"] = round(clipped_count * 100 / sample_count, 4)
                    if peak / scale >= CLIP_THRESHOLD:
                        notes.append("Possible clipping")
                    if rms < 0.01:
                        notes.append("Very low overall level")
                    if silent_count / sample_count > 0.65:
                        notes.append("More than 65% near-silence")
                    if sample_count < rate * channels * 3:
                        notes.append("Shorter than 3 seconds")
            if notes and row["status"] == "OK":
                row["status"] = "REVIEW"
    except (wave.Error, OSError, EOFError) as exc:
        row["status"] = "ERROR"
        notes.append(f"Unreadable WAV: {exc}")
    row["notes"] = "; ".join(notes)
    return row


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path, help="Folder containing WAV files")
    parser.add_argument("--csv", type=Path, default=Path("vexora_vox_audio_audit.csv"))
    args = parser.parse_args()

    if not args.folder.is_dir():
        parser.error(f"Not a folder: {args.folder}")

    files = sorted(p for p in args.folder.rglob("*") if p.is_file() and p.suffix.lower() == ".wav")
    if not files:
        print("No WAV files found. Nothing was changed.")
        return 2

    rows = [inspect(p) for p in files]
    fields = list(rows[0].keys())
    with args.csv.open("w", newline="", encoding="utf-8-sig") as handle:
        writer = csv.DictWriter(handle, fieldnames=fields)
        writer.writeheader()
        writer.writerows(rows)

    ok = sum(row["status"] == "OK" for row in rows)
    review = sum(row["status"] == "REVIEW" for row in rows)
    errors = sum(row["status"] == "ERROR" for row in rows)
    print(f"Scanned: {len(rows)} | OK: {ok} | Review: {review} | Errors: {errors}")
    print(f"CSV report: {args.csv.resolve()}")
    print("Review flagged clips manually; metrics cannot judge voice naturalness or consent.")
    return 1 if errors else 0


if __name__ == "__main__":
    raise SystemExit(main())
