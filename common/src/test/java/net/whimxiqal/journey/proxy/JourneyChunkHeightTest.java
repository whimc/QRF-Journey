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

package net.whimxiqal.journey.proxy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.whimxiqal.journey.Cell;
import net.whimxiqal.journey.chunk.BlockProvider;
import net.whimxiqal.journey.chunk.ChunkId;
import net.whimxiqal.journey.search.flag.FlagSet;
import org.junit.jupiter.api.Test;

class JourneyChunkHeightTest {

  private final FlagSet flags = new FlagSet();

  @Test
  void usesEachWorldsBoundsAndPreservesMissingChunksAsBarriers() {
    JourneyChunk tall = new UnavailableJourneyChunk(new ChunkId(1, 0, 0), -64, 320);
    JourneyChunk shortWorld = new UnavailableJourneyChunk(new ChunkId(2, 0, 0), 0, 128);

    assertTrue(tall.block(0, -65, 0, flags).isAir());
    assertFalse(tall.block(0, -64, 0, flags).isAir());
    assertFalse(tall.block(0, 299, 0, flags).isPassable());
    assertFalse(tall.block(0, 319, 0, flags).isAir());
    assertTrue(tall.block(0, 320, 0, flags).isAir());
    assertTrue(shortWorld.block(0, -1, 0, flags).isAir());
    assertFalse(shortWorld.block(0, 0, 0, flags).isAir());
    assertFalse(shortWorld.block(0, 127, 0, flags).isAir());
    assertTrue(shortWorld.block(0, 128, 0, flags).isAir());
  }

  @Test
  void surfaceCheckSeesCeilingAboveLegacyLimitAndStopsReadingAtWorldTop() throws Exception {
    JourneyChunk chunk = new JourneyChunk(new ChunkId(1, 0, 0), -64, 320) {
      @Override
      public JourneyBlock realBlock(int x, int y, int z, FlagSet flagSet) {
        assertTrue(y >= -64 && y < 320, "Requested a block outside the snapshot");
        Cell cell = toCell(x, y, z);
        return y == 304 ? new UnavailableJourneyBlock(cell) : new AirJourneyBlock(cell);
      }
    };
    BlockProvider blocks = cell -> chunk.block(0, cell.blockY(), 0, flags);

    assertFalse(BlockProvider.isAtSurface(blocks, new Cell(0, 299, 0, 1)));
    assertTrue(BlockProvider.isAtSurface(blocks, new Cell(0, 305, 0, 1)));
  }
}
