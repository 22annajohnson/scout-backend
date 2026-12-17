import runpy
import unittest
from pathlib import Path

compare = runpy.run_path(str(Path(__file__).parents[1] / "database/compare.py"))["compare"]


class DatabaseAuditTests(unittest.TestCase):
    base = {"table:match_message": "restricted", "policy:participant_send": "verified"}
    seed = {**base, "table:development_seed_player": "rls-enabled", "trigger:demo": "enabled"}

    def test_only_known_versions(self):
        for version in (self.base, self.seed):
            compare(self.base, self.seed, version)

    def test_partial_unknown_or_changed_schema_fails(self):
        for actual in ({}, {"table:match_message": "restricted"},
                       {**self.base, "table:development_seed_player": "rls-enabled"},
                       {**self.seed, "trigger:demo": "disabled"},
                       {**self.seed, "table:development_seed_player": "rls-disabled"},
                       {**self.base, "policy:extra": "open"}):
            with self.assertRaises(SystemExit):
                compare(self.base, self.seed, actual)
