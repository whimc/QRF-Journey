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

import java.util.List;
import net.whimxiqal.journey.Cell;

/**
 * An immutable union of inclusive block regions in one world. Snapshot on the main thread,
 * then use from pathfinding workers without consulting Bukkit or WorldGuard.
 */
public record RegionGoal(int domain, List<Shape> shapes) {
  public RegionGoal {
    shapes = List.copyOf(shapes);
    if (shapes.isEmpty()) {
      throw new IllegalArgumentException("A region goal needs at least one shape");
    }
  }

  public boolean contains(Cell cell) {
    return cell.domain() == domain && distanceSquared(cell) == 0;
  }

  /** Distance to the continuous volume, a lower bound on travel to any block in the goal. */
  public double distance(Cell cell) {
    return cell.domain() == domain ? Math.sqrt(distanceSquared(cell)) : Double.POSITIVE_INFINITY;
  }

  private double distanceSquared(Cell cell) {
    double nearest = Double.POSITIVE_INFINITY;
    for (Shape shape : shapes) {
      nearest = Math.min(nearest, shape.distanceSquared(cell));
      if (nearest == 0) {
        break;
      }
    }
    return nearest;
  }

  private static double gap(int value, int min, int max) {
    return Math.max(0, Math.max((double) min - value, (double) value - max));
  }

  public sealed interface Shape permits Cuboid, Polygon {
    double distanceSquared(Cell cell);
  }

  public record Cuboid(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) implements Shape {
    public Cuboid {
      if (minX > maxX || minY > maxY || minZ > maxZ) {
        throw new IllegalArgumentException("Cuboid minimum must not exceed maximum");
      }
    }

    @Override
    public double distanceSquared(Cell cell) {
      double dx = gap(cell.blockX(), minX, maxX);
      double dy = gap(cell.blockY(), minY, maxY);
      double dz = gap(cell.blockZ(), minZ, maxZ);
      return dx * dx + dy * dy + dz * dz;
    }
  }

  public record Point(int x, int z) {}

  /** A horizontal polygon extruded from minY to maxY, including vertices and edges. */
  public record Polygon(int minY, int maxY, List<Point> points) implements Shape {
    public Polygon {
      points = List.copyOf(points);
      if (minY > maxY || points.size() < 3) {
        throw new IllegalArgumentException("Polygon needs ordered heights and at least three vertices");
      }
    }

    @Override
    public double distanceSquared(Cell cell) {
      double dy = gap(cell.blockY(), minY, maxY);
      boolean inside = false;
      double nearest = Double.POSITIVE_INFINITY;
      Point a = points.getLast();
      for (Point b : points) {
        double dx = (double) b.x - a.x;
        double dz = (double) b.z - a.z;
        double px = (double) cell.blockX() - a.x;
        double pz = (double) cell.blockZ() - a.z;
        double cross = dx * pz - dz * px;

        // Crossings of a ray pointing east. Count just one end of an edge at a shared vertex.
        if ((a.z > cell.blockZ()) != (b.z > cell.blockZ()) && (cross > 0) == (dz > 0)) {
          inside = !inside;
        }

        // The nearest boundary point is a vertex or the perpendicular projection onto an edge.
        nearest = Math.min(nearest, px * px + pz * pz);
        double projection = px * dx + pz * dz;
        double lengthSquared = dx * dx + dz * dz;
        if (projection > 0 && projection < lengthSquared) {
          nearest = Math.min(nearest, cross * cross / lengthSquared);
        }
        a = b;
      }
      return dy * dy + (inside ? 0 : nearest);
    }
  }
}
