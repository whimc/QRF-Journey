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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.logging.Logger;
import net.whimxiqal.journey.Cell;
import net.whimxiqal.journey.navigation.SceneTunnel;
import net.whimxiqal.journey.search.RegionGoal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BukkitTransitLinksTest {
  private static final Logger LOGGER = Logger.getAnonymousLogger();
  private static final String WORLD = "00000000-0000-0000-0000-000000000001";
  private static final String OTHER = "00000000-0000-0000-0000-000000000002";

  @Test
  void missingFileAndUnsurveyedExampleAreDisabled(@TempDir Path folder) throws IOException {
    assertTrue(BukkitTransitLinks.load(folder, LOGGER).links().isEmpty());
    Path file = folder.resolve("transit-links.yml");
    try (var example = getClass().getResourceAsStream("/transit-links.example.yml")) {
      Files.copy(example, file);
    }
    assertTrue(BukkitTransitLinks.load(folder, LOGGER).links().isEmpty());
    Files.writeString(file, Files.readString(file).replace("enabled: false", "enabled: true"));
    var supplier = BukkitTransitLinks.load(folder, LOGGER);
    assertEquals(4, supplier.links().size());
    var snapshots = new java.util.concurrent.atomic.AtomicInteger();
    var routes = supplier.tunnels(null, p -> new Cell(p.x(), p.y(), p.z(), p.world().hashCode()), scene -> {
      snapshots.incrementAndGet();
      var box = switch (scene.region()) {
        case "timetraveltunnel" -> new RegionGoal.Cuboid(-1011, -49, 432, -1007, 310, 436);
        case "twomoonstimetraveltunnel" -> new RegionGoal.Cuboid(-446, 63, 125, -442, 229, 131);
        default -> throw new AssertionError(scene);
      };
      return new RegionGoal(scene.world().hashCode(), List.of(box));
    });
    assertEquals(2, snapshots.get());
    assertEquals(4, routes.size());
    assertTrue(routes.stream().allMatch(SceneTunnel.class::isInstance));
    SceneTunnel tide = (SceneTunnel) routes.stream().filter(t -> t.origin().blockX() == 85).findFirst().orElseThrow();
    assertTrue(tide.scene().contains(new Cell(-444, 225, 128, tide.origin().domain())));
    assertFalse(tide.scene().contains(tide.destination()));
    assertEquals(109, tide.destination().blockX());
  }

  @Test
  void requiresExplicitActivationAndRejectsInvalidEntriesIndividually(@TempDir Path folder) throws IOException {
    Files.writeString(folder.resolve("transit-links.yml"), """
        links:
          implicit:
            from: [%1$s, 1, 70, 3]
            to: [%2$s, 4, 71, 6]
          bad-world:
            enabled: true
            from: [bad, 1, 70, 3]
            to: [%2$s, 4, 71, 6]
          bad-coordinate:
            enabled: true
            from: [%1$s, 1.5, 70, 3]
            to: [%2$s, 4, 71, 6]
          bad-scene:
            enabled: true
            from: [%1$s, 1, 70, 3]
            to: [%2$s, 4, 71, 6]
            scene: [%1$s]
          bad-permission:
            enabled: true
            from: [%1$s, 1, 70, 3]
            to: [%2$s, 4, 71, 6]
            permission: false
          good:
            enabled: true
            from: [%1$s, 1, 70, 3]
            to: [%2$s, -4, 71, 6]
            permission: journey.ferry
            prompt: Board the ferry.
        """.formatted(WORLD, OTHER));
    var supplier = BukkitTransitLinks.load(folder, LOGGER);
    assertEquals(1, supplier.links().size());
    assertEquals("Board the ferry.", supplier.links().getFirst().prompt());
    assertTrue(supplier.tunnels(null, p -> p.world().toString().equals(OTHER)
        ? null : new Cell(p.x(), p.y(), p.z(), 1), scene -> null).isEmpty());
    var tunnels = supplier.tunnels(null, p -> new Cell(p.x(), p.y(), p.z(), (int) p.world().getLeastSignificantBits()), scene -> null);
    assertEquals(1, tunnels.size());
    var tunnel = tunnels.getFirst();
    assertEquals(new Cell(1, 70, 3, 1), tunnel.origin());
    assertEquals(new Cell(-4, 71, 6, 2), tunnel.destination());
    assertEquals(Optional.of("journey.ferry"), tunnel.permission());
    assertTrue(tunnel.testCompletion(tunnel.destination()));
    assertFalse(tunnel.testCompletion(new Cell(-4, 71, 6, 1)));
  }

  @Test
  void unavailableSceneDoesNotTurnIntoAPlainTransferOrDisableOtherLinks(@TempDir Path folder) throws IOException {
    Files.writeString(folder.resolve("transit-links.yml"), """
        links:
          time:
            enabled: true
            from: [%1$s, 85, 65, 10]
            to: [%2$s, 109, 65, 23]
            scene: [%1$s, twomoonstimetraveltunnel]
          return:
            enabled: true
            from: [%2$s, 46, 69, 88]
            to: [%1$s, 31, 65, 75]
        """.formatted(WORLD, OTHER));
    var supplier = BukkitTransitLinks.load(folder, LOGGER);
    var routes = supplier.tunnels(null, p -> new Cell(p.x(), p.y(), p.z(), p.world().hashCode()),
        scene -> { throw new IllegalArgumentException("missing region"); });
    assertEquals(1, routes.size());
    assertEquals(46, routes.getFirst().origin().blockX());
    assertFalse(routes.getFirst() instanceof SceneTunnel);
  }

  @Test
  void acceptsOneWayTransferInOneWorld(@TempDir Path folder) throws IOException {
    Files.writeString(folder.resolve("transit-links.yml"), """
        links:
          elevator:
            enabled: true
            from: [%1$s, 1, 70, 3]
            to: [%1$s, 1, 28, 3]
        """.formatted(WORLD));
    var tunnels = BukkitTransitLinks.load(folder, LOGGER)
        .tunnels(null, p -> new Cell(p.x(), p.y(), p.z(), 1), scene -> null);
    assertEquals(1, tunnels.size());
    assertEquals(70, tunnels.getFirst().origin().blockY());
    assertEquals(28, tunnels.getFirst().destination().blockY());
  }
}
