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

package net.whimxiqal.journey.manager;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import net.whimxiqal.journey.Cell;
import net.whimxiqal.journey.JourneyAgent;
import net.whimxiqal.journey.Tunnel;
import net.whimxiqal.journey.navigation.NetherTunnel;
import net.whimxiqal.journey.navigation.SceneTunnel;
import net.whimxiqal.journey.search.RegionGoal;
import org.junit.jupiter.api.Test;

class SceneTunnelTest {
  private final Cell entrance = new Cell(401, 73, -457, 1);
  private final Cell top = new Cell(-1009, 231, 434, 2);
  private final Cell bottom = new Cell(-1009, 92, 434, 2);
  private final Cell exit = new Cell(384, 81, -410, 3);
  private final RegionGoal shaft = new RegionGoal(2,
      List.of(new RegionGoal.Cuboid(-1011, -49, 432, -1007, 310, 436)));
  private final SceneTunnel route = new SceneTunnel(
      Tunnel.builder(entrance, exit).permission("journey.time").build(), shaft);

  @Test
  void sceneSupersedesItsRecordedHalvesWhileKeepingOtherTransfersAndPermissions() {
    var manager = new TunnelManager();
    var first = new NetherTunnel(entrance.atOffset(0, 1, -1), top);
    var second = new NetherTunnel(bottom, exit);
    var unrelated = new NetherTunnel(entrance, top.atOffset(50, 0, 0));
    var otherSeason = new NetherTunnel(exit, top.atOffset(0, -147, 0));
    var anotherExit = new NetherTunnel(bottom.atOffset(0, 143, 0), entrance);
    var ordinary = Tunnel.builder(entrance, top).build();
    manager.register(agent -> List.of(first, second, unrelated, otherSeason, anotherExit, ordinary));
    JourneyAgent player = mock(JourneyAgent.class);
    assertEquals(6, manager.tunnels(player).size()); // no enabled scene

    manager.register(agent -> List.of(route));
    assertEquals(List.of(unrelated, otherSeason, anotherExit, ordinary), manager.tunnels(player));
    when(player.hasPermission("journey.time")).thenReturn(true);
    assertEquals(List.of(unrelated, otherSeason, anotherExit, ordinary, route), manager.tunnels(player));
  }

  @Test
  void sceneCannotContainItsOwnApproachOrLanding() {
    assertThrows(IllegalArgumentException.class, () -> new SceneTunnel(Tunnel.builder(top, exit).build(), shaft));
    assertThrows(IllegalArgumentException.class, () -> new SceneTunnel(Tunnel.builder(entrance, bottom).build(), shaft));
  }
}
