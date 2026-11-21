package art.arcane.optics.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ViewResolutionTest {
    @Test
    void defaultsKeepRootViewsFullAndHalveEachNestedLevel() {
        ViewResolution resolution = ViewResolution.DEFAULT;
        assertEquals(1920, resolution.size(1920, 0, false));
        assertEquals(1920, resolution.size(1920, 0, true));
        assertEquals(960, resolution.size(1920, 1, false));
        assertEquals(960, resolution.size(1920, 1, true));
    }

    @Test
    void shadedScaleAppliesOnlyToShadedRootViews() {
        ViewResolution resolution = new ViewResolution(0.5D, 1.0D);
        assertEquals(540, resolution.size(1080, 0, true));
        assertEquals(1080, resolution.size(1080, 0, false));
        assertEquals(1080, resolution.size(1080, 2, true));
    }

    @Test
    void scalesAreClampedAndNonFiniteValuesFallBackToDefaults() {
        ViewResolution clamped = new ViewResolution(0.1D, 4.0D);
        assertEquals(ViewResolution.MIN_SHADED_SCALE, clamped.shadedScale(), 0.0D);
        assertEquals(1.0D, clamped.nestedScale(), 0.0D);

        ViewResolution low = new ViewResolution(2.0D, 0.0D);
        assertEquals(1.0D, low.shadedScale(), 0.0D);
        assertEquals(ViewResolution.MIN_NESTED_SCALE, low.nestedScale(), 0.0D);

        ViewResolution invalid = new ViewResolution(Double.NaN, Double.POSITIVE_INFINITY);
        assertEquals(ViewResolution.DEFAULT.shadedScale(), invalid.shadedScale(), 0.0D);
        assertEquals(ViewResolution.DEFAULT.nestedScale(), invalid.nestedScale(), 0.0D);
    }

    @Test
    void sizesNeverDropBelowOnePixel() {
        ViewResolution resolution = new ViewResolution(0.5D, 0.25D);
        assertEquals(1, resolution.size(1, 3, true));
        assertEquals(1, resolution.size(2, 1, false));
    }
}
