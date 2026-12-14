#!/usr/bin/env python3
"""Native three-JVM drawer Doctor qualification on a disposable Paper fixture.

The real addon seeds its SQLite ledger, the actual core console command
migrates it in maintenance-only mode, and ordinary Networks reopens the
same saved state. Never pass a production server directory.
"""
from __future__ import annotations

import argparse
from contextlib import closing
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import sqlite3
import subprocess
import sys
import time
import zipfile

ROOT = Path(__file__).resolve().parents[1]
CORE_HEAD = "3cb1302d8965ab8142cd633b852faf8c93bfdbee"
# PR checkout used this merge commit; its tree is exactly CORE_HEAD.
CORE_BUILT_COMMIT = "f4898309dc09da438c4d385c77259a923257399e"
# The calling same-run job records the exact rebuilt Networks source and JAR hash.
PAPER_SHA256 = "2279e4e07120679c8847eee24565b37494b8189b7fd9f33767a3757f2f041364"
MAP_SHA256 = "b7f8a5c3fc7ff2d1f377c84c4d7792301fbc0dde313dc28da0a93abcdf01972c"
OWNER = "00000000-0000-0000-0000-000000000084"
MAXIMUM = 2147483647
RECEIPT = "CargoStorageUnits.texture-refresh.tsv"


def require(condition: bool, reason: str) -> None:
    if not condition:
        raise RuntimeError(reason)


def sha(path: Path) -> str:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def snapshot(db: Path) -> dict:
    require(db.is_file(), "Missing stopped drawer database")
    # A new observer reads the saved state after the server has stopped.
    with closing(sqlite3.connect(db.resolve().as_uri() + "?mode=ro", uri=True)) as sql:
        require(sql.execute("PRAGMA integrity_check").fetchall() == [("ok",)], "Drawer database integrity")
        require(not sql.execute("PRAGMA foreign_key_check").fetchall(), "Drawer foreign key violation")
        return {
            "containers": sql.execute("SELECT * FROM Container ORDER BY ContainerID").fetchall(),
            "stock": sql.execute("SELECT * FROM ItemStored ORDER BY ContainerID, ItemID").fetchall(),
            "environment": sql.execute("SELECT * FROM Environment ORDER BY VarName").fetchall(),
            "templates": dict(sql.execute("SELECT ItemID, Item FROM ItemStack ORDER BY ItemID")),
        }


def read_ids(path: Path) -> dict[str, str]:
    rows = dict(line.split("=", 1) for line in path.read_text().splitlines() if line and not line.startswith("#"))
    require(set(rows) == {"placed", "portable", "wire", "steel", "vanilla"}, "Fixture identity manifest")
    require(all(re.fullmatch(r"0|[1-9][0-9]*", value) for value in rows.values()), "Noncanonical fixture IDs")
    require(rows["placed"] != rows["portable"] and len({rows["wire"], rows["steel"], rows["vanilla"]}) == 3,
            "Fixture ID collision")
    return rows


def require_seed(state: dict, ids: dict[str, str]) -> None:
    require(set(state["templates"]) == {ids["wire"], ids["steel"], ids["vanilla"]}, "Unexpected original templates")
    headers = {row[0]: row[1:] for row in state["containers"]}
    require(set(headers) == {ids["placed"], ids["portable"]}, "Unexpected original containers")
    for key, placed in (("placed", 1), ("portable", 0)):
        owner, tier, flag, location = headers[ids[key]]
        require(owner == OWNER and tier == 12 and flag == placed and bool(location), "Original drawer header differs")
    expected = {
        (ids["placed"], ids["wire"], str(MAXIMUM)),
        (ids["portable"], ids["wire"], "19"),
        (ids["placed"], ids["steel"], "7"),
        (ids["portable"], ids["vanilla"], "13"),
    }
    require(set(state["stock"]) == expected and len(state["stock"]) == len(expected), "Original stock differs")


def require_repair(before: dict, after: dict, wire: str) -> None:
    for table in ("containers", "stock", "environment"):
        require(after[table] == before[table], f"Doctor changed {table}")
    require(set(after["templates"]) == set(before["templates"]), "Doctor changed template identity set")
    changed = {key for key, value in before["templates"].items() if after["templates"][key] != value}
    require(changed == {wire}, "Doctor must change exactly the historical wire template")


def maintenance_mode(config: Path, enabled: bool) -> None:
    original = config.read_text()
    old, new = ("false", "true") if enabled else ("true", "false")
    updated, count = re.subn(r"(?m)^([ \t]+doctor-maintenance-only:[ \t]*)" + old + r"([ \t]*)$",
                            lambda match: match.group(1) + new + match.group(2), original)
    require(count == 1, "Missing or ambiguous saved Networks maintenance option")
    config.write_text(updated)


def boot(root: Path, java: Path, stage: str) -> int:
    plugins = root / "plugins"
    proof = plugins / "native-drawer-doctor-result.txt"
    proof.unlink(missing_ok=True)
    (plugins / "native-drawer-doctor-phase.txt").write_text(stage + "\n")
    log_path = root / f"{stage}-console.log"
    with log_path.open("w", encoding="utf-8") as log:
        child = subprocess.Popen(
            [str(java), "-Dnetworks.native.drawer.doctor=disposable", "-Dterminal.jline=false",
             "-Dterminal.ansi=false", "-Xms256M", "-Xmx1800M", "-jar", "server.jar", "--nogui"],
            cwd=root, stdin=subprocess.PIPE, stdout=log, stderr=subprocess.STDOUT)
        try:
            child.wait(timeout=740 if stage == "repair" else 240)
        finally:
            if child.poll() is None:
                try:
                    child.communicate(input=b"stop\n", timeout=40)
                except subprocess.TimeoutExpired:
                    child.kill()
                    child.wait(timeout=20)
    output = log_path.read_text(encoding="utf-8", errors="replace")
    if child.returncode != 0 or not proof.is_file() or proof.read_text().strip() != f"PASS {stage}":
        print("\n".join(output.splitlines()[-120:]), flush=True)
        raise RuntimeError(f"Native {stage} did not complete cleanly: {log_path}")
    require(output.count(f"NATIVE_DRAWER_DOCTOR_PASS {stage}") == 1
            and "NATIVE_DRAWER_DOCTOR_FAIL" not in output, f"Native {stage} oracle differs")
    require(not re.search(r"\bERROR\b|SQLITE_CONSTRAINT|unclean database shutdown|Accessing poi chunk off-main",
                          output, re.IGNORECASE), f"Native {stage} contains runtime errors, including shutdown")
    if stage == "repair":
        require(output.count("Networks private drawer numeric Doctor verified 1 template(s).") == 1,
                "Addon final readback/retirement was not verified")
    return child.pid


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("core", "networks", "server", "work-dir", "java-home"):
        parser.add_argument("--" + name, type=Path, required=True)
    parser.add_argument("--core-head", required=True)
    parser.add_argument("--networks-head", required=True)
    parser.add_argument("--core-sha256", required=True)
    parser.add_argument("--networks-sha256", required=True)
    args = parser.parse_args()
    require(args.core_head == CORE_HEAD, "Not the exact v84 integration source")
    require(re.fullmatch(r"[0-9a-f]{40}", args.networks_head) is not None, "Exact Networks source missing")
    for path, digest in ((args.core, args.core_sha256), (args.networks, args.networks_sha256),
                         (args.server, PAPER_SHA256)):
        require(path.is_file() and zipfile.is_zipfile(path) and sha(path) == digest, f"Input SHA mismatch: {path}")
    with zipfile.ZipFile(args.core) as jar:
        require(hashlib.sha256(jar.read("item-models.yml")).hexdigest() == MAP_SHA256, "Exact v84 model map mismatch")
        properties = dict(line.split("=", 1) for line in jar.read("git.properties").decode().splitlines()
                          if line and not line.startswith("#") and "=" in line)
        require(properties.get("git.source.commit") == CORE_BUILT_COMMIT
                and properties.get("git.build.version") == "4.1.84", "Embedded exact v84 source/version mismatch")
    root = args.work_dir.resolve()
    root.mkdir(parents=True, exist_ok=False)
    java = args.java_home.resolve() / "bin/java"
    javac = args.java_home.resolve() / "bin/javac"
    shutil.copyfile(args.server, root / "server.jar")
    with zipfile.ZipFile(args.server) as jar:
        expected, url, name = jar.read("META-INF/download-context").decode().strip().split("\t")
    require(re.fullmatch(r"[0-9a-f]{64}", expected) is not None
            and Path(name).name == name and url.startswith("https://piston-data.mojang.com/"),
            "Unexpected pinned Paperclip context")
    cache = root / "cache"
    cache.mkdir()
    subprocess.run(["curl", "--fail", "--location", "--silent", "--show-error", "--retry", "2",
                    "--retry-all-errors", "--max-time", "240", url, "--output", str(cache / name)], check=True)
    require(sha(cache / name) == expected, "Pinned Mojang input checksum differs")
    with (root / "bootstrap.log").open("w", encoding="utf-8") as log:
        subprocess.run([str(java), "-Dpaperclip.patchonly=true", "-jar", "server.jar"],
                       cwd=root, stdout=log, stderr=subprocess.STDOUT, timeout=240, check=True)
    libraries = sorted((root / "libraries").rglob("*.jar"))
    require(bool(libraries), "Paper API libraries unavailable")
    classes = root / "probe-classes"
    classes.mkdir()
    subprocess.run([str(javac), "--release", "25", "-cp",
                    os.pathsep.join(map(str, [args.core.resolve(), args.networks.resolve(), *libraries])),
                    "-d", str(classes), str(ROOT / "tests/runtime/NativeDrawerDoctorProbe.java")],
                   timeout=180, check=True)
    plugins = root / "plugins"
    (plugins / "bStats").mkdir(parents=True)
    (plugins / "bStats/config.yml").write_text("enabled: false\n")
    shutil.copyfile(args.core, plugins / "Slimefun.jar")
    shutil.copyfile(args.networks, plugins / "Networks.jar")
    shutil.copyfile(ROOT / "tests/runtime/fixtures/v84-drawer-legacy-alias.properties",
                    plugins / "native-drawer-doctor-legacy-alias.properties")
    with zipfile.ZipFile(plugins / "NativeDrawerDoctorProbe.jar", "w") as jar:
        for compiled in sorted(classes.rglob("*.class")):
            jar.write(compiled, compiled.relative_to(classes))
        jar.writestr("plugin.yml", "name: NativeDrawerDoctorProbe\nversion: 1.0\n"
                     "main: networksprobe.NativeDrawerDoctorProbe\napi-version: '1.21'\n"
                     "depend: [Slimefun, Networks]\n")
    (root / "eula.txt").write_text("eula=true\n")
    (root / "server.properties").write_text(
        "online-mode=false\nserver-ip=127.0.0.1\nserver-port=0\nlevel-name=drawer-doctor-disposable\n"
        "level-type=minecraft:flat\ngenerate-structures=false\nview-distance=2\nsimulation-distance=2\n"
        'generator-settings={"layers":[{"block":"minecraft:bedrock","height":1},'
        '{"block":"minecraft:stone","height":2},{"block":"minecraft:grass_block","height":1}],'
        '"biome":"minecraft:plains"}\nspawn-protection=0\npause-when-empty-seconds=-1\n')
    (root / "bukkit.yml").write_text("settings:\n  allow-end: false\n")
    evidence = {"core_head": args.core_head, "core_built_commit": CORE_BUILT_COMMIT,
                "networks_head": args.networks_head, "mojang_sha256": expected,
                "core_sha256": args.core_sha256, "networks_sha256": args.networks_sha256,
                "server_sha256": PAPER_SHA256, "map_sha256": MAP_SHA256}
    manifest = root / "inputs.json"
    manifest.write_text(json.dumps(evidence, indent=2) + "\n")

    db = plugins / "Networks/CargoStorageUnits.db"
    config = plugins / "Networks/config.yml"
    seed_pid = boot(root, java, "seed")
    ids = read_ids(plugins / "native-drawer-doctor-ids.properties")
    before = snapshot(db)
    require_seed(before, ids)
    (root / "seed-ledger.json").write_text(json.dumps(before, indent=2))
    maintenance_mode(config, True)
    repair_pid = boot(root, java, "repair")
    after = snapshot(db)
    require_repair(before, after, ids["wire"])
    (root / "repaired-ledger.json").write_text(json.dumps(after, indent=2))
    require(not (db.parent / RECEIPT).exists() and not (db.parent / (RECEIPT + ".tmp")).exists()
            and not (db.parent / "CargoStorageUnits.doctor-completion.pending").exists()
            and not (plugins / "Slimefun/networks-drawers.pending").exists(), "Pending migration receipt survived")
    archives = list(db.parent.glob(RECEIPT + ".archive-*"))
    require(len(archives) == 1 and archives[0].name.endswith(sha(archives[0])),
            "Missing exact archived before-image receipt")
    require(before["templates"][ids["wire"]].encode() in archives[0].read_bytes(),
            "Archived receipt did not retain the old serialized template")
    backups = list((db.parent / "doctor-drawer-backups").glob("*/verified-before-images"))
    require(len(backups) == 1 and snapshot(backups[0].parent / db.name) == before,
            "Independent pre-migration backup differs from stopped original")
    (plugins / "native-drawer-doctor-wire-before.txt").write_text(before["templates"][ids["wire"]])
    (plugins / "native-drawer-doctor-wire-after.txt").write_text(after["templates"][ids["wire"]])
    maintenance_mode(config, False)
    verify_pid = boot(root, java, "verify")
    require(len({seed_pid, repair_pid, verify_pid}) == 3, "Three separate server JVMs required")
    require(snapshot(db) == after, "Ordinary restart mutated the verified ledger")
    evidence.update(result="PASS", seed_pid=seed_pid, repair_pid=repair_pid, verify_pid=verify_pid,
                    changed_templates=1, archive_sha256=sha(archives[0]),
                    placed_amount=MAXIMUM + 7, portable_amount=32)
    manifest.write_text(json.dumps(evidence, indent=2) + "\n")
    print("PASS: native exact v84 Networks Doctor, one model-only change, conserved placed/portable stock, clean ordinary restart")


if __name__ == "__main__":
    main()
