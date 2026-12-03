"""Rejection tests for evidence plumbing only; these do not simulate Paper."""
import hashlib
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from native_fire_forward_evidence import (read_forward_fire_source, require_forward_fire_evidence,
                                          require_damage_keyset_evidence)


class ForwardFireEvidenceTest(unittest.TestCase):
    def setUp(self):
        temporary = TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        root = Path(temporary.name)
        self.source = root / "upstream/plugins/native-nondefault-fire-resistance-item.bin"
        self.source.parent.mkdir(parents=True)
        self.work = root / "destination"
        (self.work / "plugins").mkdir(parents=True)
        self.source_bytes = b"parser-only source fixture, not native Paper evidence"
        self.import_bytes = b"parser-only imported fixture with different data version"
        self.source.write_bytes(self.source_bytes)
        self.copied = self.work / "plugins/native-nondefault-fire-from-1.21.11.bin"
        self.copied.write_bytes(self.source_bytes)
        self.imported = self.work / "plugins/native-fire-forward-imported-item.bin"
        self.imported.write_bytes(self.import_bytes)
        self.expected = {"core_sha256": "c" * 64, "networks_sha256": "a" * 64,
                         "probe_sha256": "b" * 64, "server_sha256": "d" * 64}
        self.receipt = {"schema": 1, "material": "DIAMOND_SWORD", "amount": 1,
                        "positive_nondefault_fire_seed_and_restart": True,
                        "seed_fixture_unchanged": True, "seed_pid": 11, "verify_pid": 12,
                        "fixture_bytes": len(self.source_bytes),
                        "fixture_sha256": hashlib.sha256(self.source_bytes).hexdigest()}
        self.inputs = {"minecraft_version": "1.21.11", "two_separate_processes": True,
                       "core": "c" * 64, "networks": "a" * 64,
                       "probe_source_sha256": "b" * 64, "server": "d" * 64}
        self.write_origin()
        for phase in ("seed", "verify"):
            (self.work / f"{phase}-console.log").write_text(self.marker(phase), encoding="utf-8")

    def write_origin(self):
        (self.source.parent.parent / "inputs.json").write_text(json.dumps(self.inputs), encoding="utf-8")
        (self.source.parent.parent / "native-fire-evidence.json").write_text(json.dumps(self.receipt), encoding="utf-8")

    @staticmethod
    def marker(phase):
        return (f"[server] NATIVE FORWARD FIRE TAG PASS phase={phase}"
                " source=Purpur-1.21.11 destination=Paper-26.3 material=DIAMOND_SWORD amount=1"
                " positiveRetained=true typedOwnerLedgerPayloadPreserved=true cloneBinaryParity=true"
                " sourceBytesUnchanged=true productionPredicateAndControls=true\n")

    def verify(self, phase="verify", expected=True):
        return require_forward_fire_evidence(self.work, phase, self.source, self.source_bytes,
                                             self.import_bytes if expected else None)

    def test_valid_source_chain_and_distinct_destination_encoding_survive(self):
        source = read_forward_fire_source(self.source, **self.expected)
        self.assertEqual(self.source_bytes, source)
        seed = self.verify("seed", expected=False)
        self.assertNotEqual(source, seed)
        self.assertEqual(seed, self.verify())

    def test_wrong_source_binary_or_receipt_is_rejected(self):
        for key, value in (("amount", 2), ("amount", True), ("material", "NETHERITE_SWORD"),
                           ("positive_nondefault_fire_seed_and_restart", False),
                           ("fixture_sha256", "0" * 64), ("seed_fixture_unchanged", False)):
            old = self.receipt[key]
            self.receipt[key] = value
            self.write_origin()
            with self.subTest(key=key, value=value), self.assertRaises(AssertionError):
                read_forward_fire_source(self.source, **self.expected)
            self.receipt[key] = old
        self.write_origin()
        self.source.write_bytes(self.source_bytes + b"changed")
        with self.assertRaises(AssertionError):
            read_forward_fire_source(self.source, **self.expected)

    def test_other_source_core_addon_probe_or_runtime_is_rejected(self):
        for key in self.inputs:
            old = self.inputs[key]
            self.inputs[key] = 1 if key == "two_separate_processes" else "wrong"
            self.write_origin()
            with self.subTest(key=key), self.assertRaises(AssertionError):
                read_forward_fire_source(self.source, **self.expected)
            self.inputs[key] = old

    def test_missing_or_nonindependent_source_process_receipt_is_rejected(self):
        for value in (11, 0, True, None):
            self.receipt["verify_pid"] = value
            self.write_origin()
            with self.subTest(value=value), self.assertRaises(AssertionError):
                read_forward_fire_source(self.source, **self.expected)

    def test_missing_duplicate_local_only_or_false_marker_is_rejected(self):
        marker = self.marker("verify")
        for text in ("", marker * 2, self.marker("seed"), "NATIVE NONDEFAULT FIRE TAG PASS",
                     marker.replace("amount=1", "amount=2"), marker.replace("positiveRetained=true", "positiveRetained=false")):
            (self.work / "verify-console.log").write_text(text, encoding="utf-8")
            with self.subTest(text=text), self.assertRaises(AssertionError):
                self.verify()

    def test_modified_original_or_staged_source_is_rejected(self):
        for path in (self.source, self.copied):
            path.write_bytes(self.source_bytes + b"rewritten")
            with self.subTest(path=path.name), self.assertRaises(AssertionError):
                self.verify()
            path.write_bytes(self.source_bytes)

    def test_changed_missing_empty_or_oversized_destination_seed_is_rejected(self):
        for data in (self.import_bytes + b"rewritten", b"", b"x" * 1_048_577):
            self.imported.write_bytes(data)
            with self.subTest(size=len(data)), self.assertRaises(AssertionError):
                self.verify()
        self.imported.unlink()
        with self.assertRaises(AssertionError):
            self.verify()

    def test_verify_without_seed_snapshot_or_unknown_phase_is_rejected(self):
        with self.assertRaises(AssertionError):
            self.verify(expected=False)
        with self.assertRaises(AssertionError):
            self.verify(phase="restart")


class DamageKeysetEvidenceTest(unittest.TestCase):
    def setUp(self):
        temporary = TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.work = Path(temporary.name)
        self.directory = self.work / "plugins/native-damage-keysets"
        self.directory.mkdir(parents=True)
        self.keys = {"named-fire": ["minecraft:in_fire", "minecraft:on_fire"],
                     "equivalent-direct": ["minecraft:in_fire", "minecraft:on_fire"],
                     "nonfire-direct": ["minecraft:explosion"],
                     "mixed-direct": ["minecraft:explosion", "minecraft:in_fire", "minecraft:on_fire"], "absent": []}
        self.manifest = "".join(f"{name}\t{str(name == 'named-fire').lower()}\t{','.join(keys)}\n"
                                for name, keys in self.keys.items())
        (self.directory / "keys.tsv").write_text(self.manifest, encoding="utf-8")
        for name in self.keys:
            (self.directory / (name + ".bin")).write_bytes(("parser fixture only: " + name).encode())
        for phase in ("seed", "verify"):
            (self.work / f"{phase}-console.log").write_text(self.markers(phase), encoding="utf-8")
        self.seed = require_damage_keyset_evidence(self.work, "seed")

    def markers(self, phase):
        result = f"NATIVE FORWARD FIRE KEYSET PASS phase={phase} named=true exactFireMembers=true\n"
        for name, keys in self.keys.items():
            named = str(name == "named-fire").lower()
            result += (f"NATIVE DAMAGE KEYSET PASS phase={phase} case={name} named={named}"
                       f" material=DIAMOND amount=7 keyCount={len(keys)} legacyPredicate={named}"
                       " copyCloneBinaryParity=true typedPdcPreserved=true seedBytesUnchanged=true symmetricControls=true\n")
        return result

    def test_complete_case_set_and_unchanged_restart_pass(self):
        self.assertEqual(self.seed, require_damage_keyset_evidence(self.work, "verify", self.seed))

    def test_missing_duplicate_or_misclassified_native_case_fails(self):
        lines = self.markers("verify").splitlines(True)
        for log in ("".join(lines[1:]), "".join(lines[:-1]), "".join(lines + [lines[1]]),
                    "".join(lines).replace("legacyPredicate=false", "legacyPredicate=true"),
                    "".join(lines).replace("amount=7", "amount=8")):
            (self.work / "verify-console.log").write_text(log, encoding="utf-8")
            with self.assertRaises(AssertionError):
                require_damage_keyset_evidence(self.work, "verify", self.seed)

    def test_changed_members_or_named_direct_shape_fails(self):
        for text in (self.manifest.replace("equivalent-direct\tfalse", "equivalent-direct\ttrue"),
                     self.manifest.replace("minecraft:explosion", "minecraft:magic"), self.manifest * 2):
            (self.directory / "keys.tsv").write_text(text, encoding="utf-8")
            with self.assertRaises(AssertionError):
                require_damage_keyset_evidence(self.work, "seed")

    def test_replaced_empty_missing_or_extra_native_fixture_fails(self):
        path = self.directory / "mixed-direct.bin"
        for data in (b"rewritten", b"", b"x" * 1_048_577):
            path.write_bytes(data)
            with self.assertRaises(AssertionError):
                require_damage_keyset_evidence(self.work, "verify", self.seed)
        path.unlink()
        with self.assertRaises(AssertionError):
            require_damage_keyset_evidence(self.work, "verify", self.seed)
        path.write_bytes(self.seed[path.name])
        (self.directory / "unexpected.bin").write_bytes(b"extra")
        with self.assertRaises(AssertionError):
            require_damage_keyset_evidence(self.work, "verify", self.seed)

    def test_verify_without_seed_snapshot_or_unknown_phase_fails(self):
        with self.assertRaises(AssertionError):
            require_damage_keyset_evidence(self.work, "verify")
        with self.assertRaises(AssertionError):
            require_damage_keyset_evidence(self.work, "restart", self.seed)


if __name__ == "__main__":
    unittest.main()
