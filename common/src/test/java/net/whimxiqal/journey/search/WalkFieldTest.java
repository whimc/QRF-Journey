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

import static org.junit.jupiter.api.Assertions.*;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPOutputStream;
import net.whimxiqal.journey.Cell;
import net.whimxiqal.journey.Journey;
import net.whimxiqal.journey.JourneyTestHarness;
import net.whimxiqal.journey.data.Waypoint;
import net.whimxiqal.journey.navigation.Step;
import net.whimxiqal.journey.navigation.mode.WalkMode;
import net.whimxiqal.journey.platform.TestJourneyPlayer;
import net.whimxiqal.journey.platform.TestPlatformProxy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WalkFieldTest extends JourneyTestHarness {
  private static final String ID = "poi-coast_south";
  @TempDir Path folder;
  private UUID world;
  private Cell start;
  private Cell marker;
  private RegionGoal region;
  private DestinationGoalSearchSession session;

  @BeforeEach
  void setup() {
    start = TestPlatformProxy.pois.get("1"); // (6, 0, 1), an enclosed corridor with its only exit to the west
    world = Journey.get().domainManager().domainId(start.domain());
    marker = start.atOffset(0, 0, 335); // deliberately outside the modeled world
    region = new RegionGoal(start.domain(), List.of(new RegionGoal.Cuboid(2, 0, 1, 3, 0, 1)));
    session = new DestinationGoalSearchSession(new TestJourneyPlayer(PLAYER_UUID), start, marker, false, true, ID);
    session.setRegionGoal(region);
  }

  private Path write(int... moves) throws IOException {
    Path file = folder.resolve("test.jwf");
    try (var out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(file)))) {
      out.writeInt(0x4a574631);
      out.writeLong(world.getMostSignificantBits());
      out.writeLong(world.getLeastSignificantBits());
      out.writeUTF(ID);
      out.writeInt(moves.length);
      for (int i = 0; i < moves.length; i++) {
        out.writeInt(3 + i);
        out.writeInt(0);
        out.writeInt(1);
        out.writeByte(moves[i]);
        out.writeByte(0);
        out.writeByte(0);
      }
    }
    return file;
  }

  @Test
  void loaderScopesByUuidAndCanonicalIdAndRejectsDamage() throws Exception {
    Path file = write(0, -1, -1, -1);
    WalkField field = WalkField.load(file, world, ID);
    assertNotNull(field);
    assertSame(field, WalkField.load(file, world, ID));
    assertEquals(start.atOffset(-1, 0, 0), field.next(start));
    assertNull(field.next(start.atOffset(-3, 0, 0)));
    assertNull(field.next(start.atOffset(0, 1, 0)));
    assertNull(WalkField.load(file, UUID.randomUUID(), ID));
    assertNull(WalkField.load(file, world, "npc-other"));
    assertThrows(IOException.class, () -> WalkField.read(write(0, -2), world, ID));
    assertThrows(IOException.class, () -> WalkField.read(write(-1, -1), world, ID));
    byte[] damaged = Files.readAllBytes(write(0, -1));
    damaged[damaged.length - 8] ^= 1;
    Files.write(file, damaged);
    assertThrows(IOException.class, () -> WalkField.read(file, world, ID));
  }

  private DestinationPathTrial solve(Path file, RegionGoal goal, Cell destination) throws Exception {
    var trial = new DestinationPathTrial(session, start, destination, List.of(new WalkMode()), goal,
        WalkField.read(file, world, ID));
    for (int i = 0; i < 20 && !trial.run(); i++) {
      // Let a long route yield across work cycles.
    }
    assertEquals(ResultState.STOPPED_SUCCESSFUL, trial.future().get(1, TimeUnit.SECONDS).state());
    assertEquals(start.atOffset(-3, 0, 0), trial.getPath().getDestination());
    assertEquals(3, trial.getLength());
    assertEquals(List.of(ModeType.NONE, ModeType.WALK, ModeType.WALK, ModeType.WALK),
        trial.getPath().getSteps().stream().map(Step::mode).toList());
    return trial;
  }

  @Test
  void directAndPartialCoverageCanBypassExpansionsAndYield() throws Exception {
    double oldBudget = PathTrial.CELLS_PER_EXECUTION_CYCLE;
    try {
      PathTrial.CELLS_PER_EXECUTION_CYCLE = 1;
      var direct = solve(write(0, -1, -1, -1), region, marker);
      assertEquals(1, direct.getTotalVisitedCells());
      assertTrue(direct.getCycles() > 1);
      var partial = solve(write(0, -1, -1), region, marker);
      assertEquals(2, partial.getTotalVisitedCells());
      assertEquals(1, solve(write(0, -1, -1, -1), null, start.atOffset(-3, 0, 0)).getTotalVisitedCells());
    } finally {
      PathTrial.CELLS_PER_EXECUTION_CYCLE = oldBudget;
    }
  }

  @Test
  void blockedStepCycleAndOldTerminalYieldToLiveSearch() throws Exception {
    // A step east from (6, 0, 1) would hit a wall. A 6 -> 5 -> 6 loop must also be rejected.
    assertTrue(solve(write(0, -1, -1, 1), region, marker).getTotalVisitedCells() > 1);
    assertTrue(solve(write(0, -1, 1, -1), region, marker).getTotalVisitedCells() > 1);
    assertTrue(solve(write(0, -1, 0, -1), region, marker).getTotalVisitedCells() > 1);
  }

  @Test
  void finalLegAndItineraryStopInsideRegionAndExcludeSyntheticTunnels() throws Exception {
    session.setRouteField(write(0, -1, -1, -1));
    session.initialize();
    var itinerary = session.search().get(5, TimeUnit.SECONDS).itinerary();
    assertNotNull(itinerary);
    assertNull(session.stateInfo.searchGraph, "A covered start should skip portal SQL and graph construction");
    assertEquals(4, itinerary.steps().size());
    assertTrue(region.contains(itinerary.steps().getLast().location()));
    assertFalse(itinerary.steps().stream().anyMatch(step -> step.mode() == ModeType.TUNNEL));
    assertNotEquals(marker, itinerary.steps().getLast().location());
  }

  @Test
  void brokenDirectFieldReopensPortalGraphAndReachesRegion() throws Exception {
    session.setRouteField(write(0, -1, -1, 1));
    session.initialize();
    var result = session.search().get(5, TimeUnit.SECONDS);
    assertNotNull(session.stateInfo.searchGraph);
    assertEquals(ResultState.STOPPED_SUCCESSFUL, result.state());
    assertEquals(start.atOffset(-3, 0, 0), result.itinerary().steps().getLast().location());
  }

  @Test
  void alreadyInRegionDoesNotNeedAnyGraph() throws Exception {
    session.setRegionGoal(new RegionGoal(start.domain(), List.of(new RegionGoal.Cuboid(6, 0, 1, 8, 0, 1))));
    session.initialize();
    var result = session.search().get(5, TimeUnit.SECONDS);
    assertNull(session.stateInfo.searchGraph);
    assertEquals(1, result.itinerary().steps().size());
    assertEquals(start, result.itinerary().steps().getFirst().location());
  }

  @Test
  void crossWorldGoalChangesOnlyTheFinalLeg() throws Exception {
    Cell third = TestPlatformProxy.pois.get("3");
    var goal = new RegionGoal(third.domain(), List.of(new RegionGoal.Cuboid(1, 0, 4, 1, 0, 5)));
    var request = new DestinationGoalSearchSession(new TestJourneyPlayer(PLAYER_UUID), start,
        third.atOffset(100, 0, 100), false, true, ID);
    // The isolated room containing "3" can only be accessed by going through world 2.
    assertThrows(IllegalArgumentException.class, () -> request.setRegionGoal(new RegionGoal(
        third.domain() + 1, region.shapes())));
    request.setRegionGoal(goal);
    request.initialize();
    var itinerary = request.search().get(5, TimeUnit.SECONDS).itinerary();
    assertNotNull(itinerary);
    assertTrue(goal.contains(itinerary.steps().getLast().location()));
    assertEquals(2, itinerary.steps().stream().filter(s -> s.mode() == ModeType.TUNNEL).count());
  }

  @Test
  void legacyMarkerResolutionIsWorldSpecificAndDeclinesAmbiguity() {
    Waypoint target = new Waypoint(ID, marker, true);
    Waypoint elsewhere = new Waypoint("elsewhere", new Cell(6, 0, 336, marker.domain() + 1), true);
    assertEquals(ID, DestinationGoalSearchSession.uniqueMarkerId(marker, List.of(target, elsewhere)));
    assertNull(DestinationGoalSearchSession.uniqueMarkerId(marker, List.of(elsewhere)));
    assertNull(DestinationGoalSearchSession.uniqueMarkerId(marker, List.of(target, new Waypoint("npc", marker, true))));
    assertNull(new DestinationGoalSearchSession(new TestJourneyPlayer(PLAYER_UUID), start, marker, false, true, null)
        .publicWaypointId());
  }
}
