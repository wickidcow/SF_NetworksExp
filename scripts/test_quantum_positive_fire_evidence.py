#!/usr/bin/env python3
"""Rejection controls for native positive-fire evidence; no simulated Paper claims."""
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

import quantum_restart_runtime_probe as build176
import quantum_restart_runtime_probe_194 as build194


class PositiveFireEvidenceTest(unittest.TestCase):
    def setUp(self):
        temporary = TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.work = Path(temporary.name)
        (self.work / "plugins").mkdir()
        self.fixture = self.work / "plugins/native-nondefault-fire-resistance-item.bin"
        self.seed_bytes = b"disposable parser-test fixture, not native Paper evidence"
        self.fixture.write_bytes(self.seed_bytes)
        for phase in ("seed", "verify"):
            (self.work / f"{phase}-console.log").write_text(self.marker(phase), encoding="utf-8")

    @staticmethod
    def marker(phase):
        return (f"[server] NATIVE NONDEFAULT FIRE TAG PASS phase={phase}"
                " material=DIAMOND_SWORD amount=1 positiveAfterCopy=true"
                " cloneBinaryParity=true typedOwnerLedgerPayloadPreserved=true"
                " nativeBytesUnchanged=true productionPredicateAndControls=true\n")

    def assert_rejected(self, phase="verify", expected=True):
        for runtime in (build176, build194):
            with self.subTest(runtime=runtime.__name__), self.assertRaises(AssertionError):
                runtime.require_nondefault_fire_evidence(
                    self.work, phase, self.seed_bytes if expected else None)

    def test_complete_seed_and_unchanged_restart_are_required(self):
        for runtime in (build176, build194):
            with self.subTest(runtime=runtime.__name__):
                seed = runtime.require_nondefault_fire_evidence(self.work, "seed")
                self.assertEqual(self.seed_bytes, seed)
                self.assertEqual(seed, runtime.require_nondefault_fire_evidence(self.work, "verify", seed))

    def test_default_material_observation_cannot_replace_positive_check(self):
        (self.work / "verify-console.log").write_text(
            "NATIVE FIRE TAG OBSERVED phase=verify retainedAfterCopy=false cloneBinaryRestartParity=true\n",
            encoding="utf-8")
        self.assert_rejected()

    def test_false_positive_or_wrong_material_or_count_are_rejected(self):
        original = self.marker("verify")
        for old, new in (("positiveAfterCopy=true", "positiveAfterCopy=false"),
                         ("DIAMOND_SWORD", "NETHERITE_SWORD"), ("amount=1", "amount=2")):
            with self.subTest(mutation=new):
                (self.work / "verify-console.log").write_text(original.replace(old, new), encoding="utf-8")
                self.assert_rejected()

    def test_duplicate_or_wrong_phase_receipt_is_rejected(self):
        for content in (self.marker("verify") * 2, self.marker("seed")):
            (self.work / "verify-console.log").write_text(content, encoding="utf-8")
            self.assert_rejected()

    def test_missing_or_invalid_seed_bytes_are_rejected(self):
        self.fixture.unlink()
        self.assert_rejected()
        for data in (b"", b"x" * 1_048_577):
            self.fixture.write_bytes(data)
            self.assert_rejected()

    def test_recreated_fixture_cannot_masquerade_as_restart_preservation(self):
        self.fixture.write_bytes(self.seed_bytes + b"rewritten")
        self.assert_rejected()

    def test_verify_without_original_seed_snapshot_is_rejected(self):
        self.assert_rejected(expected=False)

    def test_unknown_phase_is_rejected(self):
        self.assert_rejected(phase="restart")


if __name__ == "__main__":
    unittest.main()
