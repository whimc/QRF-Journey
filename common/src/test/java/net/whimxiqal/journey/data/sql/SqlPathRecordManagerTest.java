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

package net.whimxiqal.journey.data.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.whimxiqal.journey.Cell;
import net.whimxiqal.journey.Journey;
import net.whimxiqal.journey.navigation.Path;
import net.whimxiqal.journey.navigation.Step;
import net.whimxiqal.journey.search.DestinationPathTrial;
import net.whimxiqal.journey.search.ModeType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SqlPathRecordManagerTest {
  private static final Set<ModeType> WALK = Set.of(ModeType.WALK);
  private final UUID world = UUID.randomUUID();
  private final SqlConnectionController connections = mock(SqlConnectionController.class);
  private final SqlPathRecordManager cache = new SqlPathRecordManager(connections);
  private Cell start;
  private Cell end;

  @BeforeEach
  void createCache(@TempDir java.nio.file.Path directory) throws Exception {
    Journey.create();
    String url = "jdbc:sqlite:" + directory.resolve("cache.db");
    when(connections.establishConnection()).thenAnswer(invocation -> DriverManager.getConnection(url));
    try (var schema = getClass().getResourceAsStream("/data/sql/schema/sqlite.sql");
         var connection = connections.establishConnection();
         var statement = connection.createStatement()) {
      for (String sql : new String(schema.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
        if (!sql.isBlank()) {
          statement.execute(sql);
        }
      }
    }

    start = new Cell(-12, 75, 32, Journey.get().domainManager().domainIndex(world));
    end = start.atOffset(1, 0, -1);
    savePath(ModeType.WALK, WALK, start.distanceTo(end));
  }

  private void savePath(ModeType mode, Set<ModeType> modes, double cost) {
    Path path = new Path(start, List.of(new Step(start, 0, ModeType.NONE),
        new Step(end, cost, mode)), cost);
    DestinationPathTrial trial = mock(DestinationPathTrial.class);
    when(trial.getPath()).thenReturn(path);
    when(trial.getDomain()).thenReturn(start.domain());
    when(trial.getOrigin()).thenReturn(start);
    when(trial.getDestination()).thenReturn(end);
    when(trial.getLength()).thenReturn(cost);
    cache.report(trial, modes, 10);
  }

  @AfterEach
  void shutdown() {
    Journey.remove();
  }

  @Test
  void retrievesPathByWorldUuidAfterWorldLoadOrderChanges() {
    assertTrue(cache.containsRecord(start, end, WALK));
    Journey.remove();
    Journey.create();
    int otherWorld = Journey.get().domainManager().domainIndex(UUID.randomUUID());
    int reloadedWorld = Journey.get().domainManager().domainIndex(world);
    assertEquals(start.domain(), otherWorld);
    Cell from = new Cell(start.blockX(), start.blockY(), start.blockZ(), reloadedWorld);
    Cell to = from.atOffset(1, 0, -1);
    assertFalse(cache.containsRecord(start, end, WALK));
    assertFalse(cache.containsRecord(from, end, WALK));
    assertFalse(cache.containsRecord(to, from, WALK));
    assertFalse(cache.containsRecord(from, to, Set.of(ModeType.FLY)));
    assertEquals(1, cache.getRecords(from, to).size());
    Path path = cache.getPath(from, to, WALK);
    assertNotNull(path);
    assertEquals(from, path.getOrigin());
    assertEquals(to, path.getDestination());
    assertEquals(from.distanceTo(to), path.getCost(), 1e-6);
    assertEquals(List.of(ModeType.NONE, ModeType.WALK), path.getSteps().stream().map(Step::mode).toList());
  }

  @Test
  void fasterFlightPreservesWalkForPlayersWithoutFlight() {
    Set<ModeType> flying = Set.of(ModeType.WALK, ModeType.FLY);
    savePath(ModeType.FLY, flying, 1);
    assertEquals(ModeType.WALK, cache.getPath(start, end, WALK).getSteps().getLast().mode());
    assertEquals(ModeType.FLY, cache.getPath(start, end, flying).getSteps().getLast().mode());
  }

  @Test
  void ignoresIncompletePath() throws Exception {
    try (var connection = connections.establishConnection();
         var statement = connection.createStatement()) {
      statement.executeUpdate("DELETE FROM journey_cached_path_cells WHERE path_index = 1");
    }
    assertNull(cache.getPath(start, end, WALK));
  }

  @Test
  void skipsUnknownMovementModes() throws Exception {
    try (var connection = connections.establishConnection();
         var statement = connection.createStatement()) {
      statement.executeUpdate("UPDATE journey_cached_path_modes SET mode_type = 999");
    }
    assertFalse(cache.containsRecord(start, end, WALK));
  }
}
