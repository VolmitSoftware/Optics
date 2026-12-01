package art.arcane.optics.crossing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import art.arcane.optics.frame.AxisPermutation;
import art.arcane.optics.math.Face;
import art.arcane.optics.transform.Quaternion;

final class GravityEaseTest {
    private static final GravityFrame WALL = new GravityFrame(AxisPermutation.of(Face.U, Face.W, Face.S));

    @Test
    void easeRunsCubicOutOverItsTicks() {
        GravityEase ease = new GravityEase(GravityFrame.WORLD, WALL, 100L, 8);

        assertEquals(0.0D, ease.progress(100.0D), 1.0E-9D);
        assertEquals(1.0D - 0.125D, ease.progress(104.0D), 1.0E-9D);
        assertEquals(1.0D, ease.progress(108.0D), 1.0E-9D);
        assertFalse(ease.done(107.5D));
        assertTrue(ease.done(108.0D));
    }

    @Test
    void zeroTicksSnaps() {
        GravityEase ease = new GravityEase(GravityFrame.WORLD, WALL, 100L, 0);

        assertEquals(1.0D, ease.progress(100.0D));
        assertEquals(Quaternion.of(WALL.orientation()), ease.rotation(100.0D));
    }

    @Test
    void halfwayRotationIsAnEighthTurnAboutTheTurnAxis() {
        GravityEase ease = new GravityEase(GravityFrame.WORLD, WALL, 0L, 8);
        double time = 8.0D * (1.0D - Math.cbrt(0.5D));

        Quaternion halfway = ease.rotation(time);

        assertEquals(Math.toRadians(45.0D), halfway.angle(), 1.0E-6D);
    }

    @Test
    void easeLengthIsBounded() {
        assertThrows(IllegalArgumentException.class, () -> new GravityEase(GravityFrame.WORLD, WALL, 0L, -1));
        assertThrows(IllegalArgumentException.class, () -> new GravityEase(GravityFrame.WORLD, WALL, 0L, GravityEase.MAX_TICKS + 1));
    }
}
