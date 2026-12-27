#!/usr/bin/env python3
"""Probe ONNX Runtime CPU session creation for the pinned FACodec Q8 graphs.

This does not run inference or certify Android/device compatibility. Failures are
recorded per graph so the inspection artifact remains available for diagnosis.
"""
import json
import sys
from pathlib import Path

GRAPH_FILES = (
    "facodec_encoder_q8.onnx",
    "facodec_timbre_q8.onnx",
    "facodec_quantize_q8.onnx",
    "facodec_decoder_q8.onnx",
)


def main() -> int:
    if len(sys.argv) != 2:
        print("Usage: facodec_ort_session_probe.py MODEL_PACK_DIR", file=sys.stderr)
        return 2
    root = Path(sys.argv[1]).resolve()
    try:
        import onnxruntime as ort
    except ImportError:
        print("onnxruntime is required for this probe", file=sys.stderr)
        return 2

    results = []
    for filename in GRAPH_FILES:
        path = root / filename
        if not path.is_file():
            results.append({"graph": filename, "status": "missing"})
            continue
        try:
            session = ort.InferenceSession(
                str(path), providers=["CPUExecutionProvider"]
            )
            results.append({
                "graph": filename,
                "status": "session_created",
                "inputs": [item.name for item in session.get_inputs()],
                "outputs": [item.name for item in session.get_outputs()],
            })
            del session
        except Exception as error:
            results.append({
                "graph": filename,
                "status": "session_failed",
                "error": f"{type(error).__name__}: {error}"[:2000],
            })

    report = {
        "onnxruntime_version": ort.__version__,
        "provider": "CPUExecutionProvider",
        "test": "session_creation_only_no_inference",
        "graphs": results,
        "all_sessions_created": all(
            item["status"] == "session_created" for item in results
        ),
        "android_device_validation": "not_tested",
    }
    output = root / "runtime-session-probe.json"
    output.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    for item in results:
        print(f"{item['graph']}: {item['status']}")
        if "error" in item:
            print(item["error"])
    print(f"Runtime probe report: {output}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
