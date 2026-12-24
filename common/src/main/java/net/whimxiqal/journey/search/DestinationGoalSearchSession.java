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

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.Set;
import net.whimxiqal.journey.Cell;
import net.whimxiqal.journey.Journey;
import net.whimxiqal.journey.JourneyAgent;
import net.whimxiqal.journey.JourneyPlayer;
import net.whimxiqal.journey.Tunnel;
import net.whimxiqal.journey.data.Waypoint;
import net.whimxiqal.journey.navigation.Itinerary;
import net.whimxiqal.journey.navigation.Step;
import net.whimxiqal.journey.search.flag.Flags;
import org.jetbrains.annotations.Nullable;

public class DestinationGoalSearchSession extends GraphGoalSearchSession<DestinationSearchGraph> {

  protected final Cell destination;
  private final boolean persistentDestination;
  private String publicWaypointId;
  private RegionGoal regionGoal;
  private Path routeField;
  private WalkField field;

  public DestinationGoalSearchSession(UUID callerId, Caller callerType, JourneyAgent agent,
                                      Cell origin, Cell destination,
                                      boolean persistentOrigin, boolean persistentDestination) {
    super(callerId, callerType, agent, origin, destination.domain(), persistentOrigin);
    this.destination = destination;
    this.persistentDestination = persistentDestination;
  }

  public DestinationGoalSearchSession(JourneyPlayer player, Cell origin, Cell destination, boolean persistentOrigin, boolean persistentDestination) {
    // QRF-Agent currently calls this signature with just the public marker's Cell.
    this(player, origin, destination, persistentOrigin, persistentDestination,
        !persistentOrigin && persistentDestination
            ? uniqueMarkerId(destination, Journey.get().cachedDataProvider().publicWaypointCache().getAll()) : null);
  }

  /** Pass null for personal waypoints, raw coordinates and non-server scopes. */
  public DestinationGoalSearchSession(JourneyPlayer player, Cell origin, Cell destination,
                                      boolean persistentOrigin, boolean persistentDestination,
                                      @Nullable String publicWaypointId) {
    this(player.uuid(), Caller.PLAYER, player, origin, destination, persistentOrigin, persistentDestination);
    this.publicWaypointId = publicWaypointId;
  }

  static @Nullable String uniqueMarkerId(Cell marker, List<Waypoint> waypoints) {
    String id = null;
    for (Waypoint waypoint : waypoints) {
      if (marker.equals(waypoint.location())) {
        if (id != null) {
          return null; // Co-located markers have different objectives. Keep point guidance.
        }
        id = waypoint.nameId();
      }
    }
    return id;
  }

  public @Nullable String publicWaypointId() {
    return publicWaypointId;
  }

  public void setRegionGoal(RegionGoal goal) {
    if (goal.domain() != destination.domain()) {
      throw new IllegalArgumentException("Region must be in the waypoint world");
    }
    regionGoal = goal;
  }

  public @Nullable RegionGoal regionGoal() {
    return regionGoal;
  }

  public void setRouteField(Path file) {
    routeField = file;
  }

  @Override
  protected boolean tryDirectRoute() {
    if (regionGoal != null && regionGoal.contains(origin)) {
      finishDirect(new Itinerary(origin, List.of(new Step(origin, 0, ModeType.NONE)), 0));
      return true;
    }
    if (routeField == null || publicWaypointId == null || flags.getValueFor(Flags.ANIMATE) > 0) {
      return false;
    }
    // Asynchronous. Cross-world trips can still use this field after the last portal.
    field = WalkField.load(routeField, Journey.get().domainManager().domainId(destination.domain()), publicWaypointId);
    if (field == null || origin.domain() != destination.domain() || field.next(origin) == null) {
      return false;
    }

    // A player standing on the field needs no portal graph. If a step is blocked,
    // restore all alternatives, including routes through other worlds.
    var direct = new DestinationPathTrial(this, origin, destination, modes(), regionGoal, field);
    direct.requireField();
    direct.future().thenAccept(result -> {
      if (result.path() != null) {
        finishDirect(new Itinerary(origin, result.path().getSteps(), result.path().getCost()));
      } else if (result.state() == ResultState.STOPPED_FAILED) {
        field = null;
        Journey.get().proxy().schedulingManager().schedule(this::runGraphSearch, true);
      } else {
        state.compareAndSet(ResultState.RUNNING, result.state());
        evaluateState();
        complete(null);
      }
    });
    Journey.get().workManager().schedule(direct);
    return true;
  }

  private void finishDirect(Itinerary itinerary) {
    if (state.compareAndSet(ResultState.RUNNING, ResultState.STOPPED_SUCCESSFUL)) {
      complete(itinerary);
    } else {
      evaluateState();
      complete(null);
    }
  }

  @Override
  DestinationSearchGraph createSearchGraph() {
    return new DestinationSearchGraph(this, origin, destination, regionGoal, field);
  }

  @Override
  public void initialize() {
    super.initialize();
    Journey.get().proxy().platform().prepareDestinationSearchSession(this, agent, flags, destination);
  }

  @Override
  protected void registerAdditionalSearchDomains(Set<Integer> domains) {
    super.registerAdditionalSearchDomains(domains);
    domains.add(destination.domain());
  }

  @Override
  protected void initSearchExtra() {
    if (origin.domain() == destination.domain()) {
      stateInfo.searchGraph.addPathTrialOriginToDestination(modes(), persistentOrigin && persistentDestination);
    }

    List<Tunnel> arrivalTunnels = stateInfo.tunnelsByDestinationDomain.get(destination.domain());
    if (arrivalTunnels != null) {
      for (Tunnel arrivalTunnel : arrivalTunnels) {
        stateInfo.searchGraph.addPathTrialTunnelToDestination(arrivalTunnel, modes(), persistentDestination);
      }
    }
  }

  @Override
  public String toString() {
    return "[Destination Graph Goal Search] {session: " + uuid
        + ", origin: " + origin
        + ", destination: " + destination
        + ", caller: (" + callerType + ") " + callerId
        + ", state: " + state.get()
        + '}';
  }
}
