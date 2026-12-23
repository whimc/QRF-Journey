#!/usr/bin/env python3
"""Build a JWF1 next-step field from a saved Java Edition world, without a server.

Use an offline snapshot. Bounds and goals are inclusive boxes of player feet
coordinates. See walk_fields.md for examples, file format and limitations.
"""

import argparse
import gzip
import heapq
import io
import json
import os
from pathlib import Path
import re
import struct
import tempfile
import uuid
import zlib

MAX_CELLS = 1_000_000
MAX_CHUNK_BYTES = 16 * 1024 * 1024
MAX_CHUNKS = 16_384
DEFAULT_FLOORS = "grass_block,dirt,coarse_dirt"
# Only full-height, unambiguous walking surfaces. No arbitrary block IDs.
SAFE_FLOORS = set(DEFAULT_FLOORS.split(",")) | {
    "stone", "smooth_stone", "stone_bricks", "cobblestone", "andesite", "granite",
    "diorite", "gravel", "sand", "sandstone", "oak_planks", "spruce_planks",
    "birch_planks", "quartz_block", "white_concrete", "terracotta",
}
BLOCKED, AIR, GRASS, FLOOR, GOAL_FLOOR = range(5)
# Per-standing-position flags. JumpMode treats grass as passable but height 1.
HEADROOM, EMPTY_FEET = 1, 2
CARDINALS = ((1, 0), (-1, 0), (0, 1), (0, -1))
DIAGONALS = ((1, 1), (-1, -1), (1, -1), (-1, 1))
STOP = (0, 0, 0)
RECORD = struct.Struct(">iiibbb")


def read_exact(stream, length):
    data = stream.read(length)
    if len(data) != length:
        raise ValueError("truncated chunk or NBT payload")
    return data


def parse_nbt(data):
    """Read Java NBT. Arrays stay packed, and unused strings need no decoding."""
    stream = io.BytesIO(data)

    def number(width, signed=False):
        return int.from_bytes(read_exact(stream, width), "big", signed=signed)

    def string():
        # Only ASCII keys and block names are compared. Other values can use
        # Java's modified UTF-8, which is not the same as standard UTF-8.
        return read_exact(stream, number(2)).decode("utf-8", errors="replace")

    def length():
        n = number(4, True)
        if n < 0 or n > len(data):
            raise ValueError("invalid NBT collection length")
        return n

    def read(tag, depth):
        if depth > 128:
            raise ValueError("NBT nesting limit exceeded")
        if 1 <= tag <= 4:
            return number(1 << (tag - 1), True)
        if tag in (5, 6):
            return read_exact(stream, 4 if tag == 5 else 8)
        if tag in (7, 11, 12):
            return read_exact(stream, length() * {7: 1, 11: 4, 12: 8}[tag])
        if tag == 8:
            return string()
        if tag == 9:
            element = number(1)
            return [read(element, depth + 1) for _ in range(length())]
        if tag == 10:
            compound = {}
            while (child := number(1)):
                name = string()
                compound[name] = read(child, depth + 1)
            return compound
        raise ValueError(f"unknown NBT tag {tag}")

    if number(1) != 10:
        raise ValueError("expected a root NBT compound")
    string()
    root = read(10, 0)
    if stream.read(1):
        raise ValueError("trailing NBT data")
    return root


def load_chunk(region, cx, cz):
    """Read one modern Anvil chunk. Missing chunks have no walkable cells."""
    file = region / f"r.{cx // 32}.{cz // 32}.mca"
    if not file.exists():
        return None
    with file.open("rb") as stream:
        stream.seek(4 * ((cx % 32) + 32 * (cz % 32)))
        entry = int.from_bytes(read_exact(stream, 4), "big")
        if not entry:
            return None
        sector, count = divmod(entry, 256)
        if sector < 2 or not count:
            raise ValueError("invalid region sector")
        stream.seek(sector * 4096)
        length, compression = struct.unpack(">IB", read_exact(stream, 5))
        if not 1 < length <= count * 4096 - 4:
            raise ValueError("invalid chunk size or external chunk")
        payload = read_exact(stream, length - 1)
    if compression in (1, 2):
        decoder = zlib.decompressobj(31 if compression == 1 else 15)
        payload = decoder.decompress(payload, MAX_CHUNK_BYTES)
        if not decoder.eof or decoder.unused_data:
            raise ValueError("invalid or oversized compressed chunk")
    elif compression != 3:
        raise ValueError(f"unsupported chunk compression {compression}")
    chunk = parse_nbt(payload)
    if (chunk["xPos"], chunk["zPos"]) != (cx, cz):
        raise ValueError("chunk coordinates disagree with region index")
    if chunk["Status"] not in ("minecraft:full", "full"):
        return None
    return chunk["sections"]


def decode_section(states, classes):
    """Decode post-1.18 palette indices, padded to whole entries per long."""
    palette = [classes.get(item["Name"], BLOCKED) for item in states["palette"]]
    if not 1 <= len(palette) <= 4096:
        raise ValueError("invalid block palette")
    if len(palette) == 1:
        return bytes(palette) * 4096
    bits = max(4, (len(palette) - 1).bit_length())
    per_long = 64 // bits
    packed = states["data"]
    if len(packed) != 8 * ((4096 + per_long - 1) // per_long):
        raise ValueError("invalid block-state storage length")
    mask = (1 << bits) - 1
    out = bytearray()
    for (word,) in struct.iter_unpack(">Q", packed):
        for _ in range(min(per_long, 4096 - len(out))):
            out.append(palette[word & mask])
            word >>= bits
    return out


def inside(position, box):
    x, y, z = position
    return box[0] <= x <= box[3] and box[1] <= y <= box[4] and box[2] <= z <= box[5]


def standing_cells(sections, cx, cz, bounds, classes, surface_only):
    """Keep only qualifying feet positions. Missing sections remain blocked."""
    x0, y0, z0, x1, y1, z1 = bounds
    first, last = (y0 - 1) // 16, (y1 + 2) // 16
    blocks = bytearray(4096 * (last - first + 1))
    for section in sections:
        index = section["Y"] - first
        if 0 <= index <= last - first and "block_states" in section:
            offset = index * 4096
            blocks[offset:offset + 4096] = decode_section(section["block_states"], classes)
    for x in range(max(cx * 16, x0), min(cx * 16 + 15, x1) + 1):
        for z in range(max(cz * 16, z0), min(cz * 16 + 15, z1) + 1):
            column = blocks[(x % 16) + 16 * (z % 16)::256]
            for y in range(y1, y0 - 1, -1):
                i = y - first * 16
                if column[i - 1] not in (FLOOR, GOAL_FLOOR):
                    continue
                if column[i] not in (AIR, GRASS) or column[i + 1] not in (AIR, GRASS):
                    continue
                flags = HEADROOM if column[i + 2] == AIR else 0
                if column[i] == AIR:
                    flags |= EMPTY_FEET
                yield (x, y, z), flags, column[i - 1] == GOAL_FLOOR
                if surface_only:
                    break


def scan(region, bounds, goals, classes, surface_only):
    x0, _, z0, x1, _, z1 = bounds
    cells, targets, missing = {}, set(), 0
    for cx in range(x0 // 16, x1 // 16 + 1):
        for cz in range(z0 // 16, z1 // 16 + 1):
            try:
                sections = load_chunk(region, cx, cz)
                if sections is None:
                    missing += 1
                    continue
                for pos, flags, eligible in standing_cells(
                        sections, cx, cz, bounds, classes, surface_only):
                    cells[pos] = flags
                    if len(cells) > MAX_CELLS:
                        raise ValueError(f"more than {MAX_CELLS} positions, narrow --bounds")
                    if eligible and any(inside(pos, box) for box in goals):
                        targets.add(pos)
            except (ValueError, IndexError, KeyError, TypeError, zlib.error) as exc:
                raise ValueError(f"chunk ({cx},{cz}): {exc}") from exc
    if not targets:
        raise ValueError("no eligible goal cells in the selected terrain")
    return cells, targets, missing


def incoming(dest, cells):
    """Yield predecessor, forward step, cost. Reverse the edge, not its rules."""
    x, y, z = dest
    for dx, dz in CARDINALS:
        a, b = x - dx, z - dz
        if (a, y, b) in cells:
            yield (a, y, b), (dx, 0, dz), 10
        # JumpMode needs a solid takeoff, space overhead and an empty landing.
        if cells[dest] & EMPTY_FEET and cells.get((a, y - 1, b), 0) & HEADROOM:
            yield (a, y - 1, b), (dx, 1, dz), 27
        # WalkMode checks lateral clearance at the height before the drop.
        if cells[dest] & HEADROOM and (a, y + 1, b) in cells:
            yield (a, y + 1, b), (dx, -1, dz), 18
    for dx, dz in DIAGONALS:
        a, b = x - dx, z - dz
        # Require both side columns to be walkable, even beside a pit or fence.
        if (a, y, b) in cells and (a, y, z) in cells and (x, y, b) in cells:
            yield (a, y, b), (dx, 0, dz), 14


def reverse_field(cells, targets):
    """Multi-source Dijkstra. Every non-terminal step strictly lowers cost."""
    steps = dict.fromkeys(targets, STOP)
    distances = dict.fromkeys(targets, 0)
    todo = [(0, pos) for pos in targets]
    heapq.heapify(todo)
    while todo:
        cost, dest = heapq.heappop(todo)
        if cost != distances[dest]:
            continue
        for origin, step, weight in incoming(dest, cells):
            total = cost + weight
            if origin not in distances or total < distances[origin]:
                distances[origin] = total
                steps[origin] = step
                heapq.heappush(todo, (total, origin))
    return steps


def save_field(output, world_id, waypoint, steps):
    """Publish a complete, deterministic gzip member by atomic replacement."""
    name = waypoint.encode("ascii")
    with tempfile.TemporaryDirectory(dir=output.parent) as directory:
        tmp = Path(directory) / "field"
        with tmp.open("wb") as file, gzip.GzipFile(filename="", fileobj=file, mode="wb", mtime=0) as gz:
            gz.write(b"JWF1" + world_id.bytes + struct.pack(">H", len(name)) + name)
            gz.write(struct.pack(">i", len(steps)))
            for pos in sorted(steps):
                gz.write(RECORD.pack(*pos, *steps[pos]))
        os.replace(tmp, output)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--world", type=Path, required=True, help="folder with uid.dat and region/")
    parser.add_argument("--waypoint", required=True, help="Journey public waypoint ID")
    corners = ("X0", "Y0", "Z0", "X1", "Y1", "Z1")
    parser.add_argument("--bounds", nargs=6, type=int, required=True, metavar=corners)
    parser.add_argument("--goal", nargs=6, type=int, required=True, action="append",
                        metavar=corners, help="one or more target boxes")
    parser.add_argument("--floors", default=DEFAULT_FLOORS,
                        help=f"comma-separated subset of: {', '.join(sorted(SAFE_FLOORS))}")
    parser.add_argument("--goal-floor", help="restrict arrival to this floor material")
    parser.add_argument("--surface-only", action="store_true",
                        help="keep the highest qualifying feet position per column")
    parser.add_argument("--allow-grass", action="store_true",
                        help="also walk through short and tall grass")
    parser.add_argument("--output", type=Path, required=True,
                        help="output .jwf file, replaced on success")
    args = parser.parse_args(argv)
    if not re.fullmatch(r"[A-Za-z0-9_-]{1,128}", args.waypoint):
        parser.error("invalid waypoint ID")
    if args.output.suffix != ".jwf":
        parser.error("output must end with .jwf")
    if not (args.world / "region").is_dir():
        parser.error("missing region directory")
    for box in [args.bounds, *args.goal]:
        if any(lo > hi for lo, hi in zip(box[:3], box[3:])):
            parser.error("box coordinates must be ordered min to max")
        if not inside(box[:3], args.bounds) or not inside(box[3:], args.bounds):
            parser.error("goals must be contained in bounds")
    x0, y0, z0, x1, y1, z1 = args.bounds
    if max(map(abs, (x0, z0, x1, z1))) > 30_000_000 or max(abs(y0), abs(y1)) > 2048:
        parser.error("world coordinates out of range")
    if (x1 // 16 - x0 // 16 + 1) * (z1 // 16 - z0 // 16 + 1) > MAX_CHUNKS:
        parser.error(f"more than {MAX_CHUNKS} chunks, narrow --bounds")
    floors = set(args.floors.split(","))
    if not floors <= SAFE_FLOORS or (args.goal_floor is not None and args.goal_floor not in floors):
        parser.error("use only supported floors and include --goal-floor in --floors")
    classes = {"minecraft:air": AIR, "minecraft:cave_air": AIR}
    if args.allow_grass:
        classes.update({"minecraft:short_grass": GRASS, "minecraft:tall_grass": GRASS})
    for floor in floors:
        classes["minecraft:" + floor] = GOAL_FLOOR if args.goal_floor in (None, floor) else FLOOR
    try:
        world_id = uuid.UUID(bytes=(args.world / "uid.dat").read_bytes())
        cells, targets, missing = scan(args.world / "region", args.bounds, args.goal,
                                       classes, args.surface_only)
        steps = reverse_field(cells, targets)
        save_field(args.output, world_id, args.waypoint, steps)
    except (ValueError, OSError) as exc:
        parser.error(str(exc))
    print(json.dumps(dict(world=str(world_id), waypoint=args.waypoint, modeled=len(cells),
                          goals=len(targets), reachable=len(steps), missing_chunks=missing,
                          output=str(args.output))))


if __name__ == "__main__":
    main()
