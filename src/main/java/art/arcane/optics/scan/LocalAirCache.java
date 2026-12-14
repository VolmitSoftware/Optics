package art.arcane.optics.scan;

import art.arcane.optics.math.CellKeys;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;

/** A 4 x 2 x 4 group fits in a word, with two bits for unknown, air or occupied. */
final class LocalAirCache {
    private final Long2LongOpenHashMap groups = new Long2LongOpenHashMap(32);
    private long lastGroup;
    private long lastWord;
    private int size;

    private long read(long key) {
        if (key != lastGroup) {
            lastGroup = key;
            lastWord = groups.get(key);
        }
        return lastWord;
    }

    int get(int x, int y, int z) {
        long word = read(CellKeys.pack(x >> 2, y >> 1, z >> 2));
        return (int) (word >>> shift(x, y, z)) & 3;
    }

    void put(int x, int y, int z, boolean air) {
        long key = CellKeys.pack(x >> 2, y >> 1, z >> 2);
        int shift = shift(x, y, z);
        long word = read(key);
        long mask = 3L << shift;
        if ((word & mask) == 0) size++;
        lastWord = (word & ~mask) | ((air ? 1L : 2L) << shift);
        groups.put(key, lastWord);
    }

    private static int shift(int x, int y, int z) {
        return ((y & 1) << 5) | ((z & 3) << 3) | ((x & 3) << 1);
    }

    int size() {
        return size;
    }

    void clear() {
        groups.clear();
        lastWord = 0;
        size = 0;
    }
}
