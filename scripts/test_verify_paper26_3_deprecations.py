#!/usr/bin/env python3
"""Regression tests for the strict real-javac Paper 26.3 diagnostic contract."""
from __future__ import annotations

import json
from pathlib import Path
import tempfile
import unittest

from verify_paper26_3_deprecations import verify

SOURCE = "/home/runner/work/SF_NetworksExp/SF_NetworksExp/src/main/java/"
DIFFERENTER = "com/ytdd9527/networksexpansion/implementation/machines/manual/ItemDifferenter.java"
MAP_UTIL = "com/balugaq/netex/utils/MapUtil.java"


class Paper263DeprecationContractTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.log = self.root / "javac.log"
        self.report = self.root / "report.json"

    def inspect(self, lines, complete=True):
        if complete:
            lines = ["> Task :compileJava", *lines, "BUILD SUCCESSFUL in 8s"]
        self.log.write_text("\n".join(lines) + "\n", encoding="utf-8")
        return verify(self.log, self.report)

    @staticmethod
    def old_diagnostic(method="getDamageResistant()", file=DIFFERENTER):
        return f"{SOURCE}{file}:42: warning: [deprecation] {method} in ItemMeta has been deprecated"

    def test_fresh_zero_warning_compile_is_required_and_reported(self):
        self.assertEqual(0, sum(self.inspect([]).values()))
        report = json.loads(self.report.read_text(encoding="utf-8"))
        self.assertTrue(report["passed"])
        self.assertTrue(report["successful_fresh_compile"])
        self.assertEqual(0, report["expected_count"])
        self.assertEqual(0, report["observed_count"])

    def test_old_six_warning_contract_is_rejected(self):
        lines = [self.old_diagnostic(), self.old_diagnostic("hasColor()"),
                 self.old_diagnostic("hasColor()"), self.old_diagnostic("getColor()"),
                 self.old_diagnostic("getColor()"), self.old_diagnostic("setColor(Color)", MAP_UTIL)]
        with self.assertRaisesRegex(AssertionError, "unexpected=6"):
            self.inspect(lines)

    def test_github_annotation_prefix_cannot_hide_a_warning(self):
        with self.assertRaisesRegex(AssertionError, "unexpected=1"):
            self.inspect(["2026-12-03T18:00:00Z ##[warning]" + self.old_diagnostic()])

    def test_changed_line_number_does_not_hide_a_warning(self):
        with self.assertRaisesRegex(AssertionError, "unexpected=1"):
            self.inspect([self.old_diagnostic().replace(":42:", ":470:")])

    def test_warning_in_another_owned_file_is_rejected(self):
        with self.assertRaisesRegex(AssertionError, "unexpected=1"):
            self.inspect([self.old_diagnostic(file="other/Compatibility.java")])

    def test_removal_warning_is_rejected(self):
        with self.assertRaisesRegex(AssertionError, "unexpected=1"):
            self.inspect([self.old_diagnostic().replace("[deprecation]", "[removal]")])

    def test_unparsed_owned_warning_is_rejected(self):
        with self.assertRaisesRegex(AssertionError, "unparsed=1"):
            self.inspect([SOURCE + "other/Test.java:42: warning: [deprecation]"])

    def test_empty_log_is_not_a_successful_zero_warning_compile(self):
        with self.assertRaisesRegex(AssertionError, "fresh_compile=False"):
            self.inspect([], complete=False)

    def test_cached_compile_is_not_a_fresh_production_compile(self):
        with self.assertRaisesRegex(AssertionError, "fresh_compile=False"):
            self.inspect(["> Task :compileJava UP-TO-DATE", "BUILD SUCCESSFUL in 1s"], complete=False)

    def test_nonproduction_notes_are_not_fabricated_as_owned_diagnostics(self):
        self.assertEqual(0, sum(self.inspect(["Note: test source uses deprecated APIs.",
                                             "warning: [deprecation] other dependency"]).values()))


if __name__ == "__main__":
    unittest.main()
