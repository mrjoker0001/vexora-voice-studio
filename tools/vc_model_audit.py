#!/usr/bin/env python3
"""Validate provenance and integrity metadata for a VEXORA voice-conversion pack.

This audits metadata and local file hashes only. It does not prove that a model
is safe, licensed, Urdu-capable, natural, or fast on a phone.
"""
from __future__ import annotations
import argparse, hashlib, json, re, sys
from pathlib import Path, PurePosixPath

SHA256_RE = re.compile(r"^[0-9a-f]{64}$")
REQUIRED_ROLES = {"content_encoder", "voice_model", "vocoder"}
REQUIRED_TEXT = ("model_id", "revision", "source_url", "code_license", "weights_license")

def _nonempty(value: object) -> bool:
    return isinstance(value, str) and bool(value.strip())

def _sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()

def audit_manifest(manifest_path: Path, require_device_validation: bool = False) -> list[str]:
    errors: list[str] = []
    try:
        data = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, UnicodeError, json.JSONDecodeError) as exc:
        return [f"Cannot read valid UTF-8 JSON manifest: {exc}"]
    if not isinstance(data, dict):
        return ["Manifest root must be a JSON object"]
    if data.get("schema_version") != 1:
        errors.append("schema_version must be 1")
    for key in REQUIRED_TEXT:
        if not _nonempty(data.get(key)):
            errors.append(f"{key} must be a non-empty string")
    if data.get("task") != "speech_to_speech_voice_conversion":
        errors.append("task must be speech_to_speech_voice_conversion; TTS is not VC")
    languages = data.get("languages")
    if not isinstance(languages, list) or "ur-PK" not in languages:
        errors.append("languages must include ur-PK")
    source_url = data.get("source_url")
    if _nonempty(source_url) and not source_url.startswith("https://"):
        errors.append("source_url must use HTTPS")
    target = data.get("target_voice")
    if not isinstance(target, dict):
        errors.append("target_voice must be an object")
    else:
        for key in ("voice_id", "description", "provenance", "rights_basis"):
            if not _nonempty(target.get(key)):
                errors.append(f"target_voice.{key} must be a non-empty string")
        if target.get("rights_basis") not in {"original_synthetic_voice", "explicitly_authorized_and_licensed"}:
            errors.append("target_voice.rights_basis is not an approved rights basis")
    assets = data.get("assets")
    present_roles: set[str] = set()
    if not isinstance(assets, list) or not assets:
        errors.append("assets must be a non-empty array")
        assets = []
    for index, asset in enumerate(assets):
        prefix = f"assets[{index}]"
        if not isinstance(asset, dict):
            errors.append(f"{prefix} must be an object")
            continue
        role = asset.get("role")
        if _nonempty(role):
            if role in present_roles:
                errors.append(f"{prefix}.role is duplicated: {role}")
            present_roles.add(role)
        else:
            errors.append(f"{prefix}.role must be a non-empty string")
        rel = asset.get("path")
        if not _nonempty(rel):
            errors.append(f"{prefix}.path must be a non-empty relative path")
            continue
        posix = PurePosixPath(rel)
        pack_root = manifest_path.parent.resolve()
        asset_path = manifest_path.parent.joinpath(*posix.parts)
        try:
            resolved_asset = asset_path.resolve()
            resolved_asset.relative_to(pack_root)
        except (OSError, ValueError):
            errors.append(f"{prefix}.path must remain inside the model-pack directory")
            continue
        if posix.is_absolute() or not posix.parts or ".." in posix.parts or "\\" in rel or ":" in posix.parts[0]:
            errors.append(f"{prefix}.path must not escape the model-pack directory")
            continue
        digest = asset.get("sha256")
        if not isinstance(digest, str) or not SHA256_RE.fullmatch(digest):
            errors.append(f"{prefix}.sha256 must be 64 lowercase hexadecimal characters")
            continue
        expected_size = asset.get("bytes")
        if not isinstance(expected_size, int) or isinstance(expected_size, bool) or expected_size <= 0:
            errors.append(f"{prefix}.bytes must be a positive integer")
            continue
        if not resolved_asset.is_file():
            errors.append(f"{prefix} file is missing: {rel}")
            continue
        if resolved_asset.stat().st_size != expected_size:
            errors.append(f"{prefix} size mismatch: expected {expected_size}, got {resolved_asset.stat().st_size}")
            continue
        if _sha256_file(resolved_asset) != digest:
            errors.append(f"{prefix} SHA-256 mismatch: {rel}")
    required_roles_value = data.get("required_asset_roles", sorted(REQUIRED_ROLES))
    if not isinstance(required_roles_value, list) or not required_roles_value or any(not _nonempty(role) for role in required_roles_value):
        errors.append("required_asset_roles must be a non-empty array of role strings when supplied")
        required_roles = set(REQUIRED_ROLES)
    else:
        required_roles = set(required_roles_value)
    missing_roles = sorted(required_roles - present_roles)
    if missing_roles:
        errors.append("assets missing required roles: " + ", ".join(missing_roles))
    device = data.get("device_validation")
    if not isinstance(device, dict):
        errors.append("device_validation must be an object")
    else:
        status = device.get("status")
        if status not in {"not_tested", "passed"}:
            errors.append("device_validation.status must be not_tested or passed")
        if require_device_validation and status != "passed":
            errors.append("device validation has not passed; pack cannot be release-approved")
        if status == "passed":
            for key in ("device", "android_version", "test_report"):
                if not _nonempty(device.get(key)):
                    errors.append(f"device_validation.{key} is required when status is passed")
    return errors

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("--require-device-validation", action="store_true")
    args = parser.parse_args()
    errors = audit_manifest(args.manifest, args.require_device_validation)
    if errors:
        for error in errors:
            print(f"VC MODEL AUDIT FAILED: {error}", file=sys.stderr)
        return 1
    print("VC MODEL AUDIT OK: metadata, required assets and SHA-256 checks passed.")
    print("This is not a model-quality, licensing, consent or device-performance certification.")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
