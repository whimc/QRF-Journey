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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.whimxiqal.journey.Cell;
import net.whimxiqal.journey.Journey;
import net.whimxiqal.journey.data.PublicWaypointManager;
import net.whimxiqal.journey.data.Waypoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SqlPublicWaypointManagerTest {
  private final SqlConnectionController connections = mock(SqlConnectionController.class);
  private final PublicWaypointManager waypoints = new SqlPublicWaypointManager(connections);
  private Waypoint coast;

  @BeforeEach
  void createWaypoints(@TempDir Path directory) throws Exception {
    Journey.create();
    String url = "jdbc:sqlite:" + directory.resolve("waypoints.db");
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
    int domain = Journey.get().domainManager().domainIndex(UUID.randomUUID());
    coast = new Waypoint("poi-coast_south", "Stripped Southern Coast", new Cell(-5, 71, 280, domain), false);
    waypoints.add(coast.location(), coast.nameId(), coast.name());
  }

  @AfterEach
  void shutdown() {
    Journey.remove();
  }

  @Test
  void exactIdDisplayAliasAndNormalizedMatchesReturnTheStoredIdentity() {
    for (String query : List.of("POI-COAST_SOUTH", "stripped southern COAST", "Stripped-Southern_Coast!",
        "poi coast south", "coast_south")) {
      assertEquals(coast, waypoints.resolveWaypoint(query), query);
      assertEquals(coast.location(), waypoints.getWaypoint(query), query);
    }
    assertNull(waypoints.resolveWaypoint("unmapped"));
    assertNull(waypoints.getWaypoint("unmapped"));
  }

  @Test
  void distinctObjectivesAtTheSamePositionKeepTheirOwnIds() {
    Waypoint second = new Waypoint("npc-guide_south", "Southern Guide", coast.location(), false);
    waypoints.add(second.location(), second.nameId(), second.name());
    assertEquals(Set.of(coast, second), Set.copyOf(waypoints.getAll()));
    assertEquals(coast, waypoints.resolveWaypoint(coast.nameId()));
    assertEquals(second, waypoints.resolveWaypoint(second.name()));
    assertNull(waypoints.resolveWaypoint("south"), "Ambiguous suffixes cannot identify a goal");
  }

  @Test
  void publicLookupExcludesEvenSharedPersonalWaypoints() {
    var personal = new SqlPersonalWaypointManager(connections);
    UUID owner = UUID.randomUUID();
    Cell other = coast.location().atOffset(20, 1, 3);
    personal.add(owner, other, coast.nameId(), coast.name());
    personal.add(owner, other, "poi-cabin", "My Lookout");
    personal.setPublic(owner, "poi-cabin", true);

    assertEquals(List.of(coast), waypoints.getAll());
    assertEquals(coast, waypoints.resolveWaypoint(coast.nameId()));
    assertEquals(coast, waypoints.resolveWaypoint(coast.name()));
    assertEquals(coast, waypoints.resolveWaypoint("coast_south"));
    assertNull(waypoints.resolveWaypoint("poi-cabin"));
    assertNull(waypoints.resolveWaypoint("My Lookout"));
    assertNull(waypoints.resolveWaypoint("cabin"));
    assertEquals(other, personal.getWaypoint(owner, coast.nameId()));
    assertEquals(List.of(new Waypoint("poi-cabin", "My Lookout", other, true)), personal.getAll(owner, true));
  }
}
