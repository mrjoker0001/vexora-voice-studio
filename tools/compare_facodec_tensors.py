#!/usr/bin/env python3
"""Compare Python FACodec reference tensors with Android synthetic tensor snapshots.

Default mode is diagnostic/report-only. --strict applies explicit FLOAT tolerances
and exact INT64 VQ-ID equality. Never use personal recordings for CI artifacts.
"""
from __future__ import annotations

import argparse
import json
from math import prod
from pathlib import Path
import sys

import numpy as np

FLOAT_TENSORS = {
    "source_waveform_16k",
    "reference_waveform_16k",
    "source_mel_20",
    "source_mel_aligned",
    "source_encoder_features",
    "reference_encoder_features",
    "reference_speaker_embedding",
    "decoder_waveform",
}
INT64_TENSORS = {"source_vq_ids"}


def load_android_snapshot(directory: Path) -> dict[str, tuple[str, tuple[int, ...], np.ndarray]]:
    manifest_path = directory / "manifest.jsonl"
    if not manifest_path.is_file():
        raise FileNotFoundError(f"Missing Android snapshot manifest: {manifest_path}")
    result = {}
    used_files = set()
    for line_number, line in enumerate(manifest_path.read_text(encoding="utf-8").splitlines(), 1):
        if not line.strip():
            continue
        try:
            entry = json.loads(line)
        except json.JSONDecodeError as error:
            raise ValueError(f"Invalid JSONL at line {line_number}: {error}") from error
        name = entry.get("name")
        dtype = entry.get("dtype")
        shape_value = entry.get("shape")
        filename = entry.get("file")
        if not isinstance(name, str) or name in result:
            raise ValueError(f"Invalid or duplicate Android tensor name at line {line_number}")
        if dtype not in {"FLOAT", "INT64"}:
            raise ValueError(f"Unsupported Android tensor dtype for {name}: {dtype}")
        if not isinstance(shape_value, list) or not shape_value or any(
            not isinstance(dim, int) or dim < 1 for dim in shape_value
        ):
            raise ValueError(f"Invalid tensor shape for {name}")
        expected_suffix = ".i64le" if dtype == "INT64" else ".f32le"
        if filename != name + expected_suffix or filename in used_files:
            raise ValueError(f"Unsafe, unexpected, or duplicate tensor filename for {name}")
        used_files.add(filename)
        path = directory / filename
        if not path.is_file():
            raise FileNotFoundError(f"Missing Android tensor payload: {path}")
        shape = tuple(shape_value)
        expected_elements = prod(shape)
        if expected_elements > 10_000_000:
            raise ValueError(f"Tensor exceeds the 10,000,000-element safety limit: {name}")
        if entry.get("elements") != expected_elements:
            raise ValueError(f"Element count mismatch in manifest for {name}")
        raw_dtype = "<f4" if dtype == "FLOAT" else "<i8"
        values = np.fromfile(path, dtype=raw_dtype)
        if values.size != expected_elements:
            raise ValueError(f"Payload length mismatch for {name}: {values.size} != {expected_elements}")
        if dtype == "FLOAT" and not np.isfinite(values).all():
            raise ValueError(f"Non-finite Android tensor values: {name}")
        result[name] = (dtype, shape, values.reshape(shape))
    return result


def compare(reference_path: Path, android_dir: Path, abs_tol: float, rel_tol: float) -> dict:
    android = load_android_snapshot(android_dir)
    with np.load(reference_path, allow_pickle=False) as archive:
        reference_names = set(archive.files)
        expected_names = FLOAT_TENSORS | INT64_TENSORS
        if reference_names != expected_names:
            raise ValueError(
                f"Unexpected Python reference tensor names; missing={sorted(expected_names-reference_names)}, "
                f"extra={sorted(reference_names-expected_names)}"
            )
        if set(android) != expected_names:
            raise ValueError(
                f"Unexpected Android tensor names; missing={sorted(expected_names-set(android))}, "
                f"extra={sorted(set(android)-expected_names)}"
            )
        rows = []
        for name in sorted(expected_names):
            ref = np.asarray(archive[name])
            dtype, shape, actual = android[name]
            expected_dtype = "INT64" if name in INT64_TENSORS else "FLOAT"
            if dtype != expected_dtype:
                raise ValueError(f"Dtype mismatch for {name}: Android={dtype}, expected={expected_dtype}")
            if tuple(ref.shape) != shape:
                raise ValueError(f"Shape mismatch for {name}: Python={ref.shape}, Android={shape}")
            expected_kind, expected_itemsize = ("i", 8) if name in INT64_TENSORS else ("f", 4)
            if ref.dtype.kind != expected_kind or ref.dtype.itemsize != expected_itemsize:
                expected_label = "int64" if name in INT64_TENSORS else "float32"
                raise ValueError(
                    f"Python reference dtype mismatch for {name}: "
                    f"got {ref.dtype}, expected {expected_label}"
                )
            if name in FLOAT_TENSORS and not np.isfinite(ref).all():
                raise ValueError(f"Non-finite Python reference tensor values: {name}")
            if name in INT64_TENSORS:
                exact = bool(np.array_equal(ref, actual))
                rows.append({
                    "name": name, "dtype": dtype, "shape": list(shape),
                    "exact_match": exact, "mismatched_elements": int(np.count_nonzero(ref != actual)),
                    "elements": int(ref.size),
                })
            else:
                diff = actual.astype(np.float64) - ref.astype(np.float64)
                abs_diff = np.abs(diff)
                denominator = np.maximum(np.abs(ref.astype(np.float64)), 1.0e-12)
                rows.append({
                    "name": name, "dtype": dtype, "shape": list(shape),
                    "max_abs_error": float(abs_diff.max(initial=0.0)),
                    "rms_error": float(np.sqrt(np.mean(diff * diff))),
                    "max_relative_error": float((abs_diff / denominator).max(initial=0.0)),
                    "allclose": bool(np.allclose(actual, ref, atol=abs_tol, rtol=rel_tol)),
                    "elements": int(ref.size),
                })
    strict_pass = all(
        row.get("exact_match", row.get("allclose", False)) for row in rows
    )
    return {
        "format": "vexora-facodec-tensor-comparison-v1",
        "reference": str(reference_path),
        "android_snapshot": str(android_dir),
        "float_atol": abs_tol,
        "float_rtol": rel_tol,
        "mode": "tolerance_evaluation_report_only",
        "strict_pass": strict_pass,
        "note": "Synthetic fixtures only; numerical parity is not speech-quality or Pakistani Urdu validation.",
        "tensors": rows,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--reference-npz", type=Path, required=True)
    parser.add_argument("--android-snapshot-dir", type=Path, required=True)
    parser.add_argument("--report-json", type=Path)
    parser.add_argument("--atol", type=float, default=1.0e-4)
    parser.add_argument("--rtol", type=float, default=1.0e-4)
    parser.add_argument("--strict", action="store_true", help="Exit nonzero if FLOAT tolerance or exact INT64 comparison fails.")
    args = parser.parse_args()
    if args.atol < 0 or args.rtol < 0:
        parser.error("Tolerances must be non-negative.")
    try:
        report = compare(args.reference_npz, args.android_snapshot_dir, args.atol, args.rtol)
    except (OSError, ValueError) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        return 2
    rendered = json.dumps(report, indent=2, sort_keys=True) + "\n"
    print(rendered, end="")
    if args.report_json:
        args.report_json.parent.mkdir(parents=True, exist_ok=True)
        args.report_json.write_text(rendered, encoding="utf-8")
    return 1 if args.strict and not report["strict_pass"] else 0


if __name__ == "__main__":
    raise SystemExit(main())
