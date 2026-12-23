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

package net.whimxiqal.journey.bukkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.UUID;
import java.util.logging.Logger;
import net.whimxiqal.journey.Cell;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BukkitRegionGoalsTest {
  private static final UUID WORLD = UUID.fromString("eb473101-56b0-4f61-8c42-8f70eef23acd");

  @Test
  void exampleWorksWithoutWorldGuardAndOnlyForTheExactIdAndWorld(@TempDir Path folder) throws IOException {
    BukkitRegionGoals goals = new BukkitRegionGoals(folder, Logger.getAnonymousLogger());
    assertNull(goals.resolve("poi-coast_south", 2, WORLD).goal());
    try (var example = getClass().getResourceAsStream("/region-goals.example.yml")) {
      Files.copy(example, folder.resolve("region-goals.yml"));
    }
    Path field = Files.createFile(Files.createDirectory(folder.resolve("fields")).resolve("coast.jwf"));
    var mapped = goals.resolve("poi-coast_south", 2, WORLD);
    assertTrue(mapped.goal().contains(new Cell(0, 75, 280, 2)));
    assertFalse(mapped.goal().contains(new Cell(0, 75, 280, 3)));
    assertEquals(field, mapped.field());
    assertNull(goals.resolve("poi-coast_south", 2, UUID.randomUUID()).goal());
    assertNull(goals.resolve("poi-coast_north", 2, WORLD).goal());
    assertNull(goals.resolve(null, 2, WORLD).goal());
    Files.delete(folder.resolve("region-goals.yml"));
    assertNull(goals.resolve("poi-coast_south", 2, WORLD).goal());
    assertTrue(mapped.goal().contains(new Cell(0, 75, 280, 2)));
  }

  @Test
  void fieldOnlyReloadAndInvalidEntriesAreIsolated(@TempDir Path folder) throws IOException {
    BukkitRegionGoals goals = new BukkitRegionGoals(folder, Logger.getAnonymousLogger());
    Path config = folder.resolve("region-goals.yml");
    Path field = Files.createFile(Files.createDirectory(folder.resolve("fields")).resolve("point.jwf"));
    Files.createFile(folder.resolve("outside.jwf"));
    Files.writeString(config, """
        waypoints:
          a.b:
            world: %s
            field: point.jwf
          broken:
            world: %s
            cuboids: [[0, 8, 2, 1, 7, 3]]
          area:
            world: %s
            cuboids: [[0, 4, 2, 1, 7, 3], [5, 4, 0, 7, 7, 2]]
            field: ../outside.jwf
        """.formatted(WORLD, WORLD, WORLD));
    assertNull(goals.resolve("broken", 0, WORLD).goal());
    var point = goals.resolve("A.B", 0, WORLD);
    assertNull(point.goal());
    assertEquals(field, point.field());
    var area = goals.resolve("area", 0, WORLD);
    assertNull(area.field());
    assertTrue(area.goal().contains(new Cell(0, 5, 2, 0)));
    assertTrue(area.goal().contains(new Cell(6, 5, 2, 0)));

    Files.writeString(config, "waypoints: {}");
    Files.setLastModifiedTime(config, FileTime.fromMillis(123456));
    assertNull(goals.resolve("a.b", 0, WORLD).field());
    assertNull(goals.resolve("area", 0, WORLD).goal());
  }
}
