from pathlib import Path
import struct
import tempfile
import unittest
import zlib

from native_map_compatibility_evidence import FIXTURES, require_map_evidence


class NativeMapEvidenceTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.directory = self.root / "plugins/native-map-compatibility"
        self.directory.mkdir(parents=True)
        for name in FIXTURES:
            (self.directory / name).write_bytes(b"synthetic-map-fixture")
        # Decode the existing 128x128 RGB PNG without importing a plotting stack.
        raw = (Path(__file__).resolve().parents[1] / "src/main/resources/textures/layer/terminal.png").read_bytes()
        at, compressed = 8, bytearray()
        while at < len(raw):
            size = struct.unpack_from(">I", raw, at)[0]
            kind = raw[at + 4:at + 8]
            if kind == b"IDAT": compressed.extend(raw[at + 8:at + 8 + size])
            at += 12 + size
        scanlines = zlib.decompress(compressed)
        prior, pixels = bytearray(384), bytearray()
        for y in range(128):
            filter_type = scanlines[y * 385]
            row = bytearray(scanlines[y * 385 + 1:(y + 1) * 385])
            for index in range(384):
                left, above, diagonal = (row[index - 3] if index >= 3 else 0), prior[index], (prior[index - 3] if index >= 3 else 0)
                if filter_type == 1: predictor = left
                elif filter_type == 2: predictor = above
                elif filter_type == 3: predictor = (left + above) // 2
                elif filter_type == 4:
                    estimate = left + above - diagonal
                    differences = [abs(estimate - value) for value in (left, above, diagonal)]
                    predictor = (left, above, diagonal)[differences.index(min(differences))]
                elif filter_type == 0: predictor = 0
                else: raise AssertionError("Unsupported PNG filter")
                row[index] = (row[index] + predictor) & 255
            for index in range(0, 384, 3): pixels.extend(bytes([255]) + row[index:index + 3])
            prior = row
        (self.directory / "render-pixels.bin").write_bytes(pixels)
        for phase in ("seed", "verify"):
            (self.root / f"{phase}-console.log").write_text(
                f"NATIVE MAP COMPATIBILITY PASS phase={phase}"
                " cases=3 amount=7 legacyReaderParity=true baselineTintPreserved=true"
                " mapViewDistinct=true rendererPixelsExact=true typedPdcExact=true seedBytesUnchanged=true\n")

    def test_exact_fixture_set_and_rendered_pixels_survive_second_phase(self):
        seed = require_map_evidence(self.root, "seed")
        self.assertEqual(seed, require_map_evidence(self.root, "verify", seed))

    def test_missing_success_marker_is_rejected(self):
        (self.root / "seed-console.log").write_text("Probe skipped\n")
        with self.assertRaisesRegex(AssertionError, "proof"):
            require_map_evidence(self.root, "seed")

    def test_duplicate_marker_is_rejected(self):
        path = self.root / "seed-console.log"
        path.write_text(path.read_text() * 2)
        with self.assertRaisesRegex(AssertionError, "duplicated"):
            require_map_evidence(self.root, "seed")

    def test_changed_saved_item_is_rejected_after_restart(self):
        seed = require_map_evidence(self.root, "seed")
        (self.directory / "red.bin").write_bytes(b"changed-old-map")
        with self.assertRaisesRegex(AssertionError, "changed across"):
            require_map_evidence(self.root, "verify", seed)

    def test_same_length_render_corruption_is_rejected(self):
        path = self.directory / "render-pixels.bin"
        data = bytearray(path.read_bytes())
        data[0] ^= 1
        path.write_bytes(data)
        with self.assertRaisesRegex(AssertionError, "pixel bytes"):
            require_map_evidence(self.root, "seed")

    def test_missing_old_tint_fixture_is_rejected(self):
        (self.directory / "green.bin").unlink()
        with self.assertRaisesRegex(AssertionError, "fixture set"):
            require_map_evidence(self.root, "seed")

    def test_verify_without_seed_is_rejected(self):
        with self.assertRaisesRegex(AssertionError, "seed"):
            require_map_evidence(self.root, "verify")


if __name__ == "__main__":
    unittest.main()
