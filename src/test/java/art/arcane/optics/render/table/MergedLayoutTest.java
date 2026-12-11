package art.arcane.optics.render.table;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

/** Range, region, level and lightmap slot bookkeeping of frames drawn in place. */
final class MergedLayoutTest {
    @Test
    void rangesAreFirstFitAlignedAndMergeWhenFreed() {
        RangeAllocator ranges = new RangeAllocator(100);
        assertEquals(0L, ranges.allocate(10, 4));
        assertEquals(12L, ranges.allocate(10, 4));
        assertEquals(24L, ranges.allocate(30, 4));
        assertEquals(50L, ranges.used());
        ranges.free(12, 10);
        assertEquals(12L, ranges.allocate(8, 4));
        ranges.free(0, 10);
        ranges.free(12, 8);
        ranges.free(24, 30);
        assertEquals(0L, ranges.used());
        assertEquals(0L, ranges.allocate(100, 1));
    }

    @Test
    void rangesReportWhenNothingFitsAndGrowAtTheEnd() {
        RangeAllocator ranges = new RangeAllocator(16);
        assertEquals(0L, ranges.allocate(12, 1));
        assertEquals(-1L, ranges.allocate(8, 1));
        ranges.grow(RangeAllocator.grown(ranges.capacity(), 8));
        assertEquals(32L, ranges.capacity());
        assertEquals(12L, ranges.allocate(8, 1));
        assertThrows(IllegalArgumentException.class, () -> ranges.grow(8));
        assertThrows(IllegalArgumentException.class, () -> ranges.free(12, 8 + 100));
    }

    @Test
    void doubleFreeIsRefused() {
        RangeAllocator ranges = new RangeAllocator(32);
        long first = ranges.allocate(8, 1);
        ranges.free(first, 8);
        assertThrows(IllegalArgumentException.class, () -> ranges.free(first, 8));
    }

    @Test
    void randomAllocationsNeverOverlap() {
        Random random = new Random(7L);
        RangeAllocator ranges = new RangeAllocator(64);
        List<long[]> live = new ArrayList<>();
        for (int step = 0; step < 2000; step++) {
            if (!live.isEmpty() && random.nextInt(3) == 0) {
                long[] range = live.remove(random.nextInt(live.size()));
                ranges.free(range[0], range[1]);
                continue;
            }
            long size = 1 + random.nextInt(40);
            long alignment = 1L << random.nextInt(4);
            long offset = ranges.allocate(size, alignment);
            if (offset < 0L) {
                ranges.grow(RangeAllocator.grown(ranges.capacity(), size + alignment));
                offset = ranges.allocate(size, alignment);
            }
            assertTrue(offset >= 0L && offset % alignment == 0L && offset + size <= ranges.capacity());
            for (long[] other : live) {
                assertTrue(offset + size <= other[0] || other[0] + other[1] <= offset, "overlap at step " + step);
            }
            live.add(new long[] {offset, size});
        }
        long used = 0L;
        for (long[] range : live) {
            used += range[1];
        }
        assertEquals(used, ranges.used());
    }

    @Test
    void levelsSplitRowsByDepth() {
        ProjectionLevels levels = ProjectionLevels.of(new int[] {0, 0, 0, 1, 1, 2, 9}, 6);
        assertEquals(3, levels.count());
        assertEquals(0, levels.start(0));
        assertEquals(3, levels.end(0));
        assertEquals(3, levels.start(1));
        assertEquals(5, levels.end(1));
        assertEquals(5, levels.start(2));
        assertEquals(6, levels.end(2));
        assertEquals(0, ProjectionLevels.of(new int[0], 0).count());
        assertThrows(IllegalArgumentException.class, () -> ProjectionLevels.of(new int[] {0, 2}, 2));
        assertThrows(IllegalArgumentException.class, () -> ProjectionLevels.of(new int[] {0, 1, 0}, 3));
        assertThrows(IllegalArgumentException.class, () -> ProjectionLevels.of(new int[] {1}, 1));
    }

    @Test
    void lightmapAtlasWidthIsAPowerOfTwo() {
        assertEquals(1, LightmapAtlas.slots(0));
        assertEquals(1, LightmapAtlas.slots(1));
        assertEquals(2, LightmapAtlas.slots(2));
        assertEquals(4, LightmapAtlas.slots(3));
        assertEquals(64, LightmapAtlas.slots(64));
        assertEquals(128, LightmapAtlas.slots(65));
        assertEquals(1024, LightmapAtlas.width(64));
    }

    @Test
    void atlasCoordinatesLandExactlyOnTheSnappedTexelPosition() {
        for (int slots : new int[] {1, 16, 64, 1024}) {
            int width = LightmapAtlas.width(slots);
            for (int slot = 0; slot < slots; slot += Math.max(1, slots / 64)) {
                for (int light = 0; light <= 255; light++) {
                    float u = Math.clamp(light / 255.0f + 0.5f / 16.0f, 0.5f / 16.0f, 15.5f / 16.0f);
                    float snapped = LightmapAtlas.texel(u);
                    assertTrue(u * LightmapAtlas.SLOT_TEXELS - snapped >= 0.0f && u * LightmapAtlas.SLOT_TEXELS - snapped < 0x1p-8f, "light " + light);
                    assertEquals(snapped * 256.0f, Math.rint(snapped * 256.0f));
                    float atlas = LightmapAtlas.u(u, slot, slots) * width - slot * LightmapAtlas.SLOT_TEXELS;
                    assertEquals(snapped, atlas, "slots " + slots + " slot " + slot + " light " + light);
                }
            }
        }
        assertThrows(IllegalArgumentException.class, () -> LightmapAtlas.u(0.5f, 4, 4));
    }
}
