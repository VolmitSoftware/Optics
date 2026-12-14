package art.arcane.optics.internal.occlusion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import org.junit.jupiter.api.Test;
import art.arcane.optics.math.CellKeys;

final class OccupancyOctreeTest {
    @Test
    void collidingLeafLookupsDoNotHideBlockersAfterMovingAcrossTheOrigin() {
        var tree = new OccupancyOctree();
        for (int x : new int[] {0, -32, 32, 0}) {
            tree.rebuild(LongOpenHashSet.of(CellKeys.pack(x, -1, 0)));
            for (int step = 0; step < 8; step++) {
                assertEquals(0, tree.largestEmptyLog(x + step, -8, 7));
                assertEquals(OccupancyOctree.MAX_SKIP_LOG, tree.largestEmptyLog(x + 64 + step, -8, 7));
                assertEquals(0, tree.largestEmptyLog(x + step, -1, 0));
                assertEquals(OccupancyOctree.MAX_SKIP_LOG, tree.largestEmptyLog(x, -1, -64));
            }
        }
        tree.rebuild(null);
        assertEquals(OccupancyOctree.MAX_SKIP_LOG, tree.largestEmptyLog(0, -1, 0));
    }

    @Test
    void membershipAndSkipsMatchTheInputThroughDenseSparseAndEmptyRebuilds() {
        OccupancyOctree tree = new OccupancyOctree();
        var random = new java.util.Random(2387);
        var cells = new LongOpenHashSet();
        for (int pass = 0; pass < 12; pass++) {
            cells.clear();
            int radius = pass % 2 == 0 ? 7 : 64;
            int base = (pass % 3 - 1) * 29_999_900;
            for (int i = 0; i < 650; i++) {
                cells.add(CellKeys.pack(base + random.nextInt(-radius, radius), random.nextInt(-radius, radius),
                    -base + random.nextInt(-radius, radius)));
            }
            tree.rebuild(cells);
            for (int i = 0; i < 250; i++) {
                int x = base + random.nextInt(-radius - 2, radius + 2);
                int y = random.nextInt(-radius - 2, radius + 2);
                int z = -base + random.nextInt(-radius - 2, radius + 2);
                assertEquals(cells.contains(CellKeys.pack(x, y, z)), tree.contains(x, y, z, cells));
                int expected = OccupancyOctree.MAX_SKIP_LOG;
                for (var it = cells.iterator(); it.hasNext();) {
                    long key = it.nextLong();
                    for (int level = expected; level >= OccupancyOctree.MIN_SKIP_LOG; level--) {
                        if (OccupancyOctree.cubeKey(x, y, z, level) != OccupancyOctree.cubeKey(
                            CellKeys.unpackX(key), CellKeys.unpackY(key), CellKeys.unpackZ(key), level)) break;
                        expected = level == OccupancyOctree.MIN_SKIP_LOG ? 0 : level - 1;
                    }
                }
                assertEquals(expected, tree.largestEmptyLog(x, y, z));
            }
        }
        cells.clear();
        cells.add(CellKeys.pack(-33_554_432, -2048, -33_554_432));
        cells.add(CellKeys.pack(33_554_431, 2047, 33_554_431));
        tree.rebuild(cells);
        assertTrue(tree.contains(-33_554_432, -2048, -33_554_432, cells));
        assertTrue(tree.contains(33_554_431, 2047, 33_554_431, cells));
        assertFalse(tree.contains(0, 0, 0, cells));
        tree.rebuild(null);
        assertFalse(tree.contains(-33_554_432, -2048, -33_554_432, cells));
    }

    @Test
    void shadowBoundsKeepRaysTouchingAnyCornerEvenNearWorldBorders() {
        var tree = new OccupancyOctree();
        var cells = new LongOpenHashSet();
        var random = new java.util.Random(40298);
        for (int x : new int[] {-29_999_900, 0, 29_999_900}) {
            for (int y : new int[] {-2048, 0, 2047}) {
                cells.clear();
                cells.add(CellKeys.pack(x, y, -x));
                tree.rebuild(cells);
                assertFalse(tree.mayBlockCenter(x + 2, y + 2, -x + 2, x + 2, y + 2, -x + 10));
                assertTrue(tree.mayBlockCenter(x + 0.5, y + 0.5, -x + 0.5, x, y, -x));
                for (int i = 0; i < 4096; i++) {
                    int tx = x + random.nextInt(-64, 65);
                    int ty = Math.max(-2048, Math.min(2047, y + random.nextInt(-64, 65)));
                    int tz = -x + random.nextInt(-64, 65);
                    double scale = random.nextDouble(0, 20);
                    double cx = x + (i & 1);
                    double cy = y + ((i >> 1) & 1);
                    double cz = -x + ((i >> 2) & 1);
                    assertTrue(tree.mayBlockCenter(cx + (cx - tx - 0.5) * scale,
                        cy + (cy - ty - 0.5) * scale, cz + (cz - tz - 0.5) * scale, tx, ty, tz));
                }
            }
        }
        tree.rebuild(null);
        assertFalse(tree.mayBlockCenter(0.5, 0.5, 0.5, 0, 0, 0));
    }

    @Test
    void emptyVolumeReportsTheLargestSkip() {
        OccupancyOctree octree = new OccupancyOctree();
        octree.rebuild(new LongOpenHashSet());

        assertTrue(octree.isEmpty());
        assertEquals(OccupancyOctree.MAX_SKIP_LOG, octree.largestEmptyLog(0, 0, 0));
        assertEquals(OccupancyOctree.MAX_SKIP_LOG, octree.largestEmptyLog(40, -3, 12));
    }

    @Test
    void occupiedCellCannotSkipItsEightCube() {
        OccupancyOctree octree = new OccupancyOctree();
        LongOpenHashSet cells = new LongOpenHashSet();
        cells.add(CellKeys.pack(0, 0, 0));
        octree.rebuild(cells);

        assertEquals(0, octree.largestEmptyLog(0, 0, 0));
        assertEquals(0, octree.largestEmptyLog(7, 0, 0));
        assertEquals(OccupancyOctree.MIN_SKIP_LOG, octree.largestEmptyLog(8, 0, 0));
        assertEquals(4, octree.largestEmptyLog(16, 0, 0));
        assertEquals(5, octree.largestEmptyLog(32, 0, 0));
        assertEquals(OccupancyOctree.MAX_SKIP_LOG, octree.largestEmptyLog(64, 0, 0));
    }

    @Test
    void cubeExitIsTheFirstFarFaceAlongTheRay() {
        double t = OccupancyOctree.cubeExitT(
            1, 1, 1, 3, 0.5D, 1.5D, 1.5D, 1.0D, 0.0D, 0.0D, 1, 0, 0);
        assertEquals(7.5D, t, 1.0E-9D);
    }

    @Test
    void rayBoundsIncludeBothEndpointsAndResetAfterGeometryChanges() {
        OccupancyOctree octree = new OccupancyOctree();
        LongOpenHashSet cells = new LongOpenHashSet();
        cells.add(CellKeys.pack(-3, 20, 7));
        octree.rebuild(cells);

        assertTrue(octree.intersectsRayBounds(-3, 20, 7, 4, 5, 6));
        assertTrue(octree.intersectsRayBounds(4, 5, 6, -3, 20, 7));
        assertFalse(octree.intersectsRayBounds(-2, 20, 7, 4, 5, 6));
        assertFalse(octree.intersectsRayBounds(-3, 19, 7, 4, 5, 6));
        assertFalse(octree.intersectsRayBounds(-3, 20, 6, 4, 5, 6));
        cells.clear();
        cells.add(CellKeys.pack(9, -12, -8));
        octree.rebuild(cells);
        assertFalse(octree.intersectsRayBounds(-3, 20, 7, 4, 5, 6));
        assertTrue(octree.intersectsRayBounds(9, -12, -8, 10, 20, 7));
        octree.rebuild(null);
        assertFalse(octree.intersectsRayBounds(9, -12, -8, 10, 20, 7));
    }
}
