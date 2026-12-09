#!/usr/bin/env python3
"""Exercise Quantum Storage persistence across two clean Paper/Purpur JVMs.

Runs only in an isolated GitHub Actions world; never reads user/server worlds.
The seed process creates and explicitly saves a Slimefun block + inventory,
then shuts down cleanly. A second process uses the SAME on-disk world and
Slimefun database to verify stored quantity/PDC and serialize the block drop.
"""
from __future__ import annotations

import hashlib
import json
import os
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

from crafter_manager_runtime_probe import SERVER_SHA256, digest
from native_fire_forward_evidence import (read_forward_fire_source, require_forward_fire_evidence,
                                          require_damage_keyset_evidence)
from native_map_compatibility_evidence import require_map_evidence

ROOT = Path(__file__).resolve().parents[1]
PAPER_26_3_SHA256 = "c17450c3335aabd95e3e65524a4f945e979d7d79ee65a80b002d1a559c6d7bb3"


def check_inputs(server: Path, metadata_path: Path | None) -> str:
    if metadata_path is None:
        if digest(server) != SERVER_SHA256:
            raise SystemExit("Expected exact pinned Purpur 1.21.11 build 2568")
        return "1.21.11"

    metadata = json.loads(metadata_path.read_text(encoding="utf-8"))
    expected = metadata["downloads"]["server:default"]["checksums"]["sha256"]
    if (metadata.get("minecraft_version"), metadata.get("id")) != ("26.3", 176):
        raise SystemExit("Expected exact Paper 26.3 build 176 metadata")
    if expected.lower() != PAPER_26_3_SHA256 or digest(server) != PAPER_26_3_SHA256:
        raise SystemExit("Paper 26.3 build 176 digest differs from pinned test server")
    return "26.3"


def start_server(java: str, server: Path, work: Path, phase: str) -> int:
    phase_file = work / "plugins/quantum-restart-phase.txt"
    result_file = work / "plugins/quantum-restart-result.txt"
    log_path = work / f"{phase}-console.log"
    phase_file.write_text(phase + "\n", encoding="utf-8")
    result_file.unlink(missing_ok=True)

    with log_path.open("w", encoding="utf-8") as log:
        process = subprocess.Popen(
            [java, "-Dterminal.jline=false", "-Dterminal.ansi=false",
             "-Xms256M", "-Xmx1500M", "-jar", str(server), "--nogui"],
            cwd=work,
            stdin=subprocess.PIPE,
            stdout=log,
            stderr=subprocess.STDOUT,
        )
        pid = process.pid
        try:
            process.wait(timeout=210)
        except subprocess.TimeoutExpired:
            try:
                process.communicate(input=b"stop\n", timeout=30)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait()
            raise SystemExit(f"Quantum restart phase {phase} exceeded runtime deadline")

    if process.returncode != 0 or not result_file.is_file():
        raise SystemExit(
            f"Quantum restart {phase}: server exited {process.returncode} without probe result; "
            f"inspect {log_path}"
        )
    result = result_file.read_text(encoding="utf-8").strip()
    (work / f"{phase}-result.txt").write_text(result + "\n", encoding="utf-8")
    print(f"Quantum restart {phase} JVM pid={pid}: {result}", flush=True)
    if not result.startswith(f"PASS: {phase} "):
        raise SystemExit(f"Quantum restart {phase} failed: {result}; inspect {log_path}")
    return pid


def require_nondefault_fire_evidence(work: Path, phase: str, expected: bytes | None = None) -> bytes:
    """Reject a skipped positive check or a rewritten restart fixture independently."""
    if phase not in ("seed", "verify") or (phase == "verify" and expected is None):
        raise AssertionError("Positive fire evidence requires a seed and a separate verify phase")
    marker = (f"NATIVE NONDEFAULT FIRE TAG PASS phase={phase}"
              " material=DIAMOND_SWORD amount=1 positiveAfterCopy=true"
              " cloneBinaryParity=true typedOwnerLedgerPayloadPreserved=true"
              " nativeBytesUnchanged=true productionPredicateAndControls=true")
    log = (work / f"{phase}-console.log").read_text(encoding="utf-8")
    if log.count(marker) != 1:
        raise AssertionError(f"Expected one complete positive nondefault fire result in {phase}")
    fixture = work / "plugins/native-nondefault-fire-resistance-item.bin"
    if not fixture.is_file() or not (0 < fixture.stat().st_size <= 1_048_576):
        raise AssertionError("Missing/invalid native positive fire seed fixture")
    actual = fixture.read_bytes()
    if expected is not None and actual != expected:
        raise AssertionError("Positive fire seed fixture changed across separate JVM verification")
    return actual


def require_portable_model_evidence(work, phase, expected=None):
    marker = (f"NATIVE PORTABLE QUANTUM MODEL REFRESH PASS phase={phase}"
              " legacyAliases=true typedLedger=true allModelLanes=true originalUnchanged=true")
    log = (work / f"{phase}-console.log").read_text(encoding="utf-8")
    if log.count(marker) != 1:
        raise SystemExit("Missing unique native portable model refresh receipt: " + phase)
    fixtures = {}
    for name in ("native-portable-model-before.bin", "native-portable-model-after.bin"):
        path = work / "plugins" / name
        if not path.is_file() or path.is_symlink() or not 0 < path.stat().st_size <= 1024 * 1024:
            raise SystemExit("Missing or invalid native portable fixture: " + name)
        fixtures[name] = path.read_bytes()
    if len(set(fixtures.values())) != 2:
        raise SystemExit("Portable refresh before and after must differ")
    if expected is not None and fixtures != expected:
        raise SystemExit("Native portable fixtures changed during restart")
    return fixtures


def require_long_restart_evidence(work: Path, phase: str, expected: bytes | None = None) -> bytes:
    if phase not in ("seed", "verify") or (phase == "verify" and expected is None):
        raise AssertionError("Long storage evidence requires seed and independent verify")
    marker = (f"NATIVE QUANTUM LONG RESTART PASS phase={phase}"
              " stored=70368744177665 tier=14 exactTemplate=true output=17")
    if phase == "verify":
        marker += " next=70368744177666 coldCache=true"
    log = (work / f"{phase}-console.log").read_text(encoding="utf-8")
    if log.count(marker) != 1:
        raise AssertionError(f"Missing or duplicate real tier-14 long restart evidence in {phase}")
    fixture = work / "plugins/native-quantum-long-template.bin"
    if not fixture.is_file() or not (0 < fixture.stat().st_size <= 1_048_576):
        raise AssertionError("Missing/invalid tier-14 native template")
    actual = fixture.read_bytes()
    if expected is not None and actual != expected:
        raise AssertionError("Tier-14 seed template was rewritten across restart")
    return actual


def main() -> None:
    if len(sys.argv) not in (5, 8):
        raise SystemExit(
            "Usage: quantum_restart_runtime_probe.py "
            "<core.jar> <networks.jar> <server.jar> <new-work-dir> "
            "[paper-26.3-build-metadata.json purpur-1.21.11-native-map.bin purpur-positive-fire.bin]"
        )
    core, networks, server, work = [Path(p).resolve() for p in sys.argv[1:5]]
    metadata = Path(sys.argv[5]).resolve() if len(sys.argv) >= 6 else None
    historical_map = Path(sys.argv[6]).resolve() if len(sys.argv) == 8 else None
    historical_fire = Path(sys.argv[7]).resolve() if len(sys.argv) == 8 else None
    if historical_map is not None:
        if not historical_map.is_file() or not (0 < historical_map.stat().st_size <= 1_048_576):
            raise SystemExit("Missing/invalid exact Purpur 1.21.11 native map fixture")
        if not metadata:
            raise SystemExit("Cross-version map input requires pinned Paper 26.3 metadata")
    version = check_inputs(server, metadata)
    fire_source = None if historical_fire is None else read_forward_fire_source(
        historical_fire, core_sha256=digest(core), networks_sha256=digest(networks),
        probe_sha256=digest(ROOT / "tests/runtime/QuantumRestartProbe.java"),
        server_sha256=SERVER_SHA256)

    work.mkdir(parents=True, exist_ok=False)
    java_home = Path(os.environ["JAVA_HOME"]) / "bin"
    java, javac = str(java_home / "java"), str(java_home / "javac")

    # Paperclip's exact Mojang input, taken from the already-pinned server JAR.
    with zipfile.ZipFile(server) as archive:
        expected, url, name = archive.read("META-INF/download-context").decode().strip().split("\t")
    if Path(name).name != name or not url.startswith("https://piston-data.mojang.com/"):
        raise SystemExit("Unexpected Paperclip download context")
    cache = work / "cache"
    cache.mkdir()
    subprocess.run(
        ["curl", "--fail", "--location", "--silent", "--show-error",
         "--retry", "2", "--retry-all-errors", "--retry-delay", "1",
         "--continue-at", "-", "--max-time", "240",
         url, "--output", str(cache / name)],
        check=True,
    )
    if digest(cache / name) != expected:
        raise SystemExit("Pinned Mojang server input checksum mismatch")
    with (work / "patch.log").open("w", encoding="utf-8") as patch_log:
        subprocess.run(
            [java, "-Dpaperclip.patchonly=true", "-jar", str(server)],
            cwd=work, stdout=patch_log, stderr=subprocess.STDOUT,
            timeout=120, check=True,
        )

    plugins = work / "plugins"
    plugins.mkdir(exist_ok=True)
    (plugins / "bStats").mkdir(exist_ok=True)
    (plugins / "bStats/config.yml").write_text("enabled: false\n", encoding="utf-8")
    shutil.copyfile(core, plugins / "Slimefun.jar")
    shutil.copyfile(networks, plugins / "Networks.jar")
    if historical_map is not None:
        # Read-only historical bytes supplied by the SAME CI run\x27s pinned Purpur job.
        # Never mutate the source snapshot or claim the native tint persists.
        shutil.copyfile(historical_map, plugins / "native-map-tint-from-1.21.11.bin")
    if fire_source is not None:
        (plugins / "native-nondefault-fire-from-1.21.11.bin").write_bytes(fire_source)

    classes = work / "restart-probe-classes"
    classpath = os.pathsep.join(
        map(str, [core, networks, *sorted((work / "libraries").rglob("*.jar"))])
    )
    probe_sources = [ROOT / "tests/runtime/QuantumRestartProbe.java", ROOT / "tests/runtime/MetadataCompatibilityProbe.java"]
    if version == "26.3":
        probe_sources.append(ROOT / "tests/runtime/DamageKeysetProbe26_3.java")
    subprocess.run(
        [javac, "--release", "25" if version == "26.3" else "21",
         "-cp", classpath, "-d", str(classes),
         *map(str, probe_sources)],
        check=True,
    )
    with zipfile.ZipFile(plugins / "QuantumRestartProbe.jar", "w") as archive:
        for path in sorted(classes.rglob("*.class")):
            archive.write(path, path.relative_to(classes))
        archive.writestr(
            "plugin.yml",
            'name: QuantumRestartProbe\nversion: 1.0\n'
            'main: networksprobe.QuantumRestartProbe\napi-version: "1.21"\n'
            'depend: [Slimefun, Networks]\n',
        )

    (work / "eula.txt").write_text("eula=true\n", encoding="utf-8")
    (work / "server.properties").write_text(
        "online-mode=false\nserver-ip=127.0.0.1\nserver-port=0\n"
        "level-name=fixture\nlevel-type=minecraft:flat\n"
        "generate-structures=false\nview-distance=2\nsimulation-distance=2\n",
        encoding="utf-8",
    )
    (work / "inputs.json").write_text(
        json.dumps({
            "minecraft_version": version,
            "core": digest(core),
            "networks": digest(networks),
            "server": digest(server),
            "mojang_input": expected,
            "two_separate_processes": True,
            "probe_source_sha256": digest(ROOT / "tests/runtime/QuantumRestartProbe.java"),
            "map_probe_source_sha256": digest(ROOT / "tests/runtime/MetadataCompatibilityProbe.java"),
            "keyset_probe_source_sha256": digest(ROOT / "tests/runtime/DamageKeysetProbe26_3.java") if version == "26.3" else None,
            "historical_map_1_21_11_sha256": digest(historical_map) if historical_map else None,
            "historical_fire_1_21_11_sha256": hashlib.sha256(fire_source).hexdigest() if fire_source else None,
        }, indent=2) + "\n",
        encoding="utf-8",
    )

    seed_pid = start_server(java, server, work, "seed")
    long_seed = require_long_restart_evidence(work, "seed")
    portable_seed = require_portable_model_evidence(work, "seed")
    fire_seed = require_nondefault_fire_evidence(work, "seed")
    map_seed = require_map_evidence(work, "seed")
    forward_seed = None if historical_fire is None else require_forward_fire_evidence(
        work, "seed", historical_fire, fire_source)
    keyset_seed = require_damage_keyset_evidence(work, "seed") if version == "26.3" else None
    # Do not guess Paper's world-directory layout. The real persistence check
    # is loading the Slimefun record, inventory and physical block in the
    # second independent process, using this unchanged working directory.
    verify_pid = start_server(java, server, work, "verify")
    if seed_pid == verify_pid:
        raise SystemExit("Expected independent Java server processes")
    require_long_restart_evidence(work, "verify", long_seed)
    require_portable_model_evidence(work, "verify", portable_seed)
    (work / "native-portable-model-evidence.json").write_text(
        json.dumps({
            "schema": 1, "result": "PASS", "seed_pid": seed_pid, "verify_pid": verify_pid,
            "fixtures": {name: {"bytes": len(data), "sha256": hashlib.sha256(data).hexdigest()}
                         for name, data in sorted(portable_seed.items())},
            "scope": "detached portable legacy PDC model preparation and native codec restart, not live publication",
        }, indent=2) + "\n", encoding="utf-8")
    (work / "native-quantum-long-restart-evidence.json").write_text(
        json.dumps({
            "schema": 1, "tier": 14, "seed_pid": seed_pid, "verify_pid": verify_pid,
            "stored_before_and_after_restart": 70368744177665,
            "stored_after_next_admission": 70368744177666,
            "unchanged_output": 17, "cold_cache": True,
            "template_bytes": len(long_seed), "template_sha256": hashlib.sha256(long_seed).hexdigest(),
            "scope": "clean two-process registered-tier restart; not crash-atomic or live-world proof",
        }, indent=2) + "\n", encoding="utf-8")
    require_nondefault_fire_evidence(work, "verify", fire_seed)
    require_map_evidence(work, "verify", map_seed)
    (work / "native-map-compatibility-evidence.json").write_text(
        json.dumps({
            "schema": 1, "cases": 3, "amount": 7,
            "seed_pid": seed_pid, "verify_pid": verify_pid,
            "baseline_tints_and_view_identity": True, "renderer_pixels_exact": True,
            "typed_pdc_exact": True, "seed_fixtures_unchanged": True,
            "fixtures": {name: {"bytes": len(data), "sha256": hashlib.sha256(data).hexdigest()}
                         for name, data in sorted(map_seed.items())},
            "scope": "native map metadata and renderer callback; not connected-client or world-downgrade proof",
        }, indent=2) + "\n", encoding="utf-8")
    if keyset_seed is not None:
        require_damage_keyset_evidence(work, "verify", keyset_seed)
        (work / "native-damage-keyset-evidence.json").write_text(
            json.dumps({
                "schema": 1, "cases": 5, "seed_pid": seed_pid, "verify_pid": verify_pid,
                "legacy_named_only": True, "representation_preserved": True,
                "seed_fixtures_unchanged": True,
                "fixtures": {name: {"bytes": len(data), "sha256": hashlib.sha256(data).hexdigest()}
                             for name, data in sorted(keyset_seed.items())},
                "scope": "native metadata/predicate characterization; not dropped-item damage immunity",
            }, indent=2) + "\n", encoding="utf-8")
    if historical_fire is not None:
        require_forward_fire_evidence(work, "verify", historical_fire, fire_source, forward_seed)
        (work / "native-fire-forward-evidence.json").write_text(
            json.dumps({
                "schema": 1, "source": "Purpur-1.21.11", "destination": "Paper-26.3",
                "material": "DIAMOND_SWORD", "amount": 1,
                "positive_forward_import_and_restart": True,
                "seed_pid": seed_pid, "verify_pid": verify_pid,
                "source_bytes": len(fire_source), "source_sha256": hashlib.sha256(fire_source).hexdigest(),
                "imported_bytes": len(forward_seed), "imported_sha256": hashlib.sha256(forward_seed).hexdigest(),
                "source_unchanged": True, "imported_seed_unchanged": True,
                "scope": "synthetic forward import; not downgrade or historical-world rollback",
            }, indent=2) + "\n", encoding="utf-8")
    (work / "native-fire-evidence.json").write_text(
        json.dumps({
            "schema": 1,
            "material": "DIAMOND_SWORD",
            "amount": 1,
            "positive_nondefault_fire_seed_and_restart": True,
            "seed_pid": seed_pid,
            "verify_pid": verify_pid,
            "fixture_bytes": len(fire_seed),
            "fixture_sha256": hashlib.sha256(fire_seed).hexdigest(),
            "seed_fixture_unchanged": True,
            "scope": "runtime-local synthetic item; not cross-version rollback",
        }, indent=2) + "\n",
        encoding="utf-8",
    )

    print(
        f"PASS: Quantum Storage persisted data was recovered after full JVM restart "
        f"on {version}; seed pid={seed_pid}, verify pid={verify_pid}",
        flush=True,
    )


if __name__ == "__main__":
    main()
