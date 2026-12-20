#!/usr/bin/env python3
"""Native three-JVM drawer Doctor qualification on a disposable Paper fixture.

The real addon seeds its SQLite ledger, the actual core console command
migrates it in maintenance-only mode, and ordinary Networks reopens the
same saved state. Never pass a production server directory.
"""
from __future__ import annotations

import argparse
import base64
from contextlib import closing
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import sqlite3
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[1]
PUBLISHED_CORE = "30b31120b0ed79c32efc7d5d83e605c756a02047"
PUBLISHED_SHA256 = "a82b1f0b55173f4321d7e76df17a2bcfe952c7a20c8a9579c97ea83113f14fc0"
ITEM_UPDATE_CORE = "57184d9446be8751866e30c4a1aca764f0421b38"
CORE_HEAD = "3cb1302d8965ab8142cd633b852faf8c93bfdbee"
# PR checkout used this merge commit; its tree is exactly CORE_HEAD.
CORE_BUILT_COMMIT = "f4898309dc09da438c4d385c77259a923257399e"
# The calling same-run job records the exact rebuilt Networks source and JAR hash.
PAPER_PINS = {
    "26.3-273": "2279e4e07120679c8847eee24565b37494b8189b7fd9f33767a3757f2f041364",
    "26.4-64": "0836f9303b8a4e5b251c6029965f81447105d6123247a9e53ed9c212a47a6bea",
}
# Published IE2 2.0.24 and its exact Libby dependencies. Keep out of the Networks classpath.
IE2_PINS = {
    "SF_InfinityExpansion2.0.24.jar": "2f710d8c00eed6efa329d1e0e5ae9ee8622f936335acfdd4c04df05a7cb39840",
    "kotlin-stdlib-2.3.21.jar": "6f64eac736db9434dd6925b4a518b9d1d17177652320c37916cf9ba3ce7d7d7a",
    "kotlin-reflect-2.3.21.jar": "33e37d9dfa86c7a29ab34e975b5f4a1287b458878611051f3485652220c1a2cb",
}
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


def ledger_digest(sql: sqlite3.Connection) -> str:
    """Recompute the owner's typed SHA-256 from an independent stopped-server observation."""
    digest = hashlib.sha256()

    def put(value: str) -> None:
        raw = value.encode("utf-8")
        digest.update(len(raw).to_bytes(4, "big"))
        digest.update(raw)

    for table, columns in (
        ("ItemStack", ()),
        ("Container", ("ContainerID", "PlayerUUID", "SizeType", "IsPlaced", "LastLocation")),
        ("ItemStored", ("ContainerID", "ItemID", "Amount")),
        ("Environment", ("VarName", "VarValue")),
    ):
        put(table)
        if table == "ItemStack":
            fields = "ItemID,typeof(ItemID),hex(CAST(Item AS BLOB)),typeof(Item)"
            order = "ItemID COLLATE BINARY"
        else:
            fields = order = ",".join(f"typeof({key}),hex(CAST({key} AS BLOB))" for key in columns)
        for row in sql.execute(f"SELECT {fields} FROM {table} ORDER BY {order}"):
            put("row")
            for field in row:
                put(field)
        put("end")
    return digest.hexdigest()


def snapshot(db: Path) -> dict:
    require(db.is_file(), "Missing stopped drawer database")
    # A new observer reads the saved state after the server has stopped.
    with closing(sqlite3.connect(db.resolve().as_uri() + "?mode=ro", uri=True)) as sql:
        require(sql.execute("PRAGMA integrity_check").fetchall() == [("ok",)], "Drawer database integrity")
        require(not sql.execute("PRAGMA foreign_key_check").fetchall(), "Drawer foreign key violation")
        return {
            "ledger_sha256": ledger_digest(sql),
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


def require_archive(db: Path, before: dict, after: dict, wire: str, backend: str, item_update: bool) -> str:
    archives = list(db.parent.glob(RECEIPT + ".archive-*"))
    # Bind the only owner-verified pass to the exact core checkpoint and both observed ledgers.
    journal_root = db.parent.parent / "Slimefun/backups/resource-pack-doctor"
    if item_update:
        journals = list(journal_root.glob("*/networks-items.sha256"))
        require(len(journals) == 1, "Expected one core item update backup")
        policy = journals[0].read_bytes().decode("ascii")
        require(re.fullmatch("[0-9a-f]{64}", policy) is not None, "Invalid item update checkpoint")
        context = f"drawer-items-v1:{journals[0].parent.name}:{policy}"
    else:
        journals = list(journal_root.glob("*/numeric-refresh.sha256"))
        require(len(journals) == 1, "Expected one core numeric Doctor backup")
        policy = journals[0].read_bytes().decode("ascii")
        require(re.fullmatch("sync-v1:" + MAP_SHA256 + r":[0-9a-f]{64}:[0-9a-f]{64}", policy) is not None,
                "Core sync checkpoint does not match the pinned map")
        context = f"slimefun:networks:drawers:v1\n{journals[0].parent.name}\nsync\n{policy}"
    grant = hashlib.sha256(context.encode()).hexdigest()
    baseline, final = before["ledger_sha256"], after["ledger_sha256"]
    with closing(sqlite3.connect(db.resolve().as_uri() + "?mode=ro", uri=True)) as sql:
        if backend == "file":
            require(not sql.execute("SELECT 1 FROM sqlite_master WHERE name IN "
                                    "('NetworksDoctorPass','NetworksDoctorBatch')").fetchall(),
                    "File receipt run created SQL receipt tables")
            require(len(archives) == 1 and archives[0].name.endswith(sha(archives[0])),
                    "Missing exact archived before-image receipt")
            payload = archives[0].read_bytes()
            digest = sha(archives[0])
        else:
            require(backend == "sqlite" and not archives, "Mixed or unknown receipt backend")
            passes = sql.execute("SELECT Authorization, Baseline, FinalLedger, State, ReceiptCount, DatabaseIdentity "
                                 "FROM NetworksDoctorPass").fetchall()
            batches = sql.execute("SELECT Authorization, Ordinal, BeforeLedger, AfterLedger, Digest, Payload "
                                  "FROM NetworksDoctorBatch").fetchall()
            require(len(passes) == 1 and passes[0][:5] == (grant, baseline, final, 1, 1),
                    "SQL owner verification or receipt count differs")
            require(len(batches) == 1 and batches[0][:4] == (grant, 0, baseline, final),
                    "SQL archive does not cover the original and final ledgers")
            digest, payload = batches[0][4:]
            require(hashlib.sha256(payload).hexdigest() == digest, "SQL archive payload hash differs")
    lines = payload.split(b"\n", 8)
    require(len(lines) == 8 and lines[-1] == b"", "Expected one canonical archive row")
    path = Path(base64.b64decode(lines[1], validate=True).decode("utf-8"))
    file_key = base64.b64decode(lines[2], validate=True)
    require(path == db.resolve() and file_key and base64.b64encode(file_key) == lines[2],
            "Archive database identity differs")
    if backend == "sqlite":
        identity = hashlib.sha256()
        for field in (str(path).encode(), file_key):
            identity.update(len(field).to_bytes(4, "big"))
            identity.update(field)
        require(identity.hexdigest() == passes[0][5], "SQL pass identity differs from its archived database")
    if os.name == "nt":
        require(re.fullmatch(rb"ntfs:[a-f0-9]{8}:[a-f0-9]{16}", file_key) is not None,
                "Missing native NTFS identity")
        require(int(file_key.split(b":")[-1], 16) == db.stat().st_ino,
                "Windows database file index changed")
    old, new = before["templates"][wire].encode(), after["templates"][wire].encode()
    folded = b"\n" in old
    body = b"\n".join([
        b"# Networks drawer numeric texture receipt v2" if folded else b"# Networks drawer numeric texture receipt v1",
        base64.b64encode(str(path).encode()), lines[2], grant.encode(), baseline.encode(),
        b"\t".join([wire.encode(), base64.b64encode(old) if folded else old, new]), b"",
    ])
    require(payload == body + hashlib.sha256(body).hexdigest().encode() + b"\n",
            "Archive must retain the exact before and after template and canonical checksum")
    return digest


def maintenance_mode(config: Path, enabled: bool) -> None:
    original = config.read_text(encoding="utf-8")
    old, new = ("false", "true") if enabled else ("true", "false")
    updated, count = re.subn(r"(?m)^([ \t]+doctor-maintenance-only:[ \t]*)" + old + r"([ \t]*)$",
                            lambda match: match.group(1) + new + match.group(2), original)
    require(count == 1, "Missing or ambiguous saved Networks maintenance option")
    config.write_text(updated, encoding="utf-8")


def boot(root: Path, java: Path, stage: str, item_update: bool, ie2: bool) -> int:
    plugins = root / "plugins"
    addon = plugins / "InfinityExpansion2.jar"
    require(addon.is_file() == ie2, "Unexpected change in IE2 fixture mode")
    if ie2:
        require(sha(addon) == IE2_PINS["SF_InfinityExpansion2.0.24.jar"], "Changed IE2 release")
    proof = plugins / "native-drawer-doctor-result.txt"
    proof.unlink(missing_ok=True)
    (plugins / "native-drawer-doctor-phase.txt").write_text(stage + "\n")
    log_path = root / f"{stage}-console.log"
    with log_path.open("w", encoding="utf-8") as log:
        child = subprocess.Popen(
            [str(java), "-Dnetworks.native.drawer.doctor=disposable",
             f"-Dnetworks.native.drawer.ie2={str(ie2).lower()}",
             f"-Dnetworks.native.drawer.itemUpdate={str(item_update).lower()}", "-Dterminal.jline=false",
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
    if ie2:
        require(output.count("Verified IE2 registration: IE_ENDER_ESSENCE") == 1, "Missing real IE2 registration")
        if stage in ("seed", "verify"):
            require(output.count(f"Verified all six IE2 tiers and protected buffers in {stage}") == 1,
                    "Missing IE2 storage conservation evidence")
        if stage == "seed":
            for line in ("Verified 106 historical model targets against IE2 registrations",
                         "IE2 stored templates | match 0 | presentation 6 | other 0 | unknown 0 | untagged 0 | skipped 0 | failed 0",
                         "IE2 physical buffers | match 0 | presentation 6 | other 5 | unknown 0 | untagged 0 | skipped 0 | failed 0 | protected aliases 1",
                         "170,100,160 input x11 END_ESSENCE (live alias to IE_ENDER_ESSENCE, protected)",
                         "170,100,160 output x64 IE_ENDER_ESSENCE (presentation differs)",
                         "170,100,161 input x11 COPPER_WIRE (other metadata or material differs)",
                         "170,100,165 cache x37 IE_ENDER_ESSENCE (presentation differs)"):
                require(output.count(line) == 1, f"Missing IE2 scan result {line}")
            require("IE2 coverage incomplete" not in output
                    and output.count("IE2 held or unassigned: 0 | inspection failures: 0.") == 2,
                    "IE2 inspection was incomplete")
    if item_update and stage == "seed":
        for line in ("Quantum caches | match 0 | presentation 1 | other 1 | unknown 0 | untagged 0 | skipped 0 | failed 0",
                     "Drawer templates | match 1 | presentation 1 | other 0 | unknown 0 | untagged 1 | skipped 0 | failed 0",
                     "x2147483666 COPPER_WIRE (presentation differs)", "x11 COPPER_WIRE (other metadata or material differs)",
                     "Networks storage scan finished. No writes."):
            require(line in output, f"Storage preview missing {line}")
        release = output.find("Releasing delayed Quantum inventory save")
        require(0 <= release < output.find("Quantum model updated and read back: COPPER_WIRE"),
                "Single update reported success before the delayed save")
        require(output.count("Quantum storage changed. Preview again.") == 4
                and output.count("Quantum model updated and read back: COPPER_WIRE x2147483666.") == 1
                and "Quantum update refused: Additional metadata differs. Item protected." in output
                and "Quantum preview missing, expired or already used." in output,
                "Live quantum protection or confirmation outcome differs")
        require(output.count("Quantum bulk preview: 3 eligible, 2 skipped, 0 over byte budget.") == 1
                and output.count("Quantum bulk complete: 2 verified, 1 skipped.") == 1
                and output.count("Quantum updated: IE_ENDER_ESSENCE x2147483667 ") == 1
                and output.count("Quantum updated: COPPER_WIRE x2147483668 ") == 1
                and output.count("Quantum skipped: COPPER_WIRE x2147483669 ") == 1,
                "Bulk preview, approved alias, or stale cache outcome differs")
        for phase, updated in (("preview", 0), ("repair", 1)):
            require(re.search(rf"Item update {phase} [|] scanned 2 [|] candidates 1 [|] updated {updated} "
                              r"[|] protected 1 [|] failures 0", output),
                    f"Ordinary inventory {phase} counts differ")
        require("Private Networks drawer templates are excluded" in output,
                "Server preview did not report drawer coverage")
    if item_update and stage == "verify":
        require("Verified quantum model and stock after restart" in output, "Quantum restart proof missing")
    if stage == "repair":
        operation = "item update" if item_update else "numeric"
        require(output.count(f"Networks private drawer {operation} Doctor verified 1 template(s).") == 1,
                "Addon final readback/retirement was not verified")
    return child.pid


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("core", "networks", "server", "work-dir", "java-home"):
        parser.add_argument("--" + name, type=Path, required=True)
    parser.add_argument("--paper-build", choices=PAPER_PINS, default="26.3-273")
    parser.add_argument("--core-head", required=True)
    parser.add_argument("--networks-head", required=True)
    parser.add_argument("--core-sha256", required=True)
    parser.add_argument("--networks-sha256", required=True)
    parser.add_argument("--item-update", action="store_true",
                        help="Preview ordinary inventory coverage, then update private templates in maintenance mode")
    parser.add_argument("--ie2-dir", type=Path, help="Use the pinned IE2 release and Kotlin JARs for --item-update")
    args = parser.parse_args()
    if args.ie2_dir:
        require(args.item_update, "--ie2-dir requires --item-update")
        for filename, checksum in IE2_PINS.items():
            require(sha(args.ie2_dir / filename) == checksum, f"Wrong integration artifact: {filename}")
    head = ITEM_UPDATE_CORE if args.item_update else CORE_HEAD
    built = ITEM_UPDATE_CORE if args.item_update else CORE_BUILT_COMMIT
    version = "4.1.84"
    if not args.item_update and args.core_head == PUBLISHED_CORE:
        head = built = PUBLISHED_CORE
        version = "4.1.85"
        require(args.core_sha256 == PUBLISHED_SHA256, "Published v85 core digest mismatch")
    require(args.core_head == head, "Not the pinned integration source")
    require(re.fullmatch(r"[0-9a-f]{40}", args.networks_head) is not None, "Exact Networks source missing")
    for path, digest in ((args.core, args.core_sha256), (args.networks, args.networks_sha256),
                         (args.server, PAPER_PINS[args.paper_build])):
        require(path.is_file() and zipfile.is_zipfile(path) and sha(path) == digest, f"Input SHA mismatch: {path}")
    with zipfile.ZipFile(args.core) as jar:
        require(hashlib.sha256(jar.read("item-models.yml")).hexdigest() == MAP_SHA256, "Pinned model map mismatch")
        properties = dict(line.split("=", 1) for line in jar.read("git.properties").decode().splitlines()
                          if line and not line.startswith("#") and "=" in line)
        require(properties.get("git.source.commit") == built
                and properties.get("git.build.version") == version, "Embedded source/version mismatch")
    root = args.work_dir.resolve()
    root.mkdir(parents=True, exist_ok=False)
    windows = os.name == "nt"
    backend = "sqlite" if windows else "file"
    java = args.java_home.resolve() / "bin" / ("java.exe" if windows else "java")
    javac = args.java_home.resolve() / "bin" / ("javac.exe" if windows else "javac")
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
    # The Paper classpath can exceed the Windows CreateProcess command length.
    classpath = os.pathsep.join(p.as_posix() for p in [args.core.resolve(), args.networks.resolve(), *libraries])
    argfile = root / "javac.args"
    argfile.write_text(f'-cp "{classpath}"\n', encoding="utf-8")
    subprocess.run([str(javac), "--release", "25", "-encoding", "UTF-8", "@" + str(argfile),
                    "-d", str(classes), str(ROOT / "tests/runtime/NativeDrawerDoctorProbe.java")],
                   timeout=180, check=True)
    plugins = root / "plugins"
    (plugins / "bStats").mkdir(parents=True)
    (plugins / "bStats/config.yml").write_text("enabled: false\n")
    shutil.copyfile(args.core, plugins / "Slimefun.jar")
    shutil.copyfile(args.networks, plugins / "Networks.jar")
    if args.ie2_dir:
        for filename, checksum in IE2_PINS.items():
            if filename.startswith("kotlin-"):
                module = filename.removesuffix("-2.3.21.jar")
                dest = root / "libraries/org/jetbrains/kotlin" / module / "2.3.21" / filename
                dest.parent.mkdir(parents=True, exist_ok=True)
            else:
                dest = plugins / "InfinityExpansion2.jar"
            shutil.copyfile(args.ie2_dir / filename, dest)
            require(sha(dest) == checksum, f"Changed integration artifact: {filename}")
    shutil.copyfile(ROOT / "tests/runtime/fixtures/v84-drawer-legacy-alias.properties",
                    plugins / "native-drawer-doctor-legacy-alias.properties")
    with zipfile.ZipFile(plugins / "NativeDrawerDoctorProbe.jar", "w") as jar:
        for compiled in sorted(classes.rglob("*.class")):
            jar.write(compiled, compiled.relative_to(classes))
        jar.writestr("plugin.yml", "name: NativeDrawerDoctorProbe\nversion: 1.0\n"
                     "main: networksprobe.NativeDrawerDoctorProbe\napi-version: '1.21'\n"
                     + ("depend: [Slimefun, Networks, InfinityExpansion2]\n" if args.ie2_dir
                        else "depend: [Slimefun, Networks]\n"))
    (root / "eula.txt").write_text("eula=true\n")
    (root / "server.properties").write_text(
        "online-mode=false\nserver-ip=127.0.0.1\nserver-port=0\nlevel-name=drawer-doctor-disposable\n"
        "level-type=minecraft:flat\ngenerate-structures=false\nview-distance=2\nsimulation-distance=2\n"
        'generator-settings={"layers":[{"block":"minecraft:bedrock","height":1},'
        '{"block":"minecraft:stone","height":2},{"block":"minecraft:grass_block","height":1}],'
        '"biome":"minecraft:plains"}\nspawn-protection=0\npause-when-empty-seconds=-1\n')
    (root / "bukkit.yml").write_text("settings:\n  allow-end: false\n")
    evidence = {"receipt_backend": backend, "core_head": args.core_head, "core_built_commit": built,
                "item_update": args.item_update,
                "networks_head": args.networks_head, "mojang_sha256": expected,
                "core_sha256": args.core_sha256, "networks_sha256": args.networks_sha256,
                "paper_build": args.paper_build, "server_sha256": PAPER_PINS[args.paper_build],
                "map_sha256": MAP_SHA256}
    if args.ie2_dir:
        evidence["ie2_artifacts"] = IE2_PINS
    manifest = root / "inputs.json"
    manifest.write_text(json.dumps(evidence, indent=2) + "\n")

    db = plugins / "Networks/CargoStorageUnits.db"
    config = plugins / "Networks/config.yml"
    seed_pid = boot(root, java, "seed", args.item_update, args.ie2_dir is not None)
    ids = read_ids(plugins / "native-drawer-doctor-ids.properties")
    before = snapshot(db)
    require_seed(before, ids)
    (root / "seed-ledger.json").write_text(json.dumps(before, indent=2))
    maintenance_mode(config, True)
    repair_pid = boot(root, java, "repair", args.item_update, args.ie2_dir is not None)
    after = snapshot(db)
    require_repair(before, after, ids["wire"])
    (root / "repaired-ledger.json").write_text(json.dumps(after, indent=2))
    require(not (db.parent / RECEIPT).exists() and not (db.parent / (RECEIPT + ".tmp")).exists()
            and not (db.parent / "CargoStorageUnits.doctor-completion.pending").exists()
            and not (plugins / "Slimefun/networks-drawers.pending").exists(), "Pending migration receipt survived")
    archive_digest = require_archive(db, before, after, ids["wire"], backend, args.item_update)
    backups = list((db.parent / "doctor-drawer-backups").glob("*/verified-before-images"))
    require(len(backups) == 1 and snapshot(backups[0].parent / db.name) == before,
            "Independent pre-migration backup differs from stopped original")
    (plugins / "native-drawer-doctor-wire-before.txt").write_bytes(before["templates"][ids["wire"]].encode())
    (plugins / "native-drawer-doctor-wire-after.txt").write_bytes(after["templates"][ids["wire"]].encode())
    maintenance_mode(config, False)
    verify_pid = boot(root, java, "verify", args.item_update, args.ie2_dir is not None)
    require(len({seed_pid, repair_pid, verify_pid}) == 3, "Three separate server JVMs required")
    require(snapshot(db) == after, "Ordinary restart mutated the verified ledger")
    require(require_archive(db, before, after, ids["wire"], backend, args.item_update) == archive_digest,
            "Ordinary restart changed archived receipt evidence")
    evidence.update(result="PASS", seed_pid=seed_pid, repair_pid=repair_pid, verify_pid=verify_pid,
                    changed_templates=1, archive_sha256=archive_digest,
                    placed_amount=MAXIMUM + 7, portable_amount=32)
    manifest.write_text(json.dumps(evidence, indent=2) + "\n")
    print(f"PASS: native {version} Networks Doctor on Paper {args.paper_build} ({backend}), "
          "one model-only change, conserved placed/portable stock, clean ordinary restart")


if __name__ == "__main__":
    main()
