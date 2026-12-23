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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import net.whimxiqal.journey.Cell;
import net.whimxiqal.journey.JourneyAgent;
import net.whimxiqal.journey.Tunnel;
import org.junit.jupiter.api.Test;

class PortalRoutingTest {

  private static Tunnel tunnel(int from, int to) {
    return Tunnel.builder(new Cell(0, 75, 0, from), new Cell(10, 75, 0, to)).build();
  }

  @Test
  void keepsOneWayChainAndParallelPortalsButRemovesUnusableBranches() {
    Tunnel first = tunnel(1, 2);
    Tunnel alternate = Tunnel.builder(new Cell(8, 74, 2, 1), new Cell(4, 70, 0, 2)).build();
    Tunnel last = tunnel(2, 3);
    List<Tunnel> available = List.of(tunnel(4, 2), first, alternate, tunnel(2, 5),
        tunnel(5, 6), tunnel(6, 5), last, tunnel(7, 8));

    assertEquals(List.of(first, alternate, last), GraphGoalSearchSession.relevantTunnels(available, 1, 3));
    assertEquals(List.of(), GraphGoalSearchSession.relevantTunnels(available, 3, 1));
  }

  @Test
  void twoEntrancesIntoTheSameWorldDoNotImplyAnExit() {
    // Tilted Warm and Frozen both enter Melting. Only an explicit onward portal can reach Frozen.
    Tunnel warmToMelting = tunnel(1, 2);
    Tunnel frozenToMelting = tunnel(3, 2);
    List<Tunnel> incoming = List.of(warmToMelting, frozenToMelting);
    assertEquals(List.of(), GraphGoalSearchSession.relevantTunnels(incoming, 1, 3));
    assertEquals(List.of(), GraphGoalSearchSession.relevantTunnels(incoming, 3, 1));
  }

  @Test
  void sameWorldGoalKeepsElevatorsAndReturningShortcuts() {
    Tunnel elevator = tunnel(1, 1);
    Tunnel outbound = tunnel(1, 2);
    Tunnel inbound = tunnel(2, 1);
    List<Tunnel> available = List.of(elevator, outbound, inbound, tunnel(1, 3), tunnel(4, 1));
    assertEquals(List.of(elevator, outbound, inbound), GraphGoalSearchSession.relevantTunnels(available, 1, 1));
  }

  @Test
  void worldSearchRequiresCachedLegsOnlyOnFirstPass() {
    Tunnel portal = tunnel(1, 2);
    DomainGoalSearchSession session = new DomainGoalSearchSession(null, SearchSession.Caller.PLUGIN,
        mock(JourneyAgent.class), portal.origin(), 2, false);
    DomainSearchGraph graph = session.createSearchGraph();
    DestinationPathTrial leg = mock(DestinationPathTrial.class);
    graph.addEdge(graph.getOriginNode(), portal, leg);

    assertNull(graph.calculate(true));
    assertNotNull(graph.calculate(false));
    when(leg.isFromCache()).thenReturn(true);
    assertNotNull(graph.calculate(true));
    assertNotNull(graph.calculate(false));
  }
}
