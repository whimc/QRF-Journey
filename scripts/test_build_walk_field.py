"""Offline fixtures. Run with python3 -B -m unittest discover -s scripts."""

from contextlib import redirect_stderr, redirect_stdout
import gzip
import io
import json
from pathlib import Path
import struct
import tempfile
import unittest
import uuid
import zlib

import build_walk_field as field


def string(value):
    return struct.pack(">H", len(value)) + value.encode("ascii")


def tag(tag_type, key, payload):
    return bytes([tag_type]) + string(key) + payload


def section(y, name):
    palette = tag(8, "Name", string("minecraft:" + name)) + b"\0"
    states = tag(9, "palette", struct.pack(">Bi", 10, 1) + palette) + b"\0"
    return tag(1, "Y", struct.pack(">b", y)) + tag(10, "block_states", states) + b"\0"


def make_region(folder, compression=2, status="full"):
    """Chunk (-1, -1) with two flat floors at Y=-1 and Y=31."""
    sections = (section(-1, "dirt") + section(0, "air")
                + section(1, "grass_block") + section(2, "air"))
    root = tag(10, "", tag(3, "xPos", struct.pack(">i", -1))
               + tag(3, "zPos", struct.pack(">i", -1))
               + tag(8, "Status", string(status))
               + tag(9, "sections", struct.pack(">Bi", 10, 4) + sections) + b"\0")
    if compression == 1:
        root = gzip.compress(root)
    elif compression == 2:
        root = zlib.compress(root)
    header = bytearray(8192)
    header[4092:4096] = b"\0\0\x02\x01"
    chunk = struct.pack(">IB", len(root) + 1, compression) + root
    path = folder / "r.-1.-1.mca"
    path.write_bytes(header + chunk.ljust(4096, b"\0"))
    return path


class AnvilTest(unittest.TestCase):
    def test_padded_palette(self):
        # 17 entries require five bits each, 12 indices per long. Padding
        # at the end of each word must never leak into the next index.
        words = [sum((i % 17) << (j * 5) for j, i in enumerate(range(k, min(k + 12, 4096))))
                 for k in range(0, 4096, 12)]
        names = {str(i): i for i in range(17)}
        states = {"palette": [{"Name": name} for name in names],
                  "data": b"".join(struct.pack(">Q", n) for n in words)}
        self.assertEqual(field.decode_section(states, names), bytes(i % 17 for i in range(4096)))
        states["data"] = states["data"][:-8]
        with self.assertRaises(ValueError):
            field.decode_section(states, names)

    def test_compression_missing_and_incomplete(self):
        with tempfile.TemporaryDirectory() as directory:
            region = Path(directory)
            self.assertIsNone(field.load_chunk(region, -1, -1))
            for compression in (1, 2, 3):
                make_region(region, compression)
                self.assertEqual(len(field.load_chunk(region, -1, -1)), 4)
                self.assertIsNone(field.load_chunk(region, -1, -2))
            make_region(region, status="minecraft:noise")
            self.assertIsNone(field.load_chunk(region, -1, -1))
            make_region(region, compression=4)
            with self.assertRaisesRegex(ValueError, "compression"):
                field.load_chunk(region, -1, -1)

    def test_multiple_floors_and_surface(self):
        classes = {"minecraft:air": field.AIR, "minecraft:grass_block": field.FLOOR,
                   "minecraft:dirt": field.GOAL_FLOOR}
        with tempfile.TemporaryDirectory() as directory:
            region = Path(directory)
            make_region(region)
            terrain = field.load_chunk(region, -1, -1)
            args = terrain, -1, -1, (-2, 0, -2, -2, 32, -2), classes
            both = list(field.standing_cells(*args, False))
            self.assertEqual([(cell, goal) for cell, _, goal in both],
                             [((-2, 32, -2), False), ((-2, 0, -2), True)])
            self.assertEqual(list(field.standing_cells(*args, True)), both[:1])


class MovementTest(unittest.TestCase):
    def test_jump_and_drop_are_directed(self):
        low, high = (0, 1, 0), (1, 2, 0)
        cells = {low: field.HEADROOM | field.EMPTY_FEET, high: field.HEADROOM}
        self.assertNotIn(low, field.reverse_field(cells, {high}))  # grass at jump landing
        self.assertEqual(field.reverse_field(cells, {low})[high], (-1, -1, 0))
        cells[high] |= field.EMPTY_FEET
        self.assertEqual(field.reverse_field(cells, {high})[low], (1, 1, 0))
        cells[low] = field.EMPTY_FEET  # no space over the lower position
        self.assertNotIn(high, field.reverse_field(cells, {low}))
        self.assertNotIn(low, field.reverse_field(cells, {high}))

    def test_diagonal_requires_both_sides_and_level_ground(self):
        a, b, c, d = (0, 0, 0), (1, 0, 1), (1, 0, 0), (0, 0, 1)
        cells = {a: 3, b: 3}
        self.assertNotIn(a, field.reverse_field(cells, {b}))
        cells[c] = 3
        self.assertEqual(field.reverse_field(cells, {b})[a], (1, 0, 0))
        cells[d] = 3
        self.assertEqual(field.reverse_field(cells, {b})[a], (1, 0, 1))
        cells[(1, 1, 1)] = cells.pop(b)
        self.assertNotEqual(field.reverse_field(cells, {(1, 1, 1)})[a], (1, 1, 1))


class BuildTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        world = Path(temporary.name)
        self.world_id = uuid.UUID("01234567-89ab-cdef-0123-456789abcdef")
        (world / "uid.dat").write_bytes(self.world_id.bytes)
        (world / "region").mkdir()
        self.region = make_region(world / "region")
        self.output = world / "test.jwf"
        self.args = ["--world", str(world), "--waypoint", "poi-test", "--output", str(self.output)]
        self.args += "--bounds -5 0 -1 -1 0 -1 --goal -5 0 -1 -5 0 -1 --goal -1 0 -1 -1 0 -1".split()

    def test_binary_and_multisource(self):
        with redirect_stdout(io.StringIO()) as out:
            field.main(self.args)
        self.assertEqual(json.loads(out.getvalue())["goals"], 2)
        raw = self.output.read_bytes()
        payload = gzip.decompress(raw)
        header = b"JWF1" + self.world_id.bytes + string("poi-test") + struct.pack(">i", 5)
        self.assertTrue(payload.startswith(header))
        entries = list(struct.iter_unpack(">iiibbb", payload[len(header):]))
        self.assertEqual(entries, [(x, 0, -1, dx, 0, 0)
                                   for x, dx in zip(range(-5, 0), (0, -1, -1, 1, 0))])
        with redirect_stdout(io.StringIO()):
            field.main(self.args)
        self.assertEqual(self.output.read_bytes(), raw)

    def test_failures_leave_previous_build_intact(self):
        self.output.write_bytes(b"previous")
        for bad in (["--goal-floor", "grass_block"], ["--waypoint", "../test"],
                    ["--goal", "0", "0", "0", "1", "1", "1"], ["--floors", "water"]):
            with self.assertRaises(SystemExit), redirect_stderr(io.StringIO()):
                field.main(self.args + bad)
        self.region.write_bytes(self.region.read_bytes()[:8197])
        with self.assertRaises(SystemExit), redirect_stderr(io.StringIO()):
            field.main(self.args)
        self.assertEqual(self.output.read_bytes(), b"previous")


if __name__ == "__main__":
    unittest.main()
