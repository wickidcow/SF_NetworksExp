"""Require actual native map/render evidence and unchanged second-JVM fixtures."""
from __future__ import annotations

import hashlib
from pathlib import Path

PIXELS_SHA256 = "fa077274c1363a539604a3df6b4818185f40ff8f141aeda32ad9c1d164d5774d"
FIXTURES = ("red.bin", "green.bin", "absent.bin", "render.bin", "render-pixels.bin")


def require_map_evidence(work: Path, phase: str, expected: dict[str, bytes] | None = None) -> dict[str, bytes]:
    if phase not in ("seed", "verify") or (phase == "verify" and expected is None):
        raise AssertionError("Map evidence requires a seed and separate verify phase")
    marker = (f"NATIVE MAP COMPATIBILITY PASS phase={phase}"
              " cases=3 amount=7 legacyReaderParity=true baselineTintPreserved=true"
              " mapViewDistinct=true rendererPixelsExact=true typedPdcExact=true seedBytesUnchanged=true")
    if (work / f"{phase}-console.log").read_text(encoding="utf-8").count(marker) != 1:
        raise AssertionError("Missing or duplicated native map compatibility proof")
    directory = work / "plugins/native-map-compatibility"
    if not directory.is_dir() or {path.name for path in directory.iterdir()} != set(FIXTURES):
        raise AssertionError("Native map fixture set is missing or changed")
    actual = {}
    for name in FIXTURES:
        path = directory / name
        if not path.is_file() or not 0 < path.stat().st_size <= 1_048_576:
            raise AssertionError("Native map fixture is empty or invalid")
        actual[name] = path.read_bytes()
    pixels = actual["render-pixels.bin"]
    if len(pixels) != 128 * 128 * 4 or hashlib.sha256(pixels).hexdigest() != PIXELS_SHA256:
        raise AssertionError("Actual native renderer pixel bytes changed")
    if expected is not None and expected != actual:
        raise AssertionError("Native map seed fixtures changed across separate JVMs")
    return actual
