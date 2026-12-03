"""Independent source-chain and restart gates for the disposable native fire probe."""
from __future__ import annotations

import hashlib
import json
from pathlib import Path

MAX_FIXTURE_BYTES = 1_048_576


def bounded_bytes(path: Path) -> bytes:
    if not path.is_file():
        raise AssertionError(f"Required native fire evidence is missing: {path.name}")
    with path.open("rb") as stream:
        data = stream.read(MAX_FIXTURE_BYTES + 1)
    if not 0 < len(data) <= MAX_FIXTURE_BYTES:
        raise AssertionError(f"Native fire evidence has invalid size: {path.name}")
    return data


def read_forward_fire_source(source: Path, *, core_sha256: str, networks_sha256: str,
                             probe_sha256: str, server_sha256: str) -> bytes:
    """Bind the upstream positive fixture to this run's tested core/addon/probe."""
    data = bounded_bytes(source)
    root = source.parent.parent
    receipt = json.loads(bounded_bytes(root / "native-fire-evidence.json"))
    inputs = json.loads(bounded_bytes(root / "inputs.json"))
    expected = {
        "schema": 1, "material": "DIAMOND_SWORD", "amount": 1,
        "positive_nondefault_fire_seed_and_restart": True,
        "seed_fixture_unchanged": True,
        "fixture_bytes": len(data), "fixture_sha256": hashlib.sha256(data).hexdigest(),
    }
    if any(type(receipt.get(k)) is not type(v) or receipt[k] != v for k, v in expected.items()):
        raise AssertionError("Historical fire input is not the proven positive upstream fixture")
    pids = (receipt.get("seed_pid"), receipt.get("verify_pid"))
    if any(type(pid) is not int or pid <= 0 for pid in pids) or pids[0] == pids[1]:
        raise AssertionError("Historical fire input lacks independent upstream JVMs")
    expected_inputs = {
        "minecraft_version": "1.21.11", "two_separate_processes": True,
        "core": core_sha256, "networks": networks_sha256,
        "probe_source_sha256": probe_sha256, "server": server_sha256,
    }
    if any(type(inputs.get(k)) is not type(v) or inputs[k] != v for k, v in expected_inputs.items()):
        raise AssertionError("Historical fire input is not bound to the same tested source and binaries")
    return data


def require_forward_fire_evidence(work: Path, phase: str, source: Path, source_bytes: bytes,
                                  expected_import: bytes | None = None) -> bytes:
    """Require actual forward-import evidence and preserve both old and new seeds."""
    if phase not in ("seed", "verify") or (phase == "verify" and expected_import is None):
        raise AssertionError("Forward fire evidence requires a seed and separate verify phase")
    marker = (f"NATIVE FORWARD FIRE TAG PASS phase={phase}"
              " source=Purpur-1.21.11 destination=Paper-26.3 material=DIAMOND_SWORD amount=1"
              " positiveRetained=true typedOwnerLedgerPayloadPreserved=true cloneBinaryParity=true"
              " sourceBytesUnchanged=true productionPredicateAndControls=true")
    log = (work / f"{phase}-console.log").read_text(encoding="utf-8")
    if log.count(marker) != 1:
        raise AssertionError(f"Expected one complete native forward fire result in {phase}")
    copied = work / "plugins/native-nondefault-fire-from-1.21.11.bin"
    if bounded_bytes(source) != source_bytes or bounded_bytes(copied) != source_bytes:
        raise AssertionError("Forward fire diagnostics rewrote the original or staged input")
    imported = bounded_bytes(work / "plugins/native-fire-forward-imported-item.bin")
    if expected_import is not None and imported != expected_import:
        raise AssertionError("Forward fire destination seed changed across separate JVMs")
    return imported


def require_damage_keyset_evidence(work: Path, phase: str,
                                   expected: dict[str, bytes] | None = None) -> dict[str, bytes]:
    """Reject missing/misclassified direct-set cases or a replaced native seed."""
    if phase not in ("seed", "verify") or (phase == "verify" and expected is None):
        raise AssertionError("Keyset evidence requires a seed and separate verify phase")
    directory = work / "plugins/native-damage-keysets"
    case_names = {"named-fire", "equivalent-direct", "nonfire-direct", "mixed-direct", "absent"}
    wanted_files = {"keys.tsv", *(name + ".bin" for name in case_names)}
    if not directory.is_dir() or {p.name for p in directory.iterdir()} != wanted_files:
        raise AssertionError("Native keyset fixture set is incomplete or unexpected")
    snapshots = {name: bounded_bytes(directory / name) for name in sorted(wanted_files)}
    rows = [line.split("\t") for line in snapshots["keys.tsv"].decode("utf-8").splitlines()]
    if len(rows) != 5 or any(len(row) != 3 for row in rows) or {row[0] for row in rows} != case_names:
        raise AssertionError("Native keyset membership receipt has missing/duplicate cases")
    keys = {}
    for name, named, members in rows:
        if named != str(name == "named-fire").lower():
            raise AssertionError("Native keyset receipt confused named and direct representation")
        values = members.split(",") if members else []
        if values != sorted(set(values)) or len(values) > 65:
            raise AssertionError("Native keyset members are duplicated, unordered or unbounded")
        keys[name] = values
    fire = keys["named-fire"]
    if (not fire or len(fire) > 64 or "minecraft:explosion" in fire
            or keys["equivalent-direct"] != fire or keys["nonfire-direct"] != ["minecraft:explosion"]
            or keys["mixed-direct"] != sorted([*fire, "minecraft:explosion"]) or keys["absent"]):
        raise AssertionError("Native direct/fire/mixed membership controls are not distinct")
    log = (work / f"{phase}-console.log").read_text(encoding="utf-8")
    modern = f"NATIVE FORWARD FIRE KEYSET PASS phase={phase} named=true exactFireMembers=true"
    if log.count(modern) != 1:
        raise AssertionError("Forward-imported fire item lacks positive modern named-tag proof")
    for name in sorted(case_names):
        named = str(name == "named-fire").lower()
        marker = (f"NATIVE DAMAGE KEYSET PASS phase={phase} case={name} named={named}"
                  f" material=DIAMOND amount=7 keyCount={len(keys[name])} legacyPredicate={named}"
                  " copyCloneBinaryParity=true typedPdcPreserved=true seedBytesUnchanged=true symmetricControls=true")
        if log.count(marker) != 1:
            raise AssertionError(f"Missing or invalid native keyset evidence for {name}/{phase}")
    if expected is not None and snapshots != expected:
        raise AssertionError("Native damage-keyset seed changed across separate JVMs")
    return snapshots
