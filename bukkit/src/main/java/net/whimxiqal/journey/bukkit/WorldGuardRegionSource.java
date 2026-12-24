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

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedPolygonalRegion;
import java.util.List;
import net.whimxiqal.journey.search.RegionGoal;
import org.bukkit.World;

/** Isolate the optional WorldGuard types here. No live regions escape the main thread. */
final class WorldGuardRegionSource {
  private WorldGuardRegionSource() {}

  static void snapshot(World world, List<String> ids, List<RegionGoal.Shape> shapes) {
    var container = WorldGuard.getInstance().getPlatform().getRegionContainer();
    var manager = container.get(BukkitAdapter.adapt(world));
    if (manager == null) {
      throw new IllegalArgumentException("WorldGuard has no region manager for " + world.getName());
    }
    for (String id : ids) {
      var region = manager.getRegion(id);
      if (region instanceof ProtectedCuboidRegion box) {
        var min = box.getMinimumPoint();
        var max = box.getMaximumPoint();
        shapes.add(new RegionGoal.Cuboid(min.getX(), min.getY(), min.getZ(), max.getX(), max.getY(), max.getZ()));
      } else if (region instanceof ProtectedPolygonalRegion polygon) {
        var points = polygon.getPoints().stream()
            .map(point -> new RegionGoal.Point(point.getX(), point.getZ()))
            .toList();
        shapes.add(new RegionGoal.Polygon(polygon.getMinimumPoint().getY(), polygon.getMaximumPoint().getY(), points));
      } else {
        throw new IllegalArgumentException("Missing or unsupported WorldGuard region " + id);
      }
    }
  }
}
