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
