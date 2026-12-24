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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Map;
import net.whimxiqal.journey.Cell;
import net.whimxiqal.journey.Journey;
import net.whimxiqal.journey.Proxy;
import net.whimxiqal.journey.Tunnel;
import net.whimxiqal.journey.data.DataManager;
import net.whimxiqal.journey.data.TunnelDataManager;
import net.whimxiqal.journey.data.TunnelType;
import net.whimxiqal.journey.navigation.PlatformProxy;
import net.whimxiqal.journey.util.CommonLogger;
import org.junit.jupiter.api.Test;

class NetherManagerTest {
  @Test
  void assemblingPersistedTunnelsSkipsUnloadedWorldsWithoutScanningPortalBlocks() throws Exception {
    try (var instance = mockStatic(Journey.class)) {
      Journey journey = mock(Journey.class);
      instance.when(Journey::get).thenReturn(journey);
      instance.when(Journey::logger).thenReturn(mock(CommonLogger.class));
      Proxy proxy = mock(Proxy.class);
      PlatformProxy platform = mock(PlatformProxy.class);
      DataManager data = mock(DataManager.class);
      TunnelDataManager storage = mock(TunnelDataManager.class);
      when(journey.proxy()).thenReturn(proxy);
      when(proxy.platform()).thenReturn(platform);
      when(proxy.dataManager()).thenReturn(data);
      when(data.netherPortalManager()).thenReturn(storage);
      Cell origin = new Cell(0, 70, 1, 0);
      Cell landing = new Cell(10, 72, 2, 1);
      Cell unloaded = new Cell(-50, 299, 40, 2);
      when(storage.getAllTunnels(TunnelType.NETHER)).thenReturn(List.of(
          Tunnel.builder(origin, landing).build(), Tunnel.builder(landing, unloaded).build()));
      when(platform.domainResourceKeys()).thenReturn(Map.of("test", Map.of("warm", 0, "frozen", 1)));
      var nether = new NetherManager();
      nether.reloadFromDatabase();
      var links = nether.makeTunnels();
      assertEquals(1, links.size());
      assertEquals(landing, links.iterator().next().destination());
      verify(platform, never()).toBlock(any());
    }
  }
}
