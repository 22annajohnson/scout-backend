import runpy
import unittest
from pathlib import Path

compare = runpy.run_path(str(Path(__file__).parents[1] / "database/compare.py"))["compare"]


class DatabaseAuditTests(unittest.TestCase):
    ten = {"table:swipe_profile": "restricted"}
    eleven = {**ten, "table:match_message": "restricted", "policy:participant_send": "verified"}

    def test_known_versions_allow_extra_development_objects(self):
        for version in (self.ten, self.eleven):
            compare(self.ten, self.eleven, {**version, "table:demo": "additional"})

    def test_partial_or_changed_schema_fails(self):
        for actual in ({}, {**self.ten, "table:match_message": "restricted"},
                       {**self.eleven, "table:swipe_profile": "open"}):
            with self.assertRaises(SystemExit):
                compare(self.ten, self.eleven, actual)
