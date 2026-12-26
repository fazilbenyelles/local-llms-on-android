import unittest

from check_qwen4_source import (
    BACKBONE,
    DRAFT,
    EXPECTED_DRAFT_SHA256,
    EXPECTED_EXPERT_MANIFEST_SHA256,
    EXPERT_MANIFEST,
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


if __name__ == "__main__":
    unittest.main()
