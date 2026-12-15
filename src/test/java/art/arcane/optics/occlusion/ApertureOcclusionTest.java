package art.arcane.optics.occlusion;

import art.arcane.optics.math.Box;
import art.arcane.optics.math.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ApertureOcclusionTest {
    @Test
    void anyAxisAndBothTravelDirectionsIncludingNearTheWorldBorder() {
        for (var offset : new int[]{0, -29_999_950, 29_999_950}) {
            for (int axis = 0; axis < 3; axis++) {
                final int normal = axis;
                for (int sign : new int[]{-1, 1}) {
                    Vec3d eye = new Vec3d(offset + .5, offset + .5, offset + .5);
                    double[] centre = {eye.x(), eye.y(), eye.z()};
                    centre[axis] += sign * 20;
                    var half = new Vec3d(2.1, 2.1, 2.1);
                    var box = new Box(Vec3d.of(centre).subtract(half), Vec3d.of(centre).add(half));
                    assertTrue(ApertureOcclusion.hidden(eye, box, (x,y,z) -> new int[]{x,y,z}[normal] == offset + sign * 9));
                    assertFalse(ApertureOcclusion.hidden(eye, box, (x,y,z) -> new int[]{x,y,z}[normal] == offset - sign * 9));
                    assertFalse(ApertureOcclusion.hidden(eye, box, (x,y,z) -> new int[]{x,y,z}[normal] == offset + sign * 19));
                }
            }
        }
    }

    @Test
    void unsampledEdgeWindowsAndInternalHolesStayVisible() {
        var eye = new Vec3d(.5, .5, 10.5);
        var target = new Box(-4, 5, -4, 5, .5, .5);
        assertTrue(ApertureOcclusion.hidden(eye, target, (x,y,z) -> z == 5));
        for (int u = -2; u <= 2; u++) {
            for (int v = -2; v <= 2; v++) {
                int gapX = u;
                int gapY = v;
                assertFalse(ApertureOcclusion.hidden(eye, target, (x,y,z) -> z == 5 && (x != gapX || y != gapY)));
            }
        }
    }

    @Test
    void randomizedSlantedSightLinesToAnyPointInTheBoxCannotBeCulledAcrossAnOpenCell() {
        Random random = new Random(163903118);
        for (int i = 0; i < 4096; i++) {
            var eye = new Vec3d(random.nextDouble(-12, 12), random.nextDouble(-12, 12), random.nextDouble(12, 40));
            var min = new Vec3d(random.nextDouble(-10, 10), random.nextDouble(-10, 10), random.nextDouble(-10, -5));
            var max = min.add(new Vec3d(random.nextDouble(1, 7), random.nextDouble(1, 7), random.nextDouble(0, 4)));
            var box = new Box(min, max);
            var point = new Vec3d(random.nextDouble(min.x(), max.x()), random.nextDouble(min.y(), max.y()),
                random.nextDouble(min.z(), max.z()));
            double fraction = (3.5 - eye.z()) / (point.z() - eye.z());
            var hit = eye.lerp(point, fraction);
            assertTrue(ApertureOcclusion.hidden(eye, box, (x,y,z) -> z == 3));
            assertFalse(ApertureOcclusion.hidden(eye, box, (x,y,z) -> z == 3 && (x != hit.blockX() || y != hit.blockY())));
        }
    }

    @Test
    void invalidBoundsAndNearbyAndOversizedViewsFailOpenWithinTheReadBudget() {
        var reads = new AtomicInteger();
        ApertureOcclusion.Opaque open = (x,y,z) -> {
            reads.incrementAndGet();
            return false;
        };
        var eye = new Vec3d(.5, .5, .5);
        assertFalse(ApertureOcclusion.hidden(eye, new Box(-1, 2, -1, 2, -1, 2), open));
        assertFalse(ApertureOcclusion.hidden(eye, new Box(-1, Double.NaN, 2, 3, -4, -2), open));
        assertFalse(ApertureOcclusion.hidden(eye, new Box(-1, 2, -1, 2, 1, 1), open));
        assertFalse(ApertureOcclusion.hidden(eye, new Box(-1e12, 0, 0, 1, 1, 2), open));
        assertEquals(0, reads.get());
        assertFalse(ApertureOcclusion.hidden(eye, new Box(50000, 50001, 6000, 7000, 9000, 9200), open));
        assertTrue(reads.get() <= 3 * ApertureOcclusion.READS_PER_AXIS);
    }
}
