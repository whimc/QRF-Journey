/*
 * MIT License
 *
 * Copyright (c) whimxiqal
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights to
 * use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of
 * the Software, and to permit persons to whom the Software is furnished to do
 * so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED,
 * INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A
 * PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */

package net.whimxiqal.journey.search;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import net.whimxiqal.journey.Cell;
import net.whimxiqal.journey.Journey;
import org.jetbrains.annotations.Nullable;

/**
 * Immutable, sorted next hops written by scripts/build_walk_field.py. A field proposes steps.
 * Only the current goal and the agent's live movement modes can authorize them.
 */
final class WalkField {
  private static final int MAX_RECORDS = 1_000_000;
  private static final int CACHE_RECORDS = 2_000_000;
  private static final LinkedHashMap<Path, Entry> CACHE = new LinkedHashMap<>(16, 0.75f, true);
  private record Entry(BasicFileAttributes attributes, UUID world, String id, WalkField field) {}

  // Parallel flat arrays use 13 bytes per position, avoiding an object per cell.
  private final int[] xyz;
  private final byte[] directions;

  private WalkField(int count) {
    xyz = new int[count * 3];
    directions = new byte[count];
  }

  /** Called by the asynchronous search worker, once per graph, never per origin or per step. */
  static synchronized @Nullable WalkField load(Path file, UUID world, String id) {
    try {
      var attrs = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
      if (!attrs.isRegularFile()) {
        throw new IOException("Expected a regular file");
      }
      Entry previous = CACHE.get(file);
      if (previous != null && previous.world.equals(world) && previous.id.equals(id)
          && previous.attributes.lastModifiedTime().equals(attrs.lastModifiedTime())
          && previous.attributes.size() == attrs.size()
          && java.util.Objects.equals(previous.attributes.fileKey(), attrs.fileKey())) {
        return previous.field;
      }
      WalkField field = read(file, world, id);
      CACHE.put(file, new Entry(attrs, world, id, field));
      int count = CACHE.values().stream().mapToInt(e -> e.field.directions.length).sum();
      while (count > CACHE_RECORDS || CACHE.size() > 32) {
        count -= CACHE.pollFirstEntry().getValue().field.directions.length;
      }
      return field;
    } catch (IOException | SecurityException e) {
      CACHE.remove(file);
      Journey.logger().warn("Ignoring Journey field " + file.getFileName() + " for " + id + " (" + e.getMessage() + ")");
      return null;
    }
  }

  static WalkField read(Path file, UUID world, String id) throws IOException {
    try (var in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(
        Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS))))) {
      if (in.readInt() != 0x4a574631 || !new UUID(in.readLong(), in.readLong()).equals(world)
          || !in.readUTF().equals(id)) {
        throw new IOException("Incompatible JWF1 header, world or waypoint");
      }
      int count = in.readInt();
      if (count < 1 || count > MAX_RECORDS) {
        throw new IOException("Invalid position count");
      }
      WalkField field = new WalkField(count);
      boolean terminal = false;
      for (int i = 0; i < count; i++) {
        int x = in.readInt();
        int y = in.readInt();
        int z = in.readInt();
        if (i != 0 && field.compare(i - 1, x, y, z) >= 0) {
          throw new IOException("Unsorted or duplicate position");
        }
        field.xyz[3 * i] = x;
        field.xyz[3 * i + 1] = y;
        field.xyz[3 * i + 2] = z;
        int dx = in.readByte();
        int dy = in.readByte();
        int dz = in.readByte();
        if (Math.abs(dx) > 1 || Math.abs(dy) > 1 || Math.abs(dz) > 1
            || (dy != 0 && Math.abs(dx) + Math.abs(dz) != 1)) {
          throw new IOException("Invalid walking direction");
        }
        terminal |= dx == 0 && dy == 0 && dz == 0;
        field.directions[i] = (byte) ((dx + 1) * 9 + (dy + 1) * 3 + dz + 1);
      }
      if (in.read() != -1 || !terminal) { // force gzip trailer and CRC validation
        throw new IOException("Trailing data or missing destination");
      }
      return field;
    }
  }

  private int compare(int index, int x, int y, int z) {
    int cmp = Integer.compare(xyz[3 * index], x);
    if (cmp == 0) {
      cmp = Integer.compare(xyz[3 * index + 1], y);
    }
    return cmp != 0 ? cmp : Integer.compare(xyz[3 * index + 2], z);
  }

  @Nullable Cell next(Cell cell) {
    int low = 0;
    int high = directions.length - 1;
    while (low <= high) {
      int mid = (low + high) >>> 1;
      int cmp = compare(mid, cell.blockX(), cell.blockY(), cell.blockZ());
      if (cmp < 0) {
        low = mid + 1;
      } else if (cmp > 0) {
        high = mid - 1;
      } else {
        int code = directions[mid];
        return code == 13 ? null : cell.atOffset(code / 9 - 1, code / 3 % 3 - 1, code % 3 - 1);
      }
    }
    return null;
  }
}
