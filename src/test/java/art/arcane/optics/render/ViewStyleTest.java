package art.arcane.optics.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import org.junit.jupiter.api.Test;

final class ViewStyleTest {
    private static final double EXACT = 1.0E-9D;

    @Test
    void noneChangesNothing() {
        ViewStyle none = ViewStyle.NONE;
        assertTrue(none.isNone());
        assertFalse(none.grid());
        assertEquals(0, none.gridColumns());
        assertEquals(0, none.gridRows());
        assertEquals(ViewStyle.Filter.NEAREST, none.filter());
        assertEquals(1.0F, none.frameRatio());
        assertEquals(0.0F, none.maxHz());
        assertFalse(none.hold());
        assertEquals(0.0F, none.trailHalfLife());
        assertTrue(ViewStyle.valid(0, 0, 0, 1.0F, 0.0F, false, 0.0F));
    }

    @Test
    void eachSettingAloneMakesAStyle() {
        assertFalse(new ViewStyle(4, 1, ViewStyle.Filter.NEAREST, 1.0F, 0.0F, false, 0.0F).isNone());
        assertFalse(new ViewStyle(0, 0, ViewStyle.Filter.NEAREST, 0.5F, 0.0F, false, 0.0F).isNone());
        assertFalse(new ViewStyle(0, 0, ViewStyle.Filter.NEAREST, 1.0F, 10.0F, false, 0.0F).isNone());
        assertFalse(new ViewStyle(0, 0, ViewStyle.Filter.NEAREST, 1.0F, 0.0F, true, 0.0F).isNone());
        assertFalse(new ViewStyle(0, 0, ViewStyle.Filter.NEAREST, 1.0F, 0.0F, false, 1.0F).isNone());
    }

    @Test
    void aGridNeedsBothCountsAndTheFilterAloneIsNotAStyle() {
        assertTrue(new ViewStyle(4, 0, ViewStyle.Filter.SMOOTH, 1.0F, 0.0F, false, 0.0F).isNone());
        assertTrue(new ViewStyle(0, 9, ViewStyle.Filter.NEAREST, 1.0F, 0.0F, false, 0.0F).isNone());
        assertTrue(new ViewStyle(0, 0, ViewStyle.Filter.SMOOTH, 1.0F, 0.0F, false, 0.0F).isNone());
        assertTrue(new ViewStyle(4, 2, ViewStyle.Filter.NEAREST, 1.0F, 0.0F, false, 0.0F).grid());
    }

    @Test
    void outOfRangeValuesClampAndNonFiniteOnesFallBackToDefaults() {
        ViewStyle style = new ViewStyle(-3, 9000, null, Float.NaN, Float.POSITIVE_INFINITY, false, Float.NaN);
        assertEquals(0, style.gridColumns());
        assertEquals(ViewStyle.MAX_GRID, style.gridRows());
        assertEquals(ViewStyle.Filter.NEAREST, style.filter());
        assertEquals(1.0F, style.frameRatio());
        assertEquals(0.0F, style.maxHz());
        assertEquals(0.0F, style.trailHalfLife());
        ViewStyle clamped = new ViewStyle(1, 1, ViewStyle.Filter.SMOOTH, 7.0F, 5000.0F, true, 99.0F);
        assertEquals(1.0F, clamped.frameRatio());
        assertEquals(ViewStyle.MAX_HZ, clamped.maxHz());
        assertEquals(ViewStyle.MAX_TRAIL_HALF_LIFE, clamped.trailHalfLife());
        ViewStyle low = new ViewStyle(1, 1, ViewStyle.Filter.SMOOTH, 0.0F, 0.0001F, true, -1.0F);
        assertEquals(ViewStyle.MIN_FRAME_RATIO, low.frameRatio());
        assertEquals(ViewStyle.MIN_HZ, low.maxHz());
        assertEquals(0.0F, low.trailHalfLife());
        assertEquals(0.0F, new ViewStyle(0, 0, ViewStyle.Filter.NEAREST, 1.0F, -4.0F, false, 0.0F).maxHz());
    }

    @Test
    void validAcceptsExactlyTheCanonicalRanges() {
        assertTrue(ViewStyle.valid(512, 512, 1, ViewStyle.MIN_FRAME_RATIO, ViewStyle.MAX_HZ, true, ViewStyle.MAX_TRAIL_HALF_LIFE));
        assertTrue(ViewStyle.valid(0, 7, 0, 0.25F, ViewStyle.MIN_HZ, false, 0.0F));
        assertFalse(ViewStyle.valid(513, 1, 0, 1.0F, 0.0F, false, 0.0F));
        assertFalse(ViewStyle.valid(-1, 1, 0, 1.0F, 0.0F, false, 0.0F));
        assertFalse(ViewStyle.valid(1, 1, 2, 1.0F, 0.0F, false, 0.0F));
        assertFalse(ViewStyle.valid(1, 1, -1, 1.0F, 0.0F, false, 0.0F));
        assertFalse(ViewStyle.valid(1, 1, 0, 0.0F, 0.0F, false, 0.0F));
        assertFalse(ViewStyle.valid(1, 1, 0, 1.5F, 0.0F, false, 0.0F));
        assertFalse(ViewStyle.valid(1, 1, 0, Float.NaN, 0.0F, false, 0.0F));
        assertFalse(ViewStyle.valid(1, 1, 0, 1.0F, ViewStyle.MIN_HZ / 2.0F, false, 0.0F));
        assertFalse(ViewStyle.valid(1, 1, 0, 1.0F, ViewStyle.MAX_HZ * 2.0F, false, 0.0F));
        assertFalse(ViewStyle.valid(1, 1, 0, 1.0F, -1.0F, false, 0.0F));
        assertFalse(ViewStyle.valid(1, 1, 0, 1.0F, Float.NaN, false, 0.0F));
        assertFalse(ViewStyle.valid(1, 1, 0, 1.0F, 0.0F, false, -0.5F));
        assertFalse(ViewStyle.valid(1, 1, 0, 1.0F, 0.0F, false, 31.0F));
        assertFalse(ViewStyle.valid(1, 1, 0, 1.0F, 0.0F, false, Float.POSITIVE_INFINITY));
    }

    @Test
    void everyConstructedStyleIsValid() {
        Random random = new Random(0x5717E5L);
        for (int sample = 0; sample < 2000; sample++) {
            ViewStyle style = new ViewStyle(random.nextInt(1200) - 100, random.nextInt(1200) - 100,
                random.nextBoolean() ? ViewStyle.Filter.NEAREST : ViewStyle.Filter.SMOOTH, wild(random), wild(random) * 2000.0F,
                random.nextBoolean(), wild(random) * 60.0F);
            assertTrue(ViewStyle.valid(style.gridColumns(), style.gridRows(), style.filter().ordinal(), style.frameRatio(), style.maxHz(),
                style.hold(), style.trailHalfLife()), style::toString);
            assertEquals(style, new ViewStyle(style.gridColumns(), style.gridRows(), style.filter(), style.frameRatio(), style.maxHz(),
                style.hold(), style.trailHalfLife()));
        }
    }

    @Test
    void trailWeightFollowsTheHalfLife() {
        ViewStyle trail = ViewStyle.NONE.withTrailHalfLife(2.0F);
        assertEquals(0.5D, trail.trailWeight(2.0D), EXACT);
        assertEquals(0.75D, trail.trailWeight(4.0D), EXACT);
        assertEquals(1.0D - Math.pow(2.0D, -0.25D), trail.trailWeight(0.5D), EXACT);
        assertEquals(1.0D, trail.trailWeight(Double.POSITIVE_INFINITY), EXACT);
        assertEquals(1.0D, trail.trailWeight(Double.NaN), EXACT);
        assertEquals(0.0D, trail.trailWeight(0.0D), EXACT);
        assertEquals(1.0D, ViewStyle.NONE.trailWeight(0.0D), EXACT);
        assertEquals(1.0D, ViewStyle.NONE.trailWeight(0.01D), EXACT);
    }

    @Test
    void surfaceSizeIsTheGridOrTheApertureAspectCapped() {
        ViewStyle grid = ViewStyle.NONE.withGrid(64, 3);
        assertEquals(new ViewStyle.SurfaceSize(64, 3), grid.surfaceSize(3.0D, 4.0D));
        assertEquals(new ViewStyle.SurfaceSize(512, 384), ViewStyle.NONE.withHold(true).surfaceSize(4.0D, 3.0D));
        assertEquals(new ViewStyle.SurfaceSize(256, 512), ViewStyle.NONE.withHold(true).surfaceSize(1.0D, 2.0D));
        assertEquals(new ViewStyle.SurfaceSize(512, 1), ViewStyle.NONE.withHold(true).surfaceSize(10000.0D, 1.0D));
        assertEquals(new ViewStyle.SurfaceSize(512, 512), ViewStyle.NONE.withHold(true).surfaceSize(Double.NaN, 1.0D));
    }

    @Test
    void withersReplaceOneSetting() {
        ViewStyle style = ViewStyle.NONE.withGrid(8, 6).withFilter(ViewStyle.Filter.SMOOTH).withFrameRatio(0.25F).withMaxHz(12.0F)
            .withHold(true).withTrailHalfLife(3.0F);
        assertEquals(new ViewStyle(8, 6, ViewStyle.Filter.SMOOTH, 0.25F, 12.0F, true, 3.0F), style);
        assertEquals(ViewStyle.NONE, style.withGrid(0, 0).withFilter(ViewStyle.Filter.NEAREST).withFrameRatio(1.0F).withMaxHz(0.0F)
            .withHold(false).withTrailHalfLife(0.0F));
    }

    private static float wild(Random random) {
        return switch (random.nextInt(6)) {
            case 0 -> Float.NaN;
            case 1 -> random.nextBoolean() ? Float.POSITIVE_INFINITY : Float.NEGATIVE_INFINITY;
            case 2 -> 0.0F;
            default -> random.nextFloat() * 3.0F - 1.0F;
        };
    }
}
