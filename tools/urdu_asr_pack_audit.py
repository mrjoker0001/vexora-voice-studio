#!/usr/bin/env python3
"""Audit a locally downloaded Urdu ASR model pack before app import.

The audit is metadata/integrity validation only. It does not load ONNX graphs,
run recognition, establish dataset consent, or prove Urdu accuracy.
"""
import argparse
import hashlib
import json
import re
from pathlib import Path, PurePosixPath

REQUIRED_ROLES = {"encoder", "decoder", "urdu_joiner", "tokens", "bpe"}
SHA256_RE = re.compile(r"^[0-9a-f]{64}$")


class AuditError(ValueError):
    pass


def fail(message):
    raise AuditError(message)


def safe_asset_path(root, relative):
    if not isinstance(relative, str) or not relative:
        fail("asset path must be a non-empty string")
    p = PurePosixPath(relative)
    if p.is_absolute() or any(part in ("", ".", "..") for part in p.parts):
        fail(f"asset path must remain inside model pack: {relative}")
    root_real = root.resolve()
    target = root.joinpath(*p.parts)
    # Resolve symlinks too; never allow an asset to escape the pack directory.
    try:
        target_real = target.resolve(strict=True)
    except FileNotFoundError:
        fail(f"asset file is missing: {relative}")
    if not target_real.is_relative_to(root_real):
        fail(f"asset path escapes model pack: {relative}")
    if not target_real.is_file():
        fail(f"asset is not a regular file: {relative}")
    return target_real


def sha256_file(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def audit_pack(manifest_path):
    manifest_path = Path(manifest_path)
    root = manifest_path.parent.resolve()
    try:
        data = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, UnicodeError, json.JSONDecodeError) as exc:
        fail(f"cannot read valid UTF-8 JSON manifest: {exc}")
    if not isinstance(data, dict):
        fail("manifest root must be an object")
    if data.get("schema_version") != 1:
        fail("unsupported schema_version; expected 1")
    if data.get("task") != "offline_speech_recognition":
        fail("task must be offline_speech_recognition")
    if data.get("language") != "ur":
        fail("language must be ur")
    if data.get("sample_rate_hz") != 16000:
        fail("sample_rate_hz must be 16000")
    if data.get("architecture") != "zipformer_transducer":
        fail("architecture must be zipformer_transducer")
    license_data = data.get("license")
    if not isinstance(license_data, dict) or not license_data.get("model_license"):
        fail("model license and dataset/license provenance are required")
    if license_data.get("model_license") != "CC-BY-4.0":
        fail("model_license must match the reviewed CC-BY-4.0 candidate")
    if not license_data.get("attribution"):
        fail("attribution text is required")
    datasets = license_data.get("training_datasets")
    if not isinstance(datasets, list) or not datasets or any(not str(x).strip() for x in datasets):
        fail("training_datasets must list non-empty dataset names")
    files = data.get("assets")
    if not isinstance(files, list) or not files:
        fail("assets must be a non-empty array")
    roles = set()
    verified = []
    for item in files:
        if not isinstance(item, dict):
            fail("each asset entry must be an object")
        role = item.get("role")
        if role not in REQUIRED_ROLES and not isinstance(role, str):
            fail("asset role must be a non-empty string")
        if not isinstance(role, str) or not role:
            fail("asset role must be a non-empty string")
        if role in roles:
            fail(f"duplicate asset role: {role}")
        roles.add(role)
        rel = item.get("path")
        path = safe_asset_path(root, rel)
        size = item.get("size_bytes")
        digest = item.get("sha256")
        if not isinstance(size, int) or isinstance(size, bool) or size <= 0:
            fail(f"invalid size_bytes for {role}")
        if not isinstance(digest, str) or not SHA256_RE.fullmatch(digest):
            fail(f"invalid SHA-256 for {role}")
        if path.stat().st_size != size:
            fail(f"size mismatch for {role}")
        if sha256_file(path) != digest:
            fail(f"SHA-256 mismatch for {role}")
        verified.append(role)
    missing = REQUIRED_ROLES - roles
    if missing:
        fail("missing required asset roles: " + ", ".join(sorted(missing)))
    if data.get("language_joiner") != "ur":
        fail("language_joiner must be ur; do not use joiner-auto")
    if data.get("model_revision") is None or not str(data["model_revision"]).strip():
        fail("pinned model_revision is required")
    if data.get("device_validation") != "not_tested":
        fail("new packs must start with device_validation=not_tested")
    return {"status": "pass", "verified_assets": len(verified),
            "roles": sorted(verified), "task": data["task"],
            "language": data["language"], "sample_rate_hz": data["sample_rate_hz"],
            "device_validation": "not_tested"}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", help="path to model-pack manifest.json")
    args = parser.parse_args()
    try:
        result = audit_pack(args.manifest)
    except AuditError as exc:
        parser.exit(1, f"FAIL: {exc}\n")
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()
