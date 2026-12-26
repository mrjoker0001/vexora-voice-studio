#!/usr/bin/env python3
"""Fail fast when the Android build artifact is missing or structurally incomplete."""
from __future__ import annotations

import argparse
import sys
import zipfile
from pathlib import Path

REQUIRED = {"AndroidManifest.xml"}
MIN_APK_BYTES = 64 * 1024


def inspect_apk(path: Path) -> dict:
    if not path.is_file():
        return {"status": "ERROR", "reason": "APK file does not exist"}
    size = path.stat().st_size
    if size < MIN_APK_BYTES:
        return {"status": "ERROR", "reason": f"APK is unexpectedly small ({size} bytes)"}
    try:
        with zipfile.ZipFile(path) as apk:
            names = set(apk.namelist())
            bad_entry = apk.testzip()
            dex_files = sorted(n for n in names if n.startswith("classes") and n.endswith(".dex"))
            missing = sorted(REQUIRED - names)
            if bad_entry:
                return {"status": "ERROR", "reason": f"Corrupt APK entry: {bad_entry}"}
            if missing:
                return {"status": "ERROR", "reason": f"Missing required entries: {', '.join(missing)}"}
            if not dex_files:
                return {"status": "ERROR", "reason": "No Dalvik executable (DEX) found"}
            empty_dex = [n for n in dex_files if apk.getinfo(n).file_size == 0]
            if empty_dex:
                return {"status": "ERROR", "reason": f"Empty DEX entries: {', '.join(empty_dex)}"}
            return {
                "status": "OK",
                "size_bytes": size,
                "dex_files": dex_files,
                "entry_count": len(names),
            }
    except (OSError, zipfile.BadZipFile, RuntimeError) as exc:
        return {"status": "ERROR", "reason": f"Unreadable APK: {exc}"}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    args = parser.parse_args()
    result = inspect_apk(args.apk)
    if result["status"] != "OK":
        print(f"APK AUDIT FAILED: {result['reason']}", file=sys.stderr)
        return 1
    print(
        f"APK AUDIT OK: {result['size_bytes']} bytes; "
        f"{len(result['dex_files'])} DEX file(s); {result['entry_count']} ZIP entries"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
