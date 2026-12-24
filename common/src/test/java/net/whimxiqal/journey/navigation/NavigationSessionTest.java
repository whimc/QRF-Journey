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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.whimxiqal.journey.Cell;
import net.whimxiqal.journey.JourneyAgent;
import net.whimxiqal.journey.Tunnel;
import net.whimxiqal.journey.navigation.option.NavigatorOptionValues;
import net.whimxiqal.journey.search.ModeType;
import net.whimxiqal.journey.search.RegionGoal;
import org.junit.jupiter.api.Test;

class NavigationSessionTest {
  private final Cell start = new Cell(1, 80, 1, 0);
  private final Cell approach = start.atOffset(1, 0, 1);
  private final AtomicInteger prompts = new AtomicInteger();

  private NavigationSession session(List<Step> steps, RegionGoal goal) {
    JourneyAgent agent = mock(JourneyAgent.class);
    when(agent.audience()).thenReturn(Audience.empty());
    NavigatorOptionValues values = mock(NavigatorOptionValues.class);
    when(values.value(NavigationManager.COMPLETION_MESSAGE_OPTION)).thenReturn(Component.empty());
    when(values.value(NavigationManager.COMPLETION_TITLE_OPTION)).thenReturn(Component.empty());
    when(values.value(NavigationManager.COMPLETION_SUBTITLE_OPTION)).thenReturn(Component.empty());
    return new NavigationSession(agent, steps, values, goal);
  }

  private NavigationSession portal(Cell landing) {
    var transport = Tunnel.builder(approach, landing).prompt(prompts::incrementAndGet)
        .completionTester(landing::equals).build();
    return session(List.of(new Step(start, 0, ModeType.NONE), new Step(approach, Math.sqrt(2), ModeType.WALK),
        Path.fromTunnel(transport).getSteps().getFirst(),
        new Step(landing.atOffset(1, 0, 0), 1, ModeType.WALK),
        new Step(landing.atOffset(5, 0, 0), 4, ModeType.WALK)), null);
  }

  @Test
  void alternateArrivalInsideRegionSucceedsButAdjacentWallAndOtherFloorsDoNot() {
    Cell end = new Cell(10, 80, 10, 0);
    var goal = new RegionGoal(0, List.of(new RegionGoal.Cuboid(10, 80, 10, 35, 80, 20)));
    var navigation = session(List.of(new Step(start, 0, ModeType.NONE), new Step(end, 13, ModeType.WALK)), goal);
    assertFalse(navigation.visit(new Cell(10, 80, 10, 1)));
    assertFalse(navigation.visit(end.atOffset(0, 1, 0)));
    assertFalse(navigation.visit(end.atOffset(-1, 0, 0)));
    assertTrue(navigation.visit(new Cell(34, 80, 12, 0)));
    assertEquals(NavigationResult.COMPLETED, navigation.resultFuture().join());
    assertTrue(session(List.of(new Step(end, 0, ModeType.NONE)), goal).visit(end));
  }

  @Test
  void pointArrivalRequiresTheRightWorldAndSupportsLongDistances() {
    var navigation = session(List.of(new Step(start, 0, ModeType.NONE)), null);
    assertFalse(navigation.visit(new Cell(1, 80, 1, 1)));
    assertFalse(navigation.visit(start.atOffset(65_536, 0, 0)));
    assertTrue(navigation.visit(start.atOffset(1, 0, 0)));
  }

  @Test
  void twoMoonsPausesOnSameWorldPlatformAndResumesOnlyAtLowTide() {
    Cell entrance = new Cell(85, 65, 10, 1);
    Cell landing = new Cell(109, 65, 23, 2);
    var shaft = new RegionGoal(1, List.of(new RegionGoal.Cuboid(-446, 63, 125, -442, 229, 131)));
    var transfer = new SceneTunnel(Tunnel.builder(entrance, landing).prompt(prompts::incrementAndGet).build(), shaft);
    var navigation = session(List.of(new Step(entrance.atOffset(-1, 0, 0), 0, ModeType.NONE),
        new Step(entrance, 1, ModeType.WALK), Path.fromTunnel(transfer).getSteps().getFirst(),
        new Step(landing.atOffset(1, 0, 0), 1, ModeType.WALK),
        new Step(landing.atOffset(8, 0, 0), 7, ModeType.WALK)), null);
    assertFalse(navigation.visit(entrance));
    assertEquals(1, prompts.get());
    for (int y : List.of(225, 225, 198, 142, 68)) {
      assertFalse(navigation.visit(new Cell(-444, y, 128, 1)));
      assertTrue(navigation.inScene());
      assertEquals(2, navigation.currentStepIndex());
    }
    assertFalse(navigation.visit(new Cell(109, 65, 23, 1))); // same coordinates in high tide
    assertTrue(navigation.inScene());
    assertFalse(navigation.visit(landing));
    assertFalse(navigation.inScene());
    assertEquals(3, navigation.currentStepIndex());
    assertEquals(1, prompts.get());
    assertTrue(navigation.visit(landing.atOffset(8, 0, 0)));
  }

  @Test
  void tiltedMeltingShaftDoesNotCompleteAVisitToTheDestinationWorld() {
    Cell frozen = new Cell(189, 83, 179, 1);
    Cell exit = new Cell(413, 69, -505, 2);
    var shaft = new RegionGoal(2, List.of(new RegionGoal.Cuboid(-1011, -49, 432, -1007, 310, 436)));
    var broadGoal = new RegionGoal(2, List.of(new RegionGoal.Cuboid(-1100, -60, -600, 500, 315, 500)));
    var transfer = new SceneTunnel(Tunnel.builder(frozen, exit).prompt(prompts::incrementAndGet).build(), shaft);
    var navigation = session(List.of(new Step(frozen, 0, ModeType.NONE),
        Path.fromTunnel(transfer).getSteps().getFirst()), broadGoal);
    // The first move we saw was already in the destination world, on the jump platform.
    assertFalse(navigation.visit(new Cell(-1009, 84, 434, 2)));
    assertFalse(navigation.visit(new Cell(-1009, -36, 434, 2)));
    assertTrue(navigation.inScene());
    assertEquals(0, prompts.get());
    assertTrue(navigation.visit(exit));
    assertFalse(navigation.inScene());
  }

  @Test
  void sameWorldTransportWaitsForConfirmedLandingAndPromptsOnlyOnce() {
    var landing = new Cell(30, 80, 30, 0);
    var navigation = portal(landing);
    navigation.visit(start);
    navigation.visit(approach);
    assertEquals(1, prompts.get());
    assertEquals(2, navigation.currentStepIndex());
    navigation.visit(landing.atOffset(1, 0, 0));
    assertEquals(2, navigation.currentStepIndex());
    navigation.visit(landing);
    assertEquals(3, navigation.currentStepIndex());
    assertEquals(1, prompts.get());
  }

  @Test
  void skippedApproachAndIntermediateShaftDoNotStallOrPromptAfterLanding() {
    var landing = new Cell(30, 80, 30, 1);
    var navigation = portal(landing);
    navigation.visit(start);
    navigation.visit(new Cell(30, 299, 30, 2));
    assertEquals(1, navigation.currentStepIndex());
    navigation.visit(landing);
    assertEquals(3, navigation.currentStepIndex());
    assertEquals(0, prompts.get());
    assertTrue(navigation.visit(landing.atOffset(5, 0, 0)));
  }
}
