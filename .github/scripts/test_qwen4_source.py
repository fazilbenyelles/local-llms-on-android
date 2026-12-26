import hashlib
import tempfile
import unittest
from pathlib import Path
from unittest.mock import MagicMock, patch

import check_qwen4_source
from check_qwen4_source import (
    BACKBONE,
    DRAFT,
    EXPECTED_DRAFT_SHA256,
    EXPECTED_EXPERT_MANIFEST_SHA256,
    EXPERT_MANIFEST,
    canonical_checksums,
    parse_checksums,
    validate_entries,
)


class Qwen4SourceTest(unittest.TestCase):
    def valid_entries(self):
        entries = {
            BACKBONE: "a" * 64,
            EXPERT_MANIFEST: EXPECTED_EXPERT_MANIFEST_SHA256,
            DRAFT: EXPECTED_DRAFT_SHA256,
        }
        entries.update({f"experts-htp-tiled/layer_{i:03}.bin": "b" * 64 for i in range(40)})
        return entries

    def test_rejects_changes_to_the_pinned_checksum_set(self):
        entries = self.valid_entries()
        pinned = hashlib.sha256(canonical_checksums(entries).encode("utf-8")).hexdigest()
        with patch.object(check_qwen4_source, "EXPECTED_CHECKSUMS_SHA256", pinned):
            check_qwen4_source.validate_pinned_checksums(entries)
        entries["experts-htp-tiled/layer_000.bin"] = "c" * 64
        with patch.object(check_qwen4_source, "EXPECTED_CHECKSUMS_SHA256", pinned):
            with self.assertRaises(ValueError):
                check_qwen4_source.validate_pinned_checksums(entries)

    def test_accepts_valid_mobiinfer_bundle(self):
        entries = self.valid_entries()
        manifest = "\n".join(f"{digest}  ./{path}" for path, digest in entries.items())
        parsed = parse_checksums(manifest)
        self.assertEqual(entries, parsed)
        validate_entries(parsed)

    def test_rejects_unsafe_and_duplicate_paths(self):
        for path in ("../model", "/model", "a//b", "a/../b", "a\\b"):
            with self.subTest(path=path):
                with self.assertRaises(ValueError):
                    parse_checksums(f"{'a' * 64}  {path}")
        with self.assertRaises(ValueError):
            parse_checksums(f"{'a' * 64}  x\n{'b' * 64}  x")

    def test_rejects_missing_layers_and_changed_revisions(self):
        for path in ("experts-htp-tiled/layer_015.bin", BACKBONE, EXPERT_MANIFEST, DRAFT):
            with self.subTest(path=path):
                entries = self.valid_entries()
                del entries[path]
                with self.assertRaises(ValueError):
                    validate_entries(entries)
        entries = self.valid_entries()
        entries[EXPERT_MANIFEST] = "c" * 64
        with self.assertRaises(ValueError):
            validate_entries(entries)

    def test_accepts_one_based_layer_numbers(self):
        entries = self.valid_entries()
        del entries["experts-htp-tiled/layer_000.bin"]
        entries["experts-htp-tiled/layer_040.bin"] = "b" * 64
        validate_entries(entries)

    def test_writes_checksums_only_after_verifying_metadata(self):
        expert_data = b'{"entries":[]}'
        expert_hash = hashlib.sha256(expert_data).hexdigest()
        entries = self.valid_entries()
        entries[EXPERT_MANIFEST] = expert_hash
        checksums = canonical_checksums(entries).encode()
        pinned_checksums = hashlib.sha256(checksums).hexdigest()
        with tempfile.TemporaryDirectory() as directory:
            output = Path(directory) / "checksums.txt"
            with patch.object(check_qwen4_source, "EXPECTED_EXPERT_MANIFEST_SHA256", expert_hash), \
                 patch.object(check_qwen4_source, "EXPECTED_CHECKSUMS_SHA256", pinned_checksums), \
                 patch.object(check_qwen4_source, "fetch", side_effect=[checksums, expert_data]), \
                 patch.object(check_qwen4_source, "probe_artifact", return_value=123) as probe_artifact, \
                 patch("sys.argv", ["check_qwen4_source.py", "--write-checksums", str(output)]):
                check_qwen4_source.main()
            self.assertEqual(43, probe_artifact.call_count)
            self.assertEqual(entries, parse_checksums(output.read_text()))
            output.unlink()
            with patch.object(check_qwen4_source, "EXPECTED_EXPERT_MANIFEST_SHA256", expert_hash), \
                 patch.object(check_qwen4_source, "EXPECTED_CHECKSUMS_SHA256", pinned_checksums), \
                 patch.object(check_qwen4_source, "fetch", side_effect=[checksums, b"changed"]), \
                 patch("sys.argv", ["check_qwen4_source.py", "--write-checksums", str(output)]):
                with self.assertRaises(ValueError):
                    check_qwen4_source.main()
            self.assertFalse(output.exists())

    def test_range_probe_rejects_non_partial_responses(self):
        response = MagicMock()
        response.url = "https://example.test/weight"
        response.status = 206
        response.headers = {"Content-Range": "bytes 0-0/123"}
        response.read.return_value = b"x"
        with patch.object(check_qwen4_source.urllib.request, "urlopen") as urlopen:
            urlopen.return_value.__enter__.return_value = response
            self.assertEqual(123, check_qwen4_source.probe_artifact(BACKBONE))
            response.status = 200
            with self.assertRaises(ValueError):
                check_qwen4_source.probe_artifact(BACKBONE)
            response.read.assert_called_with(2)


if __name__ == "__main__":
    unittest.main()
