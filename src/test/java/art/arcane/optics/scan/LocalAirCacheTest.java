package art.arcane.optics.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;

import art.arcane.optics.math.CellKeys;
import java.util.HashMap;
import java.util.Random;
import org.junit.jupiter.api.Test;

final class LocalAirCacheTest {
    @Test
    void everySlotCanBeOverwrittenAndClearedIncludingTheSignBit() {
        var cache = new LocalAirCache();
        for (int origin : new int[] {0, -4, 12, -16}) {
            for (int i = 0; i < 32; i++) {
                int x = origin + (i & 3);
                int y = origin + (i >> 4);
                int z = origin + ((i >> 2) & 3);
                assertEquals(0, cache.get(x, y, z));
                cache.put(x, y, z, true);
                assertEquals(1, cache.get(x, y, z));
                cache.put(x, y, z, false);
                assertEquals(2, cache.get(x, y, z));
            }
            assertEquals(32, cache.size());
            for (int i = 0; i < 32; i++) {
                assertEquals(2, cache.get(origin + (i & 3), origin + (i >> 4), origin + ((i >> 2) & 3)));
            }
            cache.clear();
            assertEquals(0, cache.size());
            assertEquals(0, cache.get(origin + 3, origin + 1, origin + 3));
        }
    }

    @Test
    void scatteredAndDenseUpdatesMatchAnUnpackedMapAcrossWorldCorners() {
        var cache = new LocalAirCache();
        var expected = new HashMap<Long, Integer>();
        var random = new Random(763);
        for (int i = 0; i < 100_000; i++) {
            int x = random.nextBoolean() ? 29_999_999 - random.nextInt(32) : -30_000_000 + random.nextInt(32);
            int y = random.nextBoolean() ? -2048 + random.nextInt(16) : 2047 - random.nextInt(16);
            int z = random.nextInt(64) - 32;
            long key = CellKeys.pack(x, y, z);
            assertEquals(expected.getOrDefault(key, 0).intValue(), cache.get(x, y, z));
            boolean air = random.nextBoolean();
            expected.put(key, air ? 1 : 2);
            cache.put(x, y, z, air);
        }
        assertEquals(expected.size(), cache.size());
        expected.forEach((key, value) -> assertEquals(value.intValue(),
            cache.get(CellKeys.unpackX(key), CellKeys.unpackY(key), CellKeys.unpackZ(key))));
    }
}
