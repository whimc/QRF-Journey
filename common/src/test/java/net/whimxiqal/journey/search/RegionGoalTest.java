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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.whimxiqal.journey.Cell;
import net.whimxiqal.journey.search.RegionGoal.Cuboid;
import net.whimxiqal.journey.search.RegionGoal.Point;
import net.whimxiqal.journey.search.RegionGoal.Polygon;
import org.junit.jupiter.api.Test;

class RegionGoalTest {
  @Test
  void unionIsWorldScopedAndIncludesBoundaryBlocks() {
    var shapes = new ArrayList<RegionGoal.Shape>();
    shapes.add(new Cuboid(-10, -1, -5, -8, 2, 6));
    shapes.add(new Cuboid(8, 10, 0, 8, 10, 0));
    RegionGoal goal = new RegionGoal(1, shapes);
    shapes.clear();

    assertTrue(goal.contains(new Cell(-10, -1, -5, 1)));
    assertTrue(goal.contains(new Cell(-8, 2, 6, 1)));
    assertTrue(goal.contains(new Cell(8, 10, 0, 1)));
    assertFalse(goal.contains(new Cell(0, 0, 0, 1)));
    assertFalse(goal.contains(new Cell(8, 10, 0, 2)));
    assertEquals(Double.POSITIVE_INFINITY, goal.distance(new Cell(8, 10, 0, 2)));
    assertEquals(5, goal.distance(new Cell(5, 14, 0, 1)));
    assertEquals(25_000_000, goal.distance(new Cell(25_000_008, 10, 0, 1)));
  }

  @Test
  void polygonRespectsConcavityAndVerticalBounds() {
    var points = new ArrayList<>(List.of(new Point(0, 0), new Point(6, 0), new Point(6, 2),
        new Point(2, 2), new Point(2, 6), new Point(0, 6)));
    RegionGoal goal = new RegionGoal(7, List.of(new Polygon(70, 75, points)));
    points.clear();

    assertTrue(goal.contains(new Cell(1, 70, 5, 7)));
    assertTrue(goal.contains(new Cell(6, 75, 2, 7)));
    assertTrue(goal.contains(new Cell(3, 72, 2, 7)));
    assertTrue(goal.contains(new Cell(2, 72, 5, 7)));
    assertFalse(goal.contains(new Cell(5, 72, 5, 7)));
    assertFalse(goal.contains(new Cell(1, 69, 5, 7)));
    assertEquals(1, goal.distance(new Cell(1, 69, 5, 7)));
    assertEquals(5, goal.distance(new Cell(5, 79, 5, 7)));
  }

  @Test
  void diagonalEdgeDistanceIsIndependentOfWinding() {
    var triangle = List.of(new Point(-3, -3), new Point(3, -3), new Point(-3, 3));
    for (var points : List.of(triangle, triangle.reversed())) {
      RegionGoal goal = new RegionGoal(3, List.of(new Polygon(1, 1, points)));
      assertTrue(goal.contains(new Cell(-1, 1, 1, 3)));
      assertTrue(goal.contains(new Cell(-1, 1, -1, 3)));
      assertFalse(goal.contains(new Cell(1, 1, 1, 3)));
      assertEquals(Math.sqrt(2), goal.distance(new Cell(1, 1, 1, 3)), 1e-9);
    }
  }

  @Test
  void rejectsMissingOrInvertedGeometry() {
    assertThrows(IllegalArgumentException.class, () -> new RegionGoal(1, List.of()));
    assertThrows(IllegalArgumentException.class, () -> new Cuboid(-1, 75, 0, 1, 74, 1));
    assertThrows(IllegalArgumentException.class, () -> new Polygon(70, 75, List.of(new Point(0, 0))));
  }
}
