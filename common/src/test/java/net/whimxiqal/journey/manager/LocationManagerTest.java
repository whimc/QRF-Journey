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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.whimxiqal.journey.Cell;
import net.whimxiqal.journey.InternalJourneyPlayer;
import net.whimxiqal.journey.Journey;
import net.whimxiqal.journey.Proxy;
import net.whimxiqal.journey.navigation.NavigationManager;
import net.whimxiqal.journey.navigation.PlatformProxy;
import net.whimxiqal.journey.proxy.UnavailableJourneyBlock;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class LocationManagerTest {
  private final LocationManager manager = new LocationManager();
  private final NavigationManager navigation = mock(NavigationManager.class);
  private final Journey journey = mock(Journey.class);
  private final UUID first = UUID.randomUUID();
  private final Cell entry = new Cell(10, 75, 30, 1);

  @Test
  void simultaneousPlayersAndRotationsAreDeduplicatedByPlayerAndCell() {
    try (var instance = mockStatic(Journey.class)) {
      instance.when(Journey::get).thenReturn(journey);
      when(journey.navigatorManager()).thenReturn(navigation);
      UUID second = UUID.randomUUID();
      Cell next = entry.atOffset(1, 0, 0);
      manager.handlePlayerMoveEvent(first, entry);
      manager.handlePlayerMoveEvent(first, entry);
      manager.handlePlayerMoveEvent(second, entry);
      manager.handlePlayerMoveEvent(first, next);
      manager.handlePlayerMoveEvent(second, entry);
      verify(navigation).updateLocation(first, entry);
      verify(navigation).updateLocation(second, entry);
      verify(navigation).updateLocation(first, next);
      verifyNoMoreInteractions(navigation);
      verify(journey, never()).proxy(); // no terrain reads on movement
    }
  }

  @Test
  void synchronousPollForwardsAMissedLandingExactlyOnce() {
    try (var instance = mockStatic(Journey.class)) {
      instance.when(Journey::get).thenReturn(journey);
      when(journey.navigatorManager()).thenReturn(navigation);
      Proxy proxy = mock(Proxy.class);
      PlatformProxy platform = mock(PlatformProxy.class);
      SchedulingManager scheduler = mock(SchedulingManager.class);
      InternalJourneyPlayer player = mock(InternalJourneyPlayer.class);
      when(journey.proxy()).thenReturn(proxy);
      when(proxy.schedulingManager()).thenReturn(scheduler);
      when(proxy.platform()).thenReturn(platform);
      when(navigation.navigatingAgents()).thenReturn(List.of(first));
      when(platform.onlinePlayer(first)).thenReturn(Optional.of(player));
      Cell landing = new Cell(10, 75, 30, 2);
      when(player.location()).thenReturn(Optional.of(landing));
      manager.initialize();
      var task = ArgumentCaptor.forClass(Runnable.class);
      verify(scheduler).scheduleRepeat(task.capture(), eq(false), eq(5));

      manager.handlePlayerMoveEvent(first, entry);
      task.getValue().run(); // teleported without a movement event
      task.getValue().run(); // still at the landing
      manager.handlePlayerMoveEvent(first, landing);
      verify(navigation).updateLocation(first, entry);
      verify(navigation).updateLocation(first, landing);
      verify(platform, never()).toBlock(any());
    }
  }

  @Test
  void surfaceStatusIsComputedOnDemandAndInvalidatedOnlyByMovement() throws Exception {
    try (var instance = mockStatic(Journey.class)) {
      instance.when(Journey::get).thenReturn(journey);
      when(journey.navigatorManager()).thenReturn(navigation);
      Proxy proxy = mock(Proxy.class);
      PlatformProxy platform = mock(PlatformProxy.class);
      when(journey.proxy()).thenReturn(proxy);
      when(proxy.platform()).thenReturn(platform);
      when(platform.toBlock(any())).thenAnswer(call -> new UnavailableJourneyBlock(call.getArgument(0)));
      manager.handlePlayerMoveEvent(first, entry);
      assertFalse(manager.getAndTryUpdateIsAtSurface(first, entry));
      manager.handlePlayerMoveEvent(first, entry);
      assertFalse(manager.getAndTryUpdateIsAtSurface(first, entry));
      Cell next = entry.atOffset(1, 0, 0);
      manager.handlePlayerMoveEvent(first, next);
      assertFalse(manager.getAndTryUpdateIsAtSurface(first, next));
      verify(platform).toBlock(entry.atOffset(0, 1, 0));
      verify(platform).toBlock(next.atOffset(0, 1, 0));
      verifyNoMoreInteractions(platform);
    }
  }
}
