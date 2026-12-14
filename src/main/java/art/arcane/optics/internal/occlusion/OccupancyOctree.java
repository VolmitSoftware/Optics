package art.arcane.optics.internal.occlusion;

import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import art.arcane.optics.math.CellKeys;

public final class OccupancyOctree {
    static final int MIN_SKIP_LOG = 3;
    static final int MAX_SKIP_LOG = 6;
    private static final int LEVEL_COUNT = MAX_SKIP_LOG - MIN_SKIP_LOG + 1;

    private final LongOpenHashSet[] occupiedByLog;
    private long[] cellBits = new long[0];
    private int width;
    private int length;
    private boolean empty;
    private long signature;
    private final long[] leafKeys = new long[64];
    private final byte[] skipByLeaf = new byte[64];
    private int minX;
    private int minY;
    private int minZ;
    private int maxX;
    private int maxY;
    private int maxZ;
    private double centerX, centerY, centerZ;
    private double radiusX, radiusY, radiusZ;

    public OccupancyOctree() {
        occupiedByLog = new LongOpenHashSet[LEVEL_COUNT];
        occupiedByLog[0] = new LongOpenHashSet(256);
        occupiedByLog[1] = new LongOpenHashSet(64);
        occupiedByLog[2] = new LongOpenHashSet(16);
        occupiedByLog[3] = new LongOpenHashSet(8);
        empty = true;
    }

    public void rebuild(LongSet cells) {
        for (LongOpenHashSet occupied : occupiedByLog) {
            occupied.clear();
        }
        java.util.Arrays.fill(skipByLeaf, (byte) 0);
        empty = cells == null || cells.isEmpty();
        if (empty) {
            signature = 0L;
            return;
        }
        long sum = 0L;
        long mixed = 0L;
        minX = Integer.MAX_VALUE;
        minY = Integer.MAX_VALUE;
        minZ = Integer.MAX_VALUE;
        maxX = Integer.MIN_VALUE;
        maxY = Integer.MIN_VALUE;
        maxZ = Integer.MIN_VALUE;
        LongIterator iterator = cells.iterator();
        while (iterator.hasNext()) {
            long key = iterator.nextLong();
            long hash = mix(key);
            sum += hash;
            mixed ^= Long.rotateLeft(hash, 29) * 0x9E3779B97F4A7C15L;
            int x = CellKeys.unpackX(key);
            int y = CellKeys.unpackY(key);
            int z = CellKeys.unpackZ(key);
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
            occupiedByLog[0].add(cubeKey(x, y, z, MIN_SKIP_LOG));
        }
        centerX = (minX + maxX + 1.0D) * 0.5D;
        centerY = (minY + maxY + 1.0D) * 0.5D;
        centerZ = (minZ + maxZ + 1.0D) * 0.5D;
        radiusX = centerX - minX;
        radiusY = centerY - minY;
        radiusZ = centerZ - minZ;
        indexCells(cells);
        signature = mix(sum ^ Long.rotateLeft(mixed, 7) ^ cells.size());
        for (int level = 1; level < LEVEL_COUNT; level++) {
            LongIterator childIterator = occupiedByLog[level - 1].iterator();
            LongOpenHashSet parent = occupiedByLog[level];
            while (childIterator.hasNext()) {
                parent.add(parentKey(childIterator.nextLong()));
            }
        }
    }

    // Use one bit per voxel for compact projections. Sparse volumes retain the input set lookup.
    private void indexCells(LongSet cells) {
        width = maxX - minX + 1;
        length = maxZ - minZ + 1;
        long plane = (long) width * length;
        int height = maxY - minY + 1;
        // Compare before multiplying. Opposite world corners can span more than Long.MAX_VALUE cells.
        if (plane > Math.min(Integer.MAX_VALUE, cells.size() * 64L) / height) {
            width = 0;
            return;
        }
        long volume = plane * height;
        int words = (int) ((volume + 63) >>> 6);
        if (cellBits.length < words) {
            cellBits = new long[words];
        } else {
            java.util.Arrays.fill(cellBits, 0, words, 0L);
        }
        LongIterator iterator = cells.iterator();
        while (iterator.hasNext()) {
            long key = iterator.nextLong();
            int index = index(CellKeys.unpackX(key), CellKeys.unpackY(key), CellKeys.unpackZ(key));
            cellBits[index >>> 6] |= 1L << (index & 63);
        }
    }

    private int index(int x, int y, int z) {
        return ((y - minY) * length + z - minZ) * width + x - minX;
    }

    public boolean contains(int x, int y, int z, LongSet cells) {
        if (empty || x < minX || y < minY || z < minZ || x > maxX || y > maxY || z > maxZ) {
            return false;
        }
        if (width == 0) {
            return cells.contains(CellKeys.pack(x, y, z));
        }
        int index = index(x, y, z);
        return (cellBits[index >>> 6] & (1L << (index & 63))) != 0;
    }

    public long signature() {
        return signature;
    }

    private static long mix(long value) {
        long mixed = (value ^ (value >>> 33)) * 0xFF51AFD7ED558CCDL;
        mixed = (mixed ^ (mixed >>> 33)) * 0xC4CEB9FE1A85EC53L;
        return mixed ^ (mixed >>> 33);
    }

    public boolean isEmpty() {
        return empty;
    }

    public boolean intersectsRayBounds(int startX, int startY, int startZ, int targetX, int targetY, int targetZ) {
        return !empty
            && Math.min(startX, targetX) <= maxX && Math.max(startX, targetX) >= minX
            && Math.min(startY, targetY) <= maxY && Math.max(startY, targetY) >= minY
            && Math.min(startZ, targetZ) <= maxZ && Math.max(startZ, targetZ) >= minZ;
    }

    // A segment which misses the entire blocker box cannot be shadowed.
    // Project onto each axis perpendicular to both the sightline and a box
    // edge. Expand the box to retain grazing rays and traversal ties.
    public boolean mayBlockCenter(double eyeX, double eyeY, double eyeZ, int x, int y, int z) {
        if (empty) return false;
        double dx = x + 0.5D - eyeX;
        double dy = y + 0.5D - eyeY;
        double dz = z + 0.5D - eyeZ;
        double ax = Math.abs(dx);
        double ay = Math.abs(dy);
        double az = Math.abs(dz);
        double padding = 1.0E-6D + (ax + ay + az) * 1.0E-9D;
        double rx = radiusX + padding;
        double ry = radiusY + padding;
        double rz = radiusZ + padding;
        double cx = centerX - eyeX;
        double cy = centerY - eyeY;
        double cz = centerZ - eyeZ;
        return Math.abs(dy * cx - dx * cy) <= ay * rx + ax * ry
            && Math.abs(dz * cy - dy * cz) <= az * ry + ay * rz
            && Math.abs(dx * cz - dz * cx) <= ax * rz + az * rx;
    }

    public int largestEmptyLog(int x, int y, int z) {
        if (empty) {
            return MAX_SKIP_LOG;
        }
        // Adjacent steps and neighboring rays revisit the same 8³ leaves.
        // Check the full key to distinguish collisions in the 4 x 4 x 4 cache.
        int slot = ((x >> MIN_SKIP_LOG) & 3) | (((y >> MIN_SKIP_LOG) & 3) << 2)
            | (((z >> MIN_SKIP_LOG) & 3) << 4);
        long leaf = cubeKey(x, y, z, MIN_SKIP_LOG);
        int cached = skipByLeaf[slot];
        if (cached != 0 && leafKeys[slot] == leaf) return cached - 1;
        int skip = findEmptyLog(x, y, z, leaf);
        leafKeys[slot] = leaf;
        skipByLeaf[slot] = (byte) (skip + 1);
        return skip;
    }

    private int findEmptyLog(int x, int y, int z, long leaf) {
        if (occupiedByLog[0].contains(leaf)) return 0;
        for (int logSize = MAX_SKIP_LOG; logSize > MIN_SKIP_LOG; logSize--) {
            if (!occupiedByLog[logSize - MIN_SKIP_LOG].contains(cubeKey(x, y, z, logSize))) return logSize;
        }
        return MIN_SKIP_LOG;
    }

    public static double cubeExitT(int x,
                            int y,
                            int z,
                            int logSize,
                            double startX,
                            double startY,
                            double startZ,
                            double deltaX,
                            double deltaY,
                            double deltaZ,
                            int stepX,
                            int stepY,
                            int stepZ) {
        int mask = (1 << logSize) - 1;
        int minX = x & ~mask;
        int minY = y & ~mask;
        int minZ = z & ~mask;
        int size = 1 << logSize;
        double tX = planeT(minX, size, startX, deltaX, stepX);
        double tY = planeT(minY, size, startY, deltaY, stepY);
        double tZ = planeT(minZ, size, startZ, deltaZ, stepZ);
        return Math.min(tX, Math.min(tY, tZ));
    }

    static long cubeKey(int x, int y, int z, int logSize) {
        return CellKeys.pack(x >> logSize, y >> logSize, z >> logSize);
    }

    private static long parentKey(long childKey) {
        return CellKeys.pack(
            CellKeys.unpackX(childKey) >> 1,
            CellKeys.unpackY(childKey) >> 1,
            CellKeys.unpackZ(childKey) >> 1);
    }

    private static double planeT(int min, int size, double start, double delta, int step) {
        if (step == 0) {
            return Double.POSITIVE_INFINITY;
        }
        double plane = step > 0 ? min + size : min;
        return (plane - start) / delta;
    }
}
