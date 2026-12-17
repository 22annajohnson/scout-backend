import copy
import importlib.util
import io
import json
from pathlib import Path
import tempfile
import unittest
import zipfile

SPEC = importlib.util.spec_from_file_location("contracts", Path(__file__).resolve().parents[1] / "contracts.py")
contracts = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(contracts)


class ContractGenerationTests(unittest.TestCase):
    def setUp(self):
        self.shared = {"$schema": contracts.SCHEMA, "$defs": {
            "name": {"type": "string", "maxLength": 80},
            "node": {"type": "object", "properties": {"name": {"$ref": "#/$defs/name"}, "child": {"$ref": "#/$defs/node"}}},
        }}
        self.source = {"$schema": contracts.SCHEMA, "$ref": "#/$defs/item", "$defs": {
            "label": {"$ref": contracts.SOURCE_PREFIX + "name"},
            "item": {"$ref": contracts.SOURCE_PREFIX + "node"},
        }}

    def test_bundle_resolves_recursive_shared_dependencies_without_expansion(self):
        result = contracts.bundle(self.source, self.shared)
        self.assertEqual(result["$defs"]["item"]["properties"], {
            "name": {"$ref": "#/$defs/label"}, "child": {"$ref": "#/$defs/item"}})
        self.assertEqual(result["$defs"]["label"]["maxLength"], 80)

    def test_registry_context_reuses_vocabulary_without_opening_protected_slots(self):
        outputs = contracts.generate()
        source = contracts.ROOT / "contracts/source"
        registry = contracts.bundle(
            contracts.decode((source / "presentation-tree-v1/registry.schema.json").read_bytes()),
            contracts.decode((source / "shared/definitions.schema.json").read_bytes()))
        base = contracts.decode(outputs["contracts/auth-recovery-v1/screen.schema.json"])
        expanded = contracts.registry_context(base, registry, [{"root": "screen", "stack": "stack"}])
        self.assertEqual(expanded["$defs"]["form"], base["$defs"]["form"])
        self.assertEqual(expanded["$defs"]["navigation"], base["$defs"]["navigation"])
        self.assertIn({"$ref": "#/$defs/registry_swipeStatGrid"}, expanded["$defs"]["screen"]["properties"]["components"]["items"]["oneOf"])
        self.assertEqual(base, contracts.decode(outputs["contracts/auth-recovery-v1/screen.schema.json"]))

    def test_missing_shared_definition_fails(self):
        del self.shared["$defs"]["name"]
        with self.assertRaisesRegex(ValueError, "Missing or ambiguous"):
            contracts.bundle(self.source, self.shared)

    def test_missing_transitive_alias_fails(self):
        del self.source["$defs"]["label"]
        with self.assertRaisesRegex(ValueError, "lacks shared dependency"):
            contracts.bundle(self.source, self.shared)

    def test_unknown_local_reference_fails_even_when_unreachable(self):
        self.source["unused"] = {"$ref": "#/$defs/missing"}
        with self.assertRaisesRegex(ValueError, "Unresolved"):
            contracts.bundle(self.source, self.shared)

    def test_network_reference_is_rejected(self):
        self.source["$ref"] = "https://example.com/schema"
        with self.assertRaisesRegex(ValueError, "Non-local"):
            contracts.bundle(self.source, self.shared)

    def test_duplicate_json_keys_are_rejected(self):
        with self.assertRaisesRegex(ValueError, "Duplicate JSON key"):
            contracts.decode('{"type":"string","type":"object"}')

    def test_archive_is_independent_of_input_order_and_uses_fixed_metadata(self):
        a = contracts.archive({"b.json": b"{}", "a.json": b"[]"})
        self.assertEqual(a, contracts.archive({"a.json": b"[]", "b.json": b"{}"}))
        with zipfile.ZipFile(io.BytesIO(a)) as archive:
            self.assertEqual(archive.namelist(), ["a.json", "b.json"])
            for info in archive.infolist():
                self.assertEqual(info.date_time, (1980, 1, 1, 0, 0, 0))
                self.assertEqual(info.compress_type, zipfile.ZIP_STORED)
                self.assertEqual(info.external_attr >> 16, 0o100644)

    def test_unsafe_member_paths_fail(self):
        for path in ["../secret", "/tmp/secret", "a/../b", "a\\b", "./a", "a//b"]:
            with self.subTest(path=path), self.assertRaises(ValueError):
                contracts.archive({path: b""})

    def test_repository_generation_is_reproducible_and_matches_checked_in_outputs(self):
        first = contracts.generate()
        self.assertEqual(first, contracts.generate())
        for path, data in first.items():
            self.assertEqual(data, (contracts.ROOT / path).read_bytes(), path)

    def test_archive_index_hashes_and_mobile_resource_selection(self):
        import hashlib
        outputs = contracts.generate()
        with zipfile.ZipFile(io.BytesIO(outputs[contracts.ARTIFACT])) as archive:
            index = contracts.decode(archive.read("index.json"))
            self.assertEqual(set(archive.namelist()), {f["source"] for f in index["files"]} | {"index.json"})
            for item in index["files"]:
                self.assertEqual(item["sha256"], hashlib.sha256(archive.read(item["source"])).hexdigest())
                self.assertEqual(item["kind"], "fixture")
                self.assertTrue(item["mobileBundle"])
                self.assertFalse(item["source"].endswith(".schema.json"))

    def test_no_standalone_outputs_for_source_only_contracts(self):
        outputs = contracts.generate()
        for path in ("v1/account", "v1/session", "v1/error", "presentation-tree-v1/registry",
                     "profile-builder-v1/response"):
            self.assertNotIn("contracts/" + path + ".schema.json", outputs)
        self.assertIn("contracts/presentation-tree-v1/contexts/profile-builder-v1/response.schema.json", outputs)


if __name__ == "__main__":
    unittest.main()
