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

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import net.whimxiqal.journey.Cell;
import net.whimxiqal.journey.Journey;
import net.whimxiqal.journey.JourneyAgent;
import net.whimxiqal.journey.chunk.BlockProvider;

/** Movement events and the fallback poll both run on the server thread. */
public class LocationManager {
  private final Map<UUID, Cell> locations = new HashMap<>();
  private final Map<UUID, AtSurfaceInfo> atSurface = new HashMap<>();
  private UUID locationUpdateTaskId;

  /**
   * Attempt to update the cache with given player's location. The update will not go through
   * if the player's location has not changed since the last update.
   *
   * @param playerUuid the player's uuid
   * @param location   the player's location
   * @return true if the update succeeded, false if no change
   */
  public boolean tryUpdateLocation(UUID playerUuid, Cell location) {
    if (location.equals(locations.get(playerUuid))) {
      return false;
    }

    locations.put(playerUuid, location);
    // Defer the column scan until a caller actually requests surface status.
    atSurface.remove(playerUuid);
    return true;
  }

  /**
   * Attempt to update the cache with whether the given player is at the surface of the world.
   *
   * @param playerUuid the player's uuid
   * @param location   the location
   * @return true if the player is at surface
   * @throws ExecutionException   see {@link BlockProvider#isAtSurface}
   * @throws InterruptedException see {@link BlockProvider#isAtSurface}
   */
  public boolean getAndTryUpdateIsAtSurface(UUID playerUuid, Cell location) throws ExecutionException, InterruptedException {
    AtSurfaceInfo atSurfaceInfo = atSurface.get(playerUuid);
    if (atSurfaceInfo == null || !location.equals(atSurfaceInfo.location)) {
      boolean ret = BlockProvider.isAtSurface(Journey.get().proxy().platform(), location);
      atSurface.put(playerUuid, new AtSurfaceInfo(location, ret));
      return ret;
    }
    return atSurfaceInfo.atSurface;
  }

  public void handlePlayerMoveEvent(UUID playerUuid, Cell location) {
    // Deduplicate rotations and sub-block movement per player, never across players.
    if (tryUpdateLocation(playerUuid, location)) {
      Journey.get().navigatorManager().updateLocation(playerUuid, location);
    }
  }

  private record AtSurfaceInfo(Cell location, boolean atSurface) {}

  public void initialize() {
    // A missed movement or teleport must reach the navigator even if the player stands still.
    locationUpdateTaskId = Journey.get().proxy().schedulingManager().scheduleRepeat(() -> {
      for (UUID player : Journey.get().navigatorManager().navigatingAgents()) {
        Journey.get().proxy().platform().onlinePlayer(player)
            .flatMap(JourneyAgent::location)
            .ifPresent(location -> handlePlayerMoveEvent(player, location));
      }
    }, false, 5);
  }

  public void shutdown() {
    Journey.logger().debug("[Location Manager] Shutting down...");
    if (locationUpdateTaskId != null) {
      Journey.get().proxy().schedulingManager().cancelTask(locationUpdateTaskId);
      locationUpdateTaskId = null;
    }
  }

}
