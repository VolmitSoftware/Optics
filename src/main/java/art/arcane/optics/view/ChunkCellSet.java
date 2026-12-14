package art.arcane.optics.view;

import art.arcane.optics.math.CellKeys;
import java.util.BitSet;
import java.util.function.LongConsumer;

/** Packed block positions in a single chunk, with one bit per cell in occupied sections. */
public final class ChunkCellSet {
    private final int baseX;
    private final int baseZ;
    // CellKeys stores a signed 12-bit height, including 4 bits within the section.
    private final BitSet[] sections = new BitSet[256];
    private int size;

    public ChunkCellSet(long chunkKey) {
        baseX = CellKeys.chunkX(chunkKey) << 4;
        baseZ = CellKeys.chunkZ(chunkKey) << 4;
    }

    public boolean add(long key) {
        int cell = localIndex(key);
        int level = cell >>> 12;
        BitSet section = sections[level];
        if (section == null) sections[level] = section = new BitSet(4096);
        int bit = cell & 4095;
        if (section.get(bit)) return false;
        section.set(bit);
        size++;
        return true;
    }

    public boolean remove(long key) {
        int cell = localIndex(key);
        int level = cell >>> 12;
        BitSet section = sections[level];
        int bit = cell & 4095;
        if (section == null || !section.get(bit)) return false;
        section.clear(bit);
        if (section.isEmpty()) sections[level] = null;
        size--;
        return true;
    }

    public boolean isEmpty() {
        return size == 0;
    }

    public void forEach(LongConsumer action) {
        for (int level = 0; level < sections.length; level++) {
            BitSet section = sections[level];
            if (section == null) continue;
            for (int bit = section.nextSetBit(0); bit >= 0; bit = section.nextSetBit(bit + 1)) {
                int y = (level << 4) | (bit >>> 8);
                action.accept(CellKeys.pack(baseX + (bit & 15), y, baseZ + ((bit >>> 4) & 15)));
            }
        }
    }

    private int localIndex(long key) {
        int x = CellKeys.unpackX(key) - baseX;
        int z = CellKeys.unpackZ(key) - baseZ;
        if (((x | z) & ~15) != 0) throw new IllegalArgumentException("Cell outside chunk");
        return ((CellKeys.unpackY(key) & 4095) << 8) | (z << 4) | x;
    }
}
