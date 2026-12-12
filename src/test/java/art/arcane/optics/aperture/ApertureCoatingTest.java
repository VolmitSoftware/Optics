package art.arcane.optics.aperture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class ApertureCoatingTest {
    private static final double EXACT = 1.0E-9D;

    @Test
    void noneCoversNothingOnMirrorsAndWindowsAtEveryAngle() {
        assertTrue(ApertureCoating.NONE.isNone(true));
        assertTrue(ApertureCoating.NONE.isNone(false));
        assertEquals(0.0F, ApertureCoating.NONE.opacity());
        assertEquals(0.0F, ApertureCoating.NONE.sheen());
        assertEquals(0, ApertureCoating.NONE.rgb());
        for (int step = 0; step <= 10; step++) {
            assertEquals(0.0D, ApertureCoating.NONE.alpha(step / 10.0D, true), EXACT);
            assertEquals(0.0D, ApertureCoating.NONE.alpha(step / 10.0D, false), EXACT);
        }
    }

    @Test
    void aMirrorWithoutOpacityIsNoneWhateverItsSheenButAWindowIsNot() {
        ApertureCoating sheenOnly = new ApertureCoating(0.0F, 1.0F, 0x123456);
        assertTrue(sheenOnly.isNone(true));
        assertFalse(sheenOnly.isNone(false));
        for (int step = 0; step <= 10; step++) {
            assertEquals(0.0D, sheenOnly.alpha(step / 10.0D, true), EXACT);
        }
        assertEquals(1.0D, sheenOnly.alpha(0.0D, false), EXACT);
        assertEquals(0.0D, sheenOnly.alpha(1.0D, false), EXACT);
        assertFalse(new ApertureCoating(0.01F, 0.0F, 0).isNone(true));
        assertFalse(new ApertureCoating(0.01F, 0.0F, 0).isNone(false));
        assertTrue(new ApertureCoating(0.0F, 0.0F, 0xFFFFFF).isNone(false));
    }

    @Test
    void endpointsOfBothFunctions() {
        ApertureCoating coating = new ApertureCoating(0.2F, 1.0F, 0);
        assertEquals(0.2F, coating.alpha(1.0D, true), EXACT);
        assertEquals(0.0D, coating.alpha(0.0D, true), EXACT);
        assertEquals(0.2F, coating.alpha(1.0D, false), EXACT);
        assertEquals(1.0D, coating.alpha(0.0D, false), EXACT);
        ApertureCoating opaque = new ApertureCoating(1.0F, 1.0F, 0);
        assertEquals(1.0D, opaque.alpha(1.0D, false), EXACT);
        assertEquals(1.0D, opaque.alpha(0.0D, false), EXACT);
        assertEquals(1.0D, opaque.alpha(1.0D, true), EXACT);
        assertEquals(0.0D, opaque.alpha(0.0D, true), EXACT);
    }

    @Test
    void withoutSheenTheWeightIsTheOpacityAtEveryAngle() {
        ApertureCoating coating = new ApertureCoating(0.5F, 0.0F, 0);
        for (int step = 0; step <= 10; step++) {
            assertEquals(0.5D, coating.alpha(step / 10.0D, true), EXACT);
            assertEquals(0.5D, coating.alpha(step / 10.0D, false), EXACT);
        }
    }

    @Test
    void aWindowThickensAndAMirrorClearsTowardGrazingAngles() {
        ApertureCoating coating = new ApertureCoating(0.2F, 1.0F, 0);
        double window = coating.alpha(1.0D, false);
        double mirror = coating.alpha(1.0D, true);
        for (int step = 99; step >= 0; step--) {
            double cosine = step / 100.0D;
            assertTrue(coating.alpha(cosine, false) > window, "window cosine " + cosine);
            assertTrue(coating.alpha(cosine, true) < mirror, "mirror cosine " + cosine);
            window = coating.alpha(cosine, false);
            mirror = coating.alpha(cosine, true);
        }
        assertEquals(coating.alpha(0.5D, false), coating.alpha(-0.5D, false), EXACT);
        assertEquals(coating.alpha(0.5D, true), coating.alpha(-0.5D, true), EXACT);
    }

    @Test
    void theMirrorWeightIsOneMinusTheFormerSchlickReflectance() {
        for (float opacity : new float[] {0.0F, 0.2F, 0.55F, 1.0F}) {
            for (float sheen : new float[] {0.0F, 0.3F, 1.0F}) {
                ApertureCoating coating = new ApertureCoating(opacity, sheen, 0);
                double reflectance = 1.0D - opacity;
                for (int step = 0; step <= 20; step++) {
                    double cosine = step / 20.0D;
                    double schlick = reflectance + (1.0D - reflectance) * Math.pow(1.0D - cosine, 5.0D);
                    double previous = reflectance + (schlick - reflectance) * sheen;
                    assertEquals(1.0D - previous, coating.alpha(cosine, true), 1.0E-6D, opacity + "/" + sheen + "/" + cosine);
                }
            }
        }
    }

    @Test
    void outOfRangeValuesClampAndNonFiniteValuesTakeTheDefault() {
        ApertureCoating clamped = new ApertureCoating(-0.5F, 2.0F, 0x7FFFFFFF);
        assertEquals(0.0F, clamped.opacity());
        assertEquals(1.0F, clamped.sheen());
        assertEquals(0xFFFFFF, clamped.rgb());
        ApertureCoating fallback = new ApertureCoating(Float.NaN, Float.POSITIVE_INFINITY, 0x102030);
        assertEquals(0.0F, fallback.opacity());
        assertEquals(0.0F, fallback.sheen());
        assertEquals(0x102030, fallback.rgb());
        assertEquals(1.0D, new ApertureCoating(1.0F, 0.0F, 0).alpha(Double.NaN, false), EXACT);
        assertEquals(0.2F, new ApertureCoating(0.2F, 1.0F, 0).alpha(Double.NaN, false), EXACT);
        assertEquals(0.2F, new ApertureCoating(0.2F, 1.0F, 0).alpha(Double.NaN, true), EXACT);
        assertEquals(1.0D, new ApertureCoating(0.2F, 1.0F, 0).alpha(0.0D, false), EXACT);
        assertEquals(new ApertureCoating(0.2F, 1.0F, 0).alpha(1.0D, false), new ApertureCoating(0.2F, 1.0F, 0).alpha(3.0D, false), EXACT);
    }

    @Test
    void withersReplaceOneField() {
        ApertureCoating coating = ApertureCoating.NONE.withOpacity(0.25F).withSheen(0.75F).withRgb(0xABCDEF);
        assertEquals(new ApertureCoating(0.25F, 0.75F, 0xABCDEF), coating);
    }

    @Test
    void validAcceptsOnlyInRangeFiniteValues() {
        assertTrue(ApertureCoating.valid(0.0F, 1.0F, 0xFFFFFF));
        assertFalse(ApertureCoating.valid(1.5F, 0.0F, 0));
        assertFalse(ApertureCoating.valid(0.5F, -0.1F, 0));
        assertFalse(ApertureCoating.valid(Float.NaN, 0.0F, 0));
        assertFalse(ApertureCoating.valid(0.5F, Float.NaN, 0));
        assertFalse(ApertureCoating.valid(0.5F, 0.0F, 0x1000000));
        assertFalse(ApertureCoating.valid(0.5F, 0.0F, -1));
    }
}
