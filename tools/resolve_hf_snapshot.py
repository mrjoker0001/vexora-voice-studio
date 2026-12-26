#!/usr/bin/env python3
"""Resolve and fingerprint a pinned Hugging Face model snapshot.

Downloads only the explicitly listed files, follows the immutable commit SHA,
and writes a JSON report with exact byte sizes and SHA-256 digests.
No model is added to the repository or application APK.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

MODEL_ID = "Henil1/indic-lekhan"
REQUIRED_FILES = (
    "640ms/encoder.int8.onnx",
    "640ms/decoder.int8.onnx",
    "640ms/joiner-ur.int8.onnx",
    "640ms/tokens.txt",
    "bpe.model",
)
COMMIT_RE = re.compile(r"^[0-9a-f]{40}$")


def fetch_json(url: str) -> dict:
    request = urllib.request.Request(
        url, headers={"User-Agent": "VEXORA-Voice-Studio-model-audit/1.0"}
    )
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.loads(response.read().decode("utf-8"))


def download_and_hash(url: str, destination: Path) -> tuple[int, str]:
    request = urllib.request.Request(
        url, headers={"User-Agent": "VEXORA-Voice-Studio-model-audit/1.0"}
    )
    digest = hashlib.sha256()
    total = 0
    destination.parent.mkdir(parents=True, exist_ok=True)
    with urllib.request.urlopen(request, timeout=180) as response:
        with destination.open("wb") as output:
            while True:
                chunk = response.read(1024 * 1024)
                if not chunk:
                    break
                output.write(chunk)
                digest.update(chunk)
                total += len(chunk)
    if total == 0:
        destination.unlink(missing_ok=True)
        raise RuntimeError(f"Downloaded empty file: {url}")
    return total, digest.hexdigest()


def build_report(model_id: str, revision: str, output_dir: Path) -> dict:
    encoded_id = urllib.parse.quote(model_id, safe="/")
    encoded_revision = urllib.parse.quote(revision, safe="")
    metadata_url = (
        f"https://huggingface.co/api/models/{encoded_id}/revision/"
        f"{encoded_revision}?blobs=true"
    )
    metadata = fetch_json(metadata_url)
    commit = metadata.get("sha")
    if not isinstance(commit, str) or not COMMIT_RE.fullmatch(commit):
        raise RuntimeError("Hugging Face did not return a full 40-character commit SHA")

    available = {item.get("rfilename") for item in metadata.get("siblings", [])}
    missing = sorted(set(REQUIRED_FILES) - available)
    if missing:
        raise RuntimeError("Required snapshot files are missing: " + ", ".join(missing))

    files = []
    for relative_path in REQUIRED_FILES:
        encoded_path = urllib.parse.quote(relative_path, safe="/")
        url = (
            f"https://huggingface.co/{encoded_id}/resolve/{commit}/"
            f"{encoded_path}?download=true"
        )
        size, sha256 = download_and_hash(url, output_dir / relative_path)
        files.append({"path": relative_path, "size_bytes": size, "sha256": sha256})

    return {
        "schema_version": 1,
        "model_id": model_id,
        "requested_revision": revision,
        "resolved_commit": commit,
        "source": "https://huggingface.co/" + model_id,
        "files": files,
        "note": (
            "Fingerprint report only. Review model/data licenses and attribution; "
            "pass the files through the VEXORA model-pack auditor before import."
        ),
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--model-id", default=MODEL_ID)
    parser.add_argument("--revision", default="main")
    parser.add_argument("--output-dir", type=Path, default=Path("model-snapshot"))
    parser.add_argument("--output-json", type=Path, default=Path("model-snapshot-report.json"))
    args = parser.parse_args()
    try:
        report = build_report(args.model_id, args.revision, args.output_dir)
        args.output_json.parent.mkdir(parents=True, exist_ok=True)
        args.output_json.write_text(
            json.dumps(report, indent=2, ensure_ascii=False) + "\n",
            encoding="utf-8",
        )
        print(json.dumps(report, indent=2, ensure_ascii=False))
        return 0
    except (urllib.error.URLError, TimeoutError, OSError, ValueError, RuntimeError) as exc:
        print(f"MODEL SNAPSHOT AUDIT FAILED: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
