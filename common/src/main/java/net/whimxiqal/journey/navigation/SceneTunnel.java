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

package net.whimxiqal.journey.navigation;

import java.util.Optional;
import net.whimxiqal.journey.Cell;
import net.whimxiqal.journey.Tunnel;
import net.whimxiqal.journey.search.RegionGoal;

/**
 * A single routing edge through a playable scene. Only the server's portals move the player.
 * The intermediate region is context for the navigator, never a walking destination.
 */
public record SceneTunnel(Tunnel route, RegionGoal scene) implements Tunnel {
  public SceneTunnel {
    if (scene.contains(route.origin()) || scene.contains(route.destination())) {
      throw new IllegalArgumentException("The approach and final landing must be outside the transition scene");
    }
  }

  /** Ignore recorded halves of this direction, leaving other visits and exits intact. */
  public boolean replaces(NetherTunnel recorded) {
    return (recorded.origin().domain() == origin().domain() && scene.contains(recorded.destination()))
        || (scene.contains(recorded.origin()) && recorded.destination().domain() == destination().domain());
  }

  @Override
  public Cell origin() {
    return route.origin();
  }

  @Override
  public Cell destination() {
    return route.destination();
  }

  @Override
  public Optional<String> permission() {
    return route.permission();
  }

  @Override
  public int cost() {
    return route.cost();
  }

  @Override
  public void prompt() {
    route.prompt();
  }

  @Override
  public boolean testCompletion(Cell location) {
    return route.testCompletion(location);
  }
}
