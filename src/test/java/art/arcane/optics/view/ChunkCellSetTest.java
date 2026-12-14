package art.arcane.optics.view;

import art.arcane.optics.math.CellKeys;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ChunkCellSetTest {
    @Test
    void signedHeightsAndWorldCornersRoundTripWithoutAliasing() {
        for (int cx : new int[] {-2097152, -1, 0, 2097151}) {
            int cz = -1 - cx;
            var cells = new ChunkCellSet(CellKeys.chunkKey(cx, cz));
            var expected = new LongOpenHashSet();
            for (int y = -2048; y <= 2047; y++) {
                int x = (cx << 4) + (y & 15);
                int z = (cz << 4) + ((y >> 4) & 15);
                long key = CellKeys.pack(x, y, z);
                assertTrue(expected.add(key));
                assertTrue(cells.add(key));
                assertFalse(cells.add(key));
            }
            assertCells(expected, cells);
            for (long key : expected) {
                assertTrue(cells.remove(key));
                assertFalse(cells.remove(key));
            }
            assertTrue(cells.isEmpty());
        }
    }

    @Test
    void movingProjectionMatchesReferenceThroughSectionRemovalAndRefill() {
        var cells = new ChunkCellSet(CellKeys.chunkKey(-1, 1));
        var expected = new LongOpenHashSet();
        var random = new Random(345616L);
        for (int pass = 0; pass < 12; pass++) {
            for (int i = 0; i < 8192; i++) {
                long key = CellKeys.pack(random.nextInt(-16, 0), random.nextInt(-16, 16), random.nextInt(16, 32));
                if (random.nextBoolean()) assertEquals(expected.add(key), cells.add(key));
                else assertEquals(expected.remove(key), cells.remove(key));
            }
            assertCells(expected, cells);
            if (pass % 3 == 2) {
                for (long key : expected) cells.remove(key);
                expected.clear();
                assertCells(expected, cells);
            }
        }
    }

    @Test
    void otherChunksCannotOverwriteTheSameLocalIndex() {
        var cells = new ChunkCellSet(CellKeys.chunkKey(0, 0));
        cells.add(0L);
        assertThrows(IllegalArgumentException.class, () -> cells.add(CellKeys.pack(16, 0, 0)));
        assertThrows(IllegalArgumentException.class, () -> cells.remove(CellKeys.pack(0, 0, -16)));
        assertCells(LongOpenHashSet.of(0L), cells);
    }

    private static void assertCells(LongOpenHashSet expected, ChunkCellSet cells) {
        var actual = new LongOpenHashSet();
        cells.forEach(key -> assertTrue(actual.add(key)));
        assertEquals(expected, actual);
        assertEquals(expected.isEmpty(), cells.isEmpty());
    }
}
