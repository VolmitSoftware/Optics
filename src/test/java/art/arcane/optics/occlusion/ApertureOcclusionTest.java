package art.arcane.optics.occlusion;

import art.arcane.optics.math.Box;
import art.arcane.optics.math.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.List;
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

    @Test
    void clippedCamerasOnlyReadWholeLayersBeyondTheExitAndProjectFromTheOriginalEye() {
        for (int axis = 0; axis < 3; axis++) {
            int a = axis;
            for (int side : new int[]{-1, 1}) {
                var normal = List.of(Vec3d.UNIT_X, Vec3d.UNIT_Y, Vec3d.UNIT_Z).get(axis).multiply(side);
                var eye = new Vec3d(.5, .5, .5).subtract(normal.multiply(10000));
                var exit = new Vec3d(.5, .5, .5);
                var target = exit.add(normal.multiply(10));
                var box = new Box(target.subtract(new Vec3d(1, 1, 1)), target.add(new Vec3d(1, 1, 1)));
                var reads = new AtomicInteger();
                assertTrue(ApertureOcclusion.hiddenBeyond(eye, box, exit, normal, (x, y, z) -> {
                    reads.incrementAndGet();
                    int layer = side * new int[]{x, y, z}[a];
                    assertTrue(layer >= 1 && layer < 9);
                    return layer == 3;
                }));
                assertTrue(reads.get() <= ApertureOcclusion.READS_PER_AXIS);
                assertFalse(ApertureOcclusion.hiddenBeyond(eye, box, exit, normal, (x, y, z) -> {
                    int[] pos = {x, y, z};
                    return side * pos[a] == 3 && pos[(a + 1) % 3] != -1;
                }), "virtual eye far behind the exit can see the edge gap");
                assertFalse(ApertureOcclusion.hiddenBeyond(eye, box, exit, normal.multiply(-1), (x, y, z) -> true));
            }
        }
    }

    @Test
    void overlappingHalfWallsAndFloorsHideAnOpeningInEitherOrderOnlyBeyondTheExit() {
        for (int axis = 0; axis < 3; axis++) {
            int depth = axis;
            var direction = List.of(Vec3d.UNIT_X, Vec3d.UNIT_Y, Vec3d.UNIT_Z).get(depth);
            for (int cross : new int[]{(axis + 1) % 3, (axis + 2) % 3}) {
                for (int sign : new int[]{-1, 1}) {
                    for (int offset : new int[]{-29_999_900, 0, 29_999_900}) {
                        Vec3d eye = new Vec3d(offset + .5, offset + .5, offset + .5);
                        Vec3d centre = eye.add(direction.multiply(sign * 17));
                        Vec3d half = new Vec3d(5, 5, 5).subtract(direction.multiply(5));
                        Box box = new Box(centre.subtract(half), centre.add(half));
                        for (int order : new int[]{-1, 1}) {
                            var reads = new AtomicInteger();
                            ApertureOcclusion.Opaque steps = (x, y, z) -> {
                                reads.incrementAndGet();
                                int[] pos = {x, y, z};
                                int d = sign * (pos[depth] - offset);
                                int c = order * (pos[cross] - offset);
                                return d == 5 && c <= 0 || d == 9 && c >= 0;
                            };
                            Vec3d normal = direction.multiply(sign);
                            assertTrue(ApertureOcclusion.hidden(eye, box, steps));
                            assertTrue(reads.get() <= ApertureOcclusion.READS_PER_AXIS);
                            assertTrue(ApertureOcclusion.hiddenBeyond(eye, box, eye.add(normal), normal, steps));
                            assertFalse(ApertureOcclusion.hiddenBeyond(eye, box, eye.add(normal.multiply(6)), normal, steps));
                            assertFalse(ApertureOcclusion.hidden(eye, box, (x, y, z) -> {
                                int[] pos = {x, y, z};
                                return pos[cross] != offset && steps.fullCube(x, y, z);
                            }), "a one-cell slit must remain visible");
                        }
                    }
                }
            }
        }
    }

    @Test
    void oneContinuousLineOfSightThroughStaggeredWindowsIsNeverCulled() {
        Random random = new Random(237518);
        for (int i = 0; i < 8192; i++) {
            var eye = new Vec3d(random.nextDouble(-12, 12), random.nextDouble(-12, 12), random.nextDouble(-2, 0));
            var min = new Vec3d(random.nextDouble(-8, 1), random.nextDouble(-8, 1), random.nextDouble(13, 18));
            var max = min.add(new Vec3d(random.nextDouble(2, 8), random.nextDouble(2, 8), random.nextDouble(0, 4)));
            var target = new Box(min, max);
            var point = new Vec3d(random.nextDouble(min.x(), max.x()), random.nextDouble(min.y(), max.y()),
                random.nextDouble(min.z(), max.z()));
            var reads = new AtomicInteger();
            assertFalse(ApertureOcclusion.hiddenBeyond(eye, target, Vec3d.ZERO, Vec3d.UNIT_Z, (x, y, z) -> {
                reads.incrementAndGet();
                if (z % 3 != 0) return false;
                var hit = eye.lerp(point, (z + .5 - eye.z()) / (point.z() - eye.z()));
                return x != hit.blockX() || y != hit.blockY();
            }));
            assertTrue(reads.get() <= ApertureOcclusion.READS_PER_AXIS);
        }
    }

    @Test
    void tiltedExitsOnlyUseTerrainBeyondTheirVisibleSide() {
        Random random = new Random(2397);
        for (int i = 0; i < 4096; i++) {
            var normal = new Vec3d(random.nextDouble(-1, 1), random.nextDouble(-1, 1), random.nextDouble(-1, 1)).normalize();
            var point = new Vec3d(random.nextDouble(-3e7, 3e7), random.nextDouble(-64, 300), random.nextDouble(-3e7, 3e7));
            var eye = point.subtract(normal.multiply(random.nextDouble(2, 30)));
            var centre = point.add(normal.multiply(18));
            var half = new Vec3d(1, 1, 1);
            var target = new Box(centre.subtract(half), centre.add(half));
            var reads = new AtomicInteger();
            assertTrue(ApertureOcclusion.hiddenBeyond(eye, target, point, normal, (x, y, z) -> {
                reads.incrementAndGet();
                return new Vec3d(x + .5, y + .5, z + .5).subtract(point).dot(normal) > 3;
            }));
            assertTrue(reads.get() <= ApertureOcclusion.READS_PER_AXIS);
            assertFalse(ApertureOcclusion.hiddenBeyond(eye, target, point, normal, (x, y, z) ->
                new Vec3d(x + .5, y + .5, z + .5).subtract(point).dot(normal) < 0));
            assertFalse(ApertureOcclusion.hiddenBeyond(eye, target, point, normal.negate(), (x, y, z) -> true));
            assertFalse(ApertureOcclusion.hiddenBeyond(eye, target, centre, normal, (x, y, z) -> true));
        }
    }

    @Test
    void invalidOrIntersectingExitCannotEstablishOcclusion() {
        var eye = new Vec3d(.5, .5, -12.5);
        var box = new Box(-1, 2, -1, 2, 5, 5);
        ApertureOcclusion.Opaque noReads = (x, y, z) -> { throw new AssertionError("no valid layer"); };
        for (Vec3d normal : List.of(Vec3d.ZERO, new Vec3d(.01, 0, 1), new Vec3d(Double.NaN, 0, 1))) {
            assertFalse(ApertureOcclusion.hiddenBeyond(eye, box, Vec3d.ZERO, normal, noReads));
        }
        assertFalse(ApertureOcclusion.hiddenBeyond(eye, box, new Vec3d(0, 0, 4.2), Vec3d.UNIT_Z, noReads));
        assertFalse(ApertureOcclusion.hiddenBeyond(eye, box, new Vec3d(0, 0, 5.1), Vec3d.UNIT_Z, noReads));
    }
}
