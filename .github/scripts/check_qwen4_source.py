#!/usr/bin/env python3
"""Verify the upstream Qwen4 Hexagon bundle metadata without downloading its weights."""

import argparse
import hashlib
from pathlib import Path
import re
import sys
import urllib.request

BASE = "https://www.modelscope.cn/models/fengerhu1/Qwen4-35B-A3B-gguf-hexagon-q2k/resolve/master"
EXPERT_MANIFEST = "experts-htp-tiled/manifest.json"
EXPECTED_EXPERT_MANIFEST_SHA256 = "e41abfb3c50fdf45eb394b52417fcfcd7144756aed28b46634fc9f25aed06bea"
DRAFT = "models/Qwen4-35B-A3B-Dflash2-Q4_0.gguf"
EXPECTED_DRAFT_SHA256 = "ba43e1c6c960162b23119a2f2d05908bac73a9893eaf15af233469685d2a7fe3"
BACKBONE = "models/qwen4-les-hexagon.gguf"
EXPECTED_CHECKSUMS_SHA256 = "2c8314a0a870b00ca2b870e41daa5e89eb008be8a2d1d06470ab789ee8f8b0c9"
MAX_MANIFEST_BYTES = 8 * 1024 * 1024
ENTRY = re.compile(r"([0-9a-fA-F]{64})\s+[*]?(.+)")


def parse_checksums(text):
    entries = {}
    for line in text.splitlines():
        if not line.strip():
            continue
        match = ENTRY.fullmatch(line.strip())
        if match is None:
            raise ValueError("Invalid checksum entry")
        digest, path = match.groups()
        if path.startswith("./"):
            path = path[2:]
        parts = path.split("/")
        if (
            not path
            or "\\" in path
            or any(part in ("", ".", "..") for part in parts)
            or any(ord(char) < 32 or ord(char) == 127 for char in path)
        ):
            raise ValueError("Invalid bundle path")
        if path in entries:
            raise ValueError("Duplicate bundle path")
        entries[path] = digest.lower()
    return entries


def validate_entries(entries):
    if entries.get(EXPERT_MANIFEST) != EXPECTED_EXPERT_MANIFEST_SHA256:
        raise ValueError("Expert manifest revision differs from MobiInfer v0.5.12")
    if entries.get(DRAFT) != EXPECTED_DRAFT_SHA256:
        raise ValueError("Draft model revision differs from MobiInfer v0.5.12")
    if BACKBONE not in entries:
        raise ValueError("Model backbone is missing")
    zero_based = {f"experts-htp-tiled/layer_{i:03}.bin" for i in range(40)}
    one_based = {f"experts-htp-tiled/layer_{i:03}.bin" for i in range(1, 41)}
    if not (zero_based <= entries.keys() or one_based <= entries.keys()):
        raise ValueError("The bundle does not contain 40 consecutive expert layers")


def canonical_checksums(entries):
    return "".join(f"{digest}  {path}\n" for path, digest in sorted(entries.items()))


def validate_pinned_checksums(entries):
    validate_entries(entries)
    actual = hashlib.sha256(canonical_checksums(entries).encode("utf-8")).hexdigest()
    if actual != EXPECTED_CHECKSUMS_SHA256:
        raise ValueError("Qwen4 checksum list differs from the pinned bundle revision")


def fetch(path):
    request = urllib.request.Request(f"{BASE}/{path}", headers={"User-Agent": "Oria-Qwen4-Preflight/1.0"})
    with urllib.request.urlopen(request, timeout=60) as response:
        if response.url.split(":", 1)[0].lower() != "https":
            raise ValueError("The model source redirected to a non-HTTPS URL")
        data = response.read(MAX_MANIFEST_BYTES + 1)
    if len(data) > MAX_MANIFEST_BYTES:
        raise ValueError("Model manifest exceeds the size limit")
    return data


def probe_artifact(path):
    request = urllib.request.Request(
        f"{BASE}/{path}",
        headers={"User-Agent": "Oria-Qwen4-Preflight/1.0", "Range": "bytes=0-0", "Accept-Encoding": "identity"},
    )
    with urllib.request.urlopen(request, timeout=60) as response:
        if response.url.split(":", 1)[0].lower() != "https":
            raise ValueError(f"{path} redirected to a non-HTTPS URL")
        content_range = response.headers.get("Content-Range", "")
        match = re.fullmatch(r"bytes 0-0/([1-9][0-9]*)", content_range)
        if response.status != 206 or match is None or len(response.read(2)) != 1:
            raise ValueError(f"{path} does not support a one-byte range request")
        return int(match.group(1))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--write-checksums", type=Path)
    args = parser.parse_args()
    entries = parse_checksums(fetch("SHA256SUMS").decode("utf-8", errors="strict"))
    validate_pinned_checksums(entries)
    expert_manifest = fetch(EXPERT_MANIFEST)
    if hashlib.sha256(expert_manifest).hexdigest() != EXPECTED_EXPERT_MANIFEST_SHA256:
        raise ValueError("Expert manifest content does not match the pinned revision")
    layers = sorted(path for path in entries if path.startswith("experts-htp-tiled/layer_"))
    runtime_files = [BACKBONE, DRAFT, EXPERT_MANIFEST, *layers]
    runtime_bytes = 0
    for path in runtime_files:
        size = probe_artifact(path)
        runtime_bytes += size
        print(f"Range probe: {path} ({size} bytes)")
    print(f"Qwen4 text runtime files: {len(runtime_files)} files, {runtime_bytes} bytes")
    if args.write_checksums:
        args.write_checksums.write_text(canonical_checksums(entries), encoding="utf-8")
    print(f"Qwen4 source verified: {len(entries)} entries and 40 expert layers.")


if __name__ == "__main__":
    try:
        main()
    except (OSError, UnicodeError, ValueError) as error:
        print(f"Qwen4 source check failed: {error}", file=sys.stderr)
        sys.exit(1)
