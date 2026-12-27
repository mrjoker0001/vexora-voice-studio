#!/usr/bin/env python3
"""Fetch and inspect the four pinned FACodec Q8 ONNX graphs.

Downloads only the four allowlisted files from one immutable Hugging Face
revision, hashes the downloaded bytes, inspects ONNX metadata with ONNX Runtime,
and writes a completed model-pack manifest plus an inspection report.
No audio is processed and no model inference is run.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import subprocess
import sys
import urllib.parse
import urllib.request
from pathlib import Path

MODEL_ID = "OpenVoiceOS-Model-Exports/facodec"
REVISION = "14d48bc77685c763692015f4518007d30eb4bcb1"
MAX_FILE_BYTES = 80 * 1024 * 1024
ASSETS = (
    ("content_encoder", "facodec_encoder_q8.onnx"),
    ("timbre_encoder", "facodec_timbre_q8.onnx"),
    ("prosody_quantizer", "facodec_quantize_q8.onnx"),
    ("waveform_decoder", "facodec_decoder_q8.onnx"),
)
CONTRACTS = {
    "content_encoder": (
        {"wav": ("FLOAT", (1, 1, -1), (0,))},
        "FLOAT", (1, 256, -1), (0,),
    ),
    "timbre_encoder": (
        {"enc_feats": ("FLOAT", (1, 256, -1), (0,))},
        "FLOAT", (1, 256), (0,),
    ),
    "prosody_quantizer": (
        {
            "enc_feats": ("FLOAT", (1, 256, -1), (0,)),
            "mel_20": ("FLOAT", (1, 20, -1), (0,)),
        },
        "INT64", (6, 1, -1), (1,),
    ),
    "waveform_decoder": (
        {
            "vq_ids": ("INT64", (6, 1, -1), (1,)),
            "spk_embs": ("FLOAT", (1, 256), (0,)),
        },
        "FLOAT", (1, 1, -1), (0,),
    ),
}


def _host_allowed(url: str) -> bool:
    parsed = urllib.parse.urlparse(url)
    host = (parsed.hostname or "").lower()
    return parsed.scheme == "https" and (
        host == "huggingface.co"
        or host.endswith(".huggingface.co")
        or host == "hf.co"
        or host.endswith(".hf.co")
    )


def validate_graph(role: str, inputs: list[dict], outputs: list[dict]) -> None:
    """Fail closed if real ONNX metadata differs from the documented contract."""
    if role not in CONTRACTS:
        raise ValueError(f"Unknown FACodec graph role: {role}")
    expected_inputs, expected_output_type, expected_output_shape, output_batch_axes = CONTRACTS[role]
    actual_inputs = {node["name"]: node for node in inputs}
    if len(actual_inputs) != len(inputs) or set(actual_inputs) != set(expected_inputs):
        raise ValueError(
            f"{role}: expected inputs {sorted(expected_inputs)}, "
            f"got {[node.get('name') for node in inputs]}"
        )

    def check_node(node: dict, expected_type: str, expected_shape: tuple,
                   label: str, dynamic_batch_axes: tuple) -> None:
        if node.get("type") != expected_type:
            raise ValueError(f"{role}: {label} type must be {expected_type}, got {node.get('type')}")
        shape = node.get("shape")
        if not isinstance(shape, list) or len(shape) != len(expected_shape):
            raise ValueError(f"{role}: {label} rank mismatch")
        for axis, (actual, expected) in enumerate(zip(shape, expected_shape)):
            if expected == -1:
                if actual == 0:
                    raise ValueError(f"{role}: {label} dynamic dimension {axis} cannot be zero")
            elif actual != expected:
                is_symbolic_batch = axis in dynamic_batch_axes and (
                    actual is None or isinstance(actual, str) or actual == -1
                )
                if not is_symbolic_batch:
                    raise ValueError(
                        f"{role}: {label} dimension {axis} must be {expected}, got {actual}"
                    )

    for name, (dtype, shape, batch_axes) in expected_inputs.items():
        check_node(actual_inputs[name], dtype, shape, f"input {name}", batch_axes)
    if len(outputs) != 1:
        raise ValueError(f"{role}: expected exactly one output, got {len(outputs)}")
    check_node(outputs[0], expected_output_type, expected_output_shape,
               "output", output_batch_axes)


def _download(url: str, destination: Path) -> tuple[int, str]:
    request = urllib.request.Request(
        url, headers={"User-Agent": "VEXORA-FACodec-Model-Audit/1.0"}
    )
    temporary = destination.with_name(destination.name + ".part")
    digest = hashlib.sha256()
    total = 0
    try:
        with urllib.request.urlopen(request, timeout=90) as response:
            final_url = response.geturl()
            if not _host_allowed(final_url):
                raise ValueError(f"Download redirected to an unapproved host: {final_url}")
            length_header = response.headers.get("Content-Length")
            if length_header:
                declared = int(length_header)
                if declared <= 0 or declared > MAX_FILE_BYTES:
                    raise ValueError(f"Invalid or excessive model file size: {declared}")
            with temporary.open("wb") as handle:
                while True:
                    chunk = response.read(1024 * 1024)
                    if not chunk:
                        break
                    total += len(chunk)
                    if total > MAX_FILE_BYTES:
                        raise ValueError("Model file exceeds the 80 MiB safety limit")
                    digest.update(chunk)
                    handle.write(chunk)
        if total <= 1024:
            raise ValueError(f"Downloaded model file is unexpectedly small: {total} bytes")
        if length_header and total != int(length_header):
            raise ValueError(f"Content-Length mismatch: expected {length_header}, got {total}")
        temporary.replace(destination)
        return total, digest.hexdigest()
    except Exception:
        temporary.unlink(missing_ok=True)
        raise


def _onnx_value_metadata(value_info, onnx_module) -> dict:
    if not value_info.type.HasField("tensor_type"):
        raise ValueError(f"{value_info.name}: expected a tensor value")
    tensor_type = value_info.type.tensor_type
    dtype = onnx_module.TensorProto.DataType.Name(tensor_type.elem_type)
    shape = []
    for dimension in tensor_type.shape.dim:
        if dimension.HasField("dim_value"):
            shape.append(int(dimension.dim_value))
        elif dimension.HasField("dim_param"):
            shape.append(dimension.dim_param)
        else:
            shape.append(None)
    return {"name": value_info.name, "type": dtype, "shape": shape}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output-dir", type=Path, default=Path("facodec-pack"))
    parser.add_argument(
        "--template",
        type=Path,
        default=Path("examples/facodec-model-pack/manifest.template.json"),
    )
    parser.add_argument(
        "--audit-tool", type=Path, default=Path("tools/vc_model_audit.py")
    )
    args = parser.parse_args()

    try:
        import onnx
    except ImportError:
        print("Install the pinned onnx package before running this tool.", file=sys.stderr)
        return 2

    root = Path.cwd()
    output_dir = args.output_dir.resolve()
    output_dir.mkdir(parents=True, exist_ok=True)
    template_path = (root / args.template).resolve()
    audit_tool = (root / args.audit_tool).resolve()
    manifest = json.loads(template_path.read_text(encoding="utf-8"))
    if manifest.get("model_id") != MODEL_ID or manifest.get("revision") != REVISION:
        raise SystemExit("Manifest template does not match the pinned FACodec source revision")

    report = {
        "model_id": MODEL_ID,
        "revision": REVISION,
        "onnx_version": onnx.__version__,
        "graphs": [],
        "note": "Graph metadata inspection only; no audio inference or device validation.",
    }
    asset_entries = []
    for role, filename in ASSETS:
        url = f"https://huggingface.co/{MODEL_ID}/resolve/{REVISION}/{filename}?download=true"
        destination = output_dir / filename
        size, sha256 = _download(url, destination)
        model = onnx.load_model(str(destination), load_external_data=False)
        if any(tensor.data_location == onnx.TensorProto.EXTERNAL for tensor in model.graph.initializer):
            raise ValueError(f"{filename}: external tensor data is not supported by this pack inspector")
        initializer_names = {tensor.name for tensor in model.graph.initializer}
        inputs = [
            _onnx_value_metadata(node, onnx)
            for node in model.graph.input
            if node.name not in initializer_names
        ]
        outputs = [_onnx_value_metadata(node, onnx) for node in model.graph.output]
        validate_graph(role, inputs, outputs)
        op_counts = {}
        for node in model.graph.node:
            op_counts[node.op_type] = op_counts.get(node.op_type, 0) + 1
        asset_entries.append({
            "role": role,
            "path": filename,
            "bytes": size,
            "sha256": sha256,
        })
        report["graphs"].append({
            "role": role,
            "filename": filename,
            "bytes": size,
            "sha256": sha256,
            "inputs": inputs,
            "outputs": outputs,
            "contract": "PASS",
            "operator_counts": dict(sorted(op_counts.items())),
        })
        print(f"PASS {role}: {size} bytes sha256={sha256}")

    manifest["assets"] = asset_entries
    manifest_path = output_dir / "manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    report_path = output_dir / "graph-inspection-report.json"
    report_path.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")

    result = subprocess.run(
        [sys.executable, str(audit_tool), str(manifest_path)],
        cwd=root, check=False,
    )
    if result.returncode:
        return result.returncode
    print(f"Model pack and graph report written to: {output_dir}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
