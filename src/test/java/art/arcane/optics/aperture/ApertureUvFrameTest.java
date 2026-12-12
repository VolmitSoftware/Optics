package art.arcane.optics.aperture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import art.arcane.optics.frame.Frame;
import art.arcane.optics.math.Face;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.shape.ShapeDescriptor;
import org.junit.jupiter.api.Test;

final class ApertureUvFrameTest {
    private static final double EXACT = 1.0E-9D;

    @Test
    void theFrameSpansTheApertureRectangleForEveryFacingSideTurnAndMirror() {
        for (Face facing : Face.values()) {
            for (int turns = 0; turns < 4; turns++) {
                for (int side = 0; side < 2; side++) {
                    for (int mirror = 0; mirror < 2; mirror++) {
                        ApertureDescriptor geometry = geometry(facing, side == 0, turns, mirror == 1, 3, 5, 0.25D);
                        check(geometry);
                    }
                }
            }
        }
    }

    @Test
    void randomOriginsSizesAndOffsets() {
        Random random = new Random(0xA9E27L);
        for (int sample = 0; sample < 500; sample++) {
            Face facing = Face.values()[random.nextInt(Face.values().length)];
            ApertureDescriptor geometry = new ApertureDescriptor(random.nextInt(2000) - 1000, random.nextInt(300) - 64,
                random.nextInt(2000) - 1000, facing.ordinal(), random.nextBoolean(),
                ApertureDescriptor.packQuarterTurns(random.nextInt(4), random.nextInt(4)), random.nextBoolean(),
                1 + random.nextInt(9), 1 + random.nextInt(9), full(9, 9), ShapeDescriptor.FULL, 0.0F, 0.0F, 1.0F, 0, 0, 0, 0, 0, 0, 0, 0,
                random.nextDouble() * 0.9D - 0.45D, 0, 0L, null);
            check(withMask(geometry));
        }
    }

    @Test
    void aWallFacingSouthSeenFromTheFrontRunsUAlongPlusXAndVUp() {
        ApertureDescriptor geometry = geometry(Face.S, true, 0, false, 4, 2, 0.0D);
        ApertureUvFrame frame = ApertureUvFrame.of(geometry);
        assertVector(new Vec3d(10.0D, 64.0D, 20.5D), frame.corner());
        assertVector(new Vec3d(4.0D, 0.0D, 0.0D), frame.u());
        assertVector(new Vec3d(0.0D, 2.0D, 0.0D), frame.v());
        assertVector(new Vec3d(12.0D, 65.0D, 20.5D), frame.point(0.5D, 0.5D));
        double[] uv = frame.uv(new Vec3d(11.0D, 65.5D, 20.5D));
        assertEquals(0.25D, uv[0], EXACT);
        assertEquals(0.75D, uv[1], EXACT);
    }

    @Test
    void localIsTheSameFrameRelativeToTheMeshOrigin() {
        ApertureDescriptor geometry = geometry(Face.E, false, 1, false, 2, 3, 0.1D);
        ApertureUvFrame frame = ApertureUvFrame.of(geometry);
        ApertureUvFrame local = frame.relativeTo(geometry.originX(), geometry.originY(), geometry.originZ());
        assertVector(frame.u(), local.u());
        assertVector(frame.v(), local.v());
        assertVector(new Vec3d(frame.corner().x() - geometry.originX(), frame.corner().y() - geometry.originY(),
            frame.corner().z() - geometry.originZ()), local.corner());
    }

    private static void check(ApertureDescriptor geometry) {
        ApertureUvFrame frame = ApertureUvFrame.of(geometry);
        AperturePolygon polygon = AperturePolygon.from(geometry);
        Vec3d[] corners = {polygon.point(0, 0), polygon.point(geometry.apertureWidth(), 0), polygon.point(0, geometry.apertureHeight()),
            polygon.point(geometry.apertureWidth(), geometry.apertureHeight())};
        double[][] unit = {{0, 0}, {1, 0}, {0, 1}, {1, 1}};
        for (double[] uv : unit) {
            Vec3d point = frame.point(uv[0], uv[1]);
            boolean matched = false;
            for (Vec3d corner : corners) {
                matched |= distance(point, corner) < EXACT;
            }
            assertTrue(matched, () -> geometry + " uv " + uv[0] + "," + uv[1] + " -> " + point);
        }
        for (int column = 0; column <= geometry.apertureWidth(); column++) {
            for (int row = 0; row <= geometry.apertureHeight(); row++) {
                Vec3d point = polygon.point(column, row);
                double[] uv = frame.uv(point);
                assertTrue(uv[0] > -EXACT && uv[0] < 1.0D + EXACT && uv[1] > -EXACT && uv[1] < 1.0D + EXACT, geometry::toString);
                assertTrue(distance(frame.point(uv[0], uv[1]), point) < EXACT, geometry::toString);
            }
        }
        Frame oriented = geometry.frame();
        Face up = oriented.getUp();
        assertEquals(1.0D, dot(normalized(frame.v()), up.toVector()), EXACT, geometry::toString);
        Face normal = geometry.facingDirection();
        Vec3d towardViewer = geometry.frontSide() ? normal.toVector() : normal.reverse().toVector();
        Vec3d cross = cross(frame.u(), frame.v());
        assertTrue(dot(cross, towardViewer) > 0.0D, () -> "u is not to the viewer's right for " + geometry);
        assertEquals(0.0D, polygon.plane().signedDistance(frame.corner()), EXACT);
    }

    private static ApertureDescriptor geometry(Face facing, boolean frontSide, int turns, boolean mirror, int width, int height, double offset) {
        return new ApertureDescriptor(10, 64, 20, facing.ordinal(), frontSide, ApertureDescriptor.packQuarterTurns(turns, mirror ? 2 : 0), mirror,
            width, height, full(width, height), ShapeDescriptor.FULL, 0.0F, 0.0F, 1.0F, 0, 0, 0, 0, 0, 0, 0, 0, offset, 0, 0L, null);
    }

    private static ApertureDescriptor withMask(ApertureDescriptor geometry) {
        return new ApertureDescriptor(geometry.originX(), geometry.originY(), geometry.originZ(), geometry.facing(), geometry.frontSide(),
            geometry.quarterTurns(), geometry.mirror(), geometry.apertureWidth(), geometry.apertureHeight(),
            full(geometry.apertureWidth(), geometry.apertureHeight()), geometry.shape(), 0.0F, 0.0F, 1.0F, 0, 0, 0, 0, 0, 0, 0, 0,
            geometry.planeOffset(), 0, 0L, null);
    }

    private static long[] full(int width, int height) {
        boolean[] open = new boolean[width * height];
        java.util.Arrays.fill(open, true);
        return ApertureDescriptor.apertureMask(width, height, open);
    }

    private static void assertVector(Vec3d expected, Vec3d actual) {
        assertTrue(distance(expected, actual) < EXACT, () -> expected + " != " + actual);
    }

    private static double distance(Vec3d a, Vec3d b) {
        double x = a.x() - b.x();
        double y = a.y() - b.y();
        double z = a.z() - b.z();
        return Math.sqrt(x * x + y * y + z * z);
    }

    private static double dot(Vec3d a, Vec3d b) {
        return a.x() * b.x() + a.y() * b.y() + a.z() * b.z();
    }

    private static Vec3d cross(Vec3d a, Vec3d b) {
        return new Vec3d(a.y() * b.z() - a.z() * b.y(), a.z() * b.x() - a.x() * b.z(), a.x() * b.y() - a.y() * b.x());
    }

    private static Vec3d normalized(Vec3d a) {
        double length = Math.sqrt(dot(a, a));
        return new Vec3d(a.x() / length, a.y() / length, a.z() / length);
    }
}
