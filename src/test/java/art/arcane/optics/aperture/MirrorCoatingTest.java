package art.arcane.optics.aperture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class MirrorCoatingTest {
    private static final double EXACT = 1.0E-9D;

    @Test
    void noneIsAPerfectMirrorAtEveryAngle() {
        assertTrue(MirrorCoating.NONE.isNone());
        assertEquals(1.0F, MirrorCoating.NONE.reflectance());
        assertEquals(0.0F, MirrorCoating.NONE.fresnel());
        assertEquals(0, MirrorCoating.NONE.baseRgb());
        for (int step = 0; step <= 10; step++) {
            assertEquals(1.0D, MirrorCoating.NONE.reflectance(step / 10.0D), EXACT);
        }
        assertTrue(new MirrorCoating(1.0F, 1.0F, 0x123456).isNone());
        assertEquals(1.0D, new MirrorCoating(1.0F, 1.0F, 0x123456).reflectance(0.3D), EXACT);
    }

    @Test
    void zeroReflectanceWithoutFresnelShowsOnlyTheBase() {
        MirrorCoating coating = new MirrorCoating(0.0F, 0.0F, 0xFF0000);
        assertFalse(coating.isNone());
        assertEquals(0.0D, coating.reflectance(1.0D), EXACT);
        assertEquals(0.0D, coating.reflectance(0.0D), EXACT);
    }

    @Test
    void withoutFresnelTheWeightIsConstant() {
        MirrorCoating coating = new MirrorCoating(0.5F, 0.0F, 0);
        for (int step = 0; step <= 10; step++) {
            assertEquals(0.5D, coating.reflectance(step / 10.0D), EXACT);
        }
    }

    @Test
    void fullFresnelIsSchlickWithTheReflectanceAsF0() {
        MirrorCoating coating = new MirrorCoating(0.2F, 1.0F, 0);
        assertEquals(0.2F, coating.reflectance(1.0D), EXACT);
        assertEquals(1.0D, coating.reflectance(0.0D), EXACT);
        assertEquals(0.2D + 0.8D * Math.pow(0.5D, 5.0D), coating.reflectance(0.5D), 1.0E-6D);
        assertEquals(coating.reflectance(0.5D), coating.reflectance(-0.5D), EXACT);
    }

    @Test
    void partialFresnelMixesConstantAndSchlick() {
        MirrorCoating coating = new MirrorCoating(0.2F, 0.5F, 0);
        assertEquals(0.6D, coating.reflectance(0.0D), 1.0E-6D);
        assertEquals(0.2F, coating.reflectance(1.0D), EXACT);
    }

    @Test
    void reflectanceGrowsTowardGrazingAngles() {
        MirrorCoating coating = new MirrorCoating(0.2F, 1.0F, 0);
        double previous = coating.reflectance(1.0D);
        for (int step = 99; step >= 0; step--) {
            double current = coating.reflectance(step / 100.0D);
            assertTrue(current > previous, "cosine " + step / 100.0D);
            previous = current;
        }
    }

    @Test
    void outOfRangeValuesClampAndNonFiniteValuesTakeTheDefault() {
        MirrorCoating clamped = new MirrorCoating(-0.5F, 2.0F, 0x7FFFFFFF);
        assertEquals(0.0F, clamped.reflectance());
        assertEquals(1.0F, clamped.fresnel());
        assertEquals(0xFFFFFF, clamped.baseRgb());
        MirrorCoating fallback = new MirrorCoating(Float.NaN, Float.POSITIVE_INFINITY, 0x102030);
        assertEquals(1.0F, fallback.reflectance());
        assertEquals(0.0F, fallback.fresnel());
        assertEquals(0x102030, fallback.baseRgb());
        assertEquals(0.0D, new MirrorCoating(0.0F, 0.0F, 0).reflectance(Double.NaN), EXACT);
        assertEquals(0.2F, new MirrorCoating(0.2F, 1.0F, 0).reflectance(Double.NaN), EXACT);
    }

    @Test
    void withersReplaceOneField() {
        MirrorCoating coating = MirrorCoating.NONE.withReflectance(0.25F).withFresnel(0.75F).withBaseRgb(0xABCDEF);
        assertEquals(new MirrorCoating(0.25F, 0.75F, 0xABCDEF), coating);
    }

    @Test
    void validAcceptsOnlyInRangeFiniteValues() {
        assertTrue(MirrorCoating.valid(0.0F, 1.0F, 0xFFFFFF));
        assertFalse(MirrorCoating.valid(1.5F, 0.0F, 0));
        assertFalse(MirrorCoating.valid(0.5F, -0.1F, 0));
        assertFalse(MirrorCoating.valid(Float.NaN, 0.0F, 0));
        assertFalse(MirrorCoating.valid(0.5F, 0.0F, 0x1000000));
        assertFalse(MirrorCoating.valid(0.5F, 0.0F, -1));
    }
}
