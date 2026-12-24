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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.whimxiqal.journey.Cell;
import net.whimxiqal.journey.JourneyAgent;
import net.whimxiqal.journey.Tunnel;
import net.whimxiqal.journey.TunnelSupplier;
import net.whimxiqal.journey.bukkit.util.BukkitUtil;
import net.whimxiqal.journey.navigation.NetherTunnel;
import net.whimxiqal.journey.navigation.SceneTunnel;
import net.whimxiqal.journey.search.RegionGoal;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** Operator-verified, one-way transfers. The actual portal plugin handles travel. */
record BukkitTransitLinks(List<Link> links, Logger logger) implements TunnelSupplier {
  private static final Set<String> KEYS = Set.of("enabled", "from", "to", "permission", "prompt", "scene");

  private static UUID worldId(String id) {
    UUID world = UUID.fromString(id);
    if (!world.toString().equalsIgnoreCase(id)) {
      throw new IllegalArgumentException("expected a full world UUID");
    }
    return world;
  }

  record Scene(UUID world, String region) {
    static Scene parse(Object value) {
      if (!(value instanceof List<?> tuple) || tuple.size() != 2
          || !(tuple.get(0) instanceof String id) || !(tuple.get(1) instanceof String name) || name.isBlank()) {
        throw new IllegalArgumentException("expected scene [world UUID, WorldGuard region ID]");
      }
      return new Scene(worldId(id), name);
    }

    RegionGoal resolve() {
      var loaded = Bukkit.getWorld(world);
      if (loaded == null || !Bukkit.getPluginManager().isPluginEnabled("WorldGuard")) {
        throw new IllegalArgumentException("scene requires its world and WorldGuard to be loaded");
      }
      var shapes = new ArrayList<RegionGoal.Shape>();
      WorldGuardRegionSource.snapshot(loaded, List.of(region), shapes);
      return new RegionGoal(BukkitUtil.getDomain(loaded), shapes);
    }
  }

  record Endpoint(UUID world, int x, int y, int z) {
    static Endpoint parse(Object value) {
      if (!(value instanceof List<?> tuple) || tuple.size() != 4
          || !(tuple.get(0) instanceof String id) || !(tuple.get(1) instanceof Integer x)
          || !(tuple.get(2) instanceof Integer y) || !(tuple.get(3) instanceof Integer z)) {
        throw new IllegalArgumentException("expected [world UUID, x, y, z] with integer coordinates");
      }
      return new Endpoint(worldId(id), x, y, z);
    }

    Cell resolve() {
      var loaded = Bukkit.getWorld(world);
      if (loaded == null || y < loaded.getMinHeight() || y >= loaded.getMaxHeight()) {
        return null;
      }
      return new Cell(x, y, z, BukkitUtil.getDomain(loaded));
    }
  }

  record Link(Endpoint from, Endpoint to, Scene scene, String permission, String prompt) {}

  static BukkitTransitLinks load(Path folder, Logger logger) {
    Path file = folder.resolve("transit-links.yml");
    if (!Files.isRegularFile(file)) {
      return new BukkitTransitLinks(List.of(), logger);
    }
    List<Link> enabled = new ArrayList<>();
    try {
      var yaml = new YamlConfiguration();
      yaml.load(file.toFile());
      var entries = yaml.getConfigurationSection("links");
      if (entries == null) {
        throw new InvalidConfigurationException("expected a links section");
      }
      for (String id : entries.getKeys(false)) {
        var entry = entries.getConfigurationSection(id);
        if (entry == null || !Boolean.TRUE.equals(entry.get("enabled"))) {
          continue;
        }
        try {
          if (!KEYS.containsAll(entry.getKeys(false))) {
            throw new IllegalArgumentException("unknown link property");
          }
          Endpoint from = Endpoint.parse(entry.get("from"));
          Endpoint to = Endpoint.parse(entry.get("to"));
          if (from.equals(to)) {
            throw new IllegalArgumentException("the approach and landing are identical");
          }
          Scene scene = entry.contains("scene") ? Scene.parse(entry.get("scene")) : null;
          enabled.add(new Link(from, to, scene, optionalText(entry, "permission"), optionalText(entry, "prompt")));
        } catch (IllegalArgumentException e) {
          logger.warning("Ignoring transit link " + id + " (" + e.getMessage() + ")");
        }
      }
    } catch (IOException | InvalidConfigurationException e) {
      logger.warning("Ignoring transit-links.yml (" + e.getMessage() + ")");
      return new BukkitTransitLinks(List.of(), logger);
    }
    return new BukkitTransitLinks(List.copyOf(enabled), logger);
  }

  private static String optionalText(ConfigurationSection entry, String key) {
    if (!entry.contains(key)) {
      return null;
    }
    if (!(entry.get(key) instanceof String text) || text.isBlank()) {
      throw new IllegalArgumentException(key + " must be nonempty text");
    }
    return text.strip();
  }

  @Override
  public List<Tunnel> tunnels(JourneyAgent agent) {
    return tunnels(agent, Endpoint::resolve, Scene::resolve);
  }

  // Resolve anew for each request so unloaded worlds disappear without activating or generating them.
  List<Tunnel> tunnels(JourneyAgent agent, Function<Endpoint, Cell> resolve, Function<Scene, RegionGoal> snapshot) {
    List<Tunnel> tunnels = new ArrayList<>();
    // Several directions can share one shaft. Take one immutable snapshot per request.
    var scenes = new HashMap<Scene, RegionGoal>();
    for (Link link : links) {
      Cell from = resolve.apply(link.from());
      Cell to = resolve.apply(link.to());
      if (from == null || to == null) {
        continue;
      }
      var tunnel = Tunnel.builder(from, to).cost(NetherTunnel.COST)
          .completionTester(cell -> cell.domain() == to.domain() && cell.distanceToSquared(to) <= 1);
      if (link.permission() != null) {
        tunnel.permission(link.permission());
      }
      if (link.prompt() != null && agent != null) {
        tunnel.prompt(() -> agent.audience().sendMessage(Component.text(link.prompt())));
      }
      if (link.scene() == null) {
        tunnels.add(tunnel.build());
      } else {
        try {
          RegionGoal scene = scenes.computeIfAbsent(link.scene(), snapshot);
          tunnels.add(new SceneTunnel(tunnel.build(), scene));
        } catch (RuntimeException | LinkageError e) {
          logger.warning("Skipping transit through " + link.scene().region() + " (" + e.getMessage() + ")");
        }
      }
    }
    return tunnels;
  }
}
