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
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Logger;
import net.whimxiqal.journey.bukkit.util.BukkitUtil;
import net.whimxiqal.journey.search.RegionGoal;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** Main-thread configuration for named public waypoints. Each request gets its own snapshot. */
final class BukkitRegionGoals {
  record Mapping(RegionGoal goal, Path field) {}
  private static final Mapping UNMAPPED = new Mapping(null, null);

  private final Path file;
  private final Logger logger;
  private FileTime modified;
  private ConfigurationSection waypoints;

  BukkitRegionGoals(Path dataFolder, Logger logger) {
    file = dataFolder.resolve("region-goals.yml");
    this.logger = logger;
  }

  Mapping resolve(String id, int domain, UUID worldId) {
    if (id == null || id.isBlank() || id.contains("/")) {
      return UNMAPPED;
    }
    try {
      refresh();
      if (waypoints == null) {
        return UNMAPPED;
      }
      var entry = waypoints.getConfigurationSection(id.toLowerCase(Locale.ROOT));
      if (entry == null || !worldId.toString().equalsIgnoreCase(entry.getString("world"))) {
        return UNMAPPED;
      }
      List<RegionGoal.Shape> shapes = new ArrayList<>();
      for (Object item : list(entry, "cuboids")) {
        if (!(item instanceof List<?> box) || box.size() != 6 || !box.stream().allMatch(Integer.class::isInstance)) {
          throw new IllegalArgumentException("Each cuboid needs six integer coordinates");
        }
        shapes.add(new RegionGoal.Cuboid((int) box.get(0), (int) box.get(1), (int) box.get(2),
            (int) box.get(3), (int) box.get(4), (int) box.get(5)));
      }
      List<?> regions = list(entry, "regions");
      if (!regions.isEmpty()) {
        if (!regions.stream().allMatch(name -> name instanceof String s && !s.isBlank())) {
          throw new IllegalArgumentException("Each region must be a WorldGuard region ID");
        }
        if (!Bukkit.getPluginManager().isPluginEnabled("WorldGuard")) {
          throw new IllegalArgumentException("WorldGuard is required for named regions");
        }
        WorldGuardRegionSource.snapshot(BukkitUtil.getWorld(worldId), entry.getStringList("regions"), shapes);
      }
      RegionGoal goal = shapes.isEmpty() ? null : new RegionGoal(domain, shapes);
      return new Mapping(goal, resolveField(id, entry.getString("field")));
    } catch (IOException | InvalidConfigurationException | RuntimeException | LinkageError e) {
      logger.warning("Ignoring region-goals.yml mapping for " + id + " (" + e.getMessage() + ")");
      return UNMAPPED;
    }
  }

  private static List<?> list(ConfigurationSection entry, String name) {
    if (!entry.contains(name)) {
      return List.of();
    }
    if (!(entry.get(name) instanceof List<?> items)) {
      throw new IllegalArgumentException(name + " must be a list");
    }
    return items;
  }

  private void refresh() throws IOException, InvalidConfigurationException {
    if (!Files.isRegularFile(file)) {
      waypoints = null;
      modified = null;
      return;
    }
    FileTime timestamp = Files.getLastModifiedTime(file);
    if (!timestamp.equals(modified)) {
      waypoints = null;
      modified = timestamp;
      var yaml = new YamlConfiguration();
      // Public IDs may contain literal periods.
      yaml.options().pathSeparator('/');
      yaml.load(file.toFile());
      waypoints = yaml.getConfigurationSection("waypoints");
    }
  }

  private Path resolveField(String id, String name) {
    if (name == null) {
      return null;
    }
    Path fields = file.resolveSibling("fields");
    if (name.matches("[a-zA-Z0-9][a-zA-Z0-9_.-]*")
        && Files.isDirectory(fields, LinkOption.NOFOLLOW_LINKS)
        && Files.isRegularFile(fields.resolve(name), LinkOption.NOFOLLOW_LINKS)) {
      return fields.resolve(name);
    }
    logger.warning("Ignoring invalid or missing Journey field for " + id);
    return null;
  }
}
