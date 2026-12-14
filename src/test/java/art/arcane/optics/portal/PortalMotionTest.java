package art.arcane.optics.portal;

import static org.junit.jupiter.api.Assertions.*;

import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.frame.Similarity;
import art.arcane.optics.math.Face;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.transform.Quaternion;
import org.junit.jupiter.api.Test;

class PortalMotionTest {
    private static final PortalPose BASE = pose(Vec3d.ZERO, 0);

    private static PortalPose pose(Vec3d center, double yaw) {
        return new PortalPose(center, Quaternion.axisAngleDegrees(Vec3d.UNIT_Y, yaw), 4, 2);
    }

    private static void close(Vec3d expected, Vec3d actual) {
        assertEquals(0, expected.distance(actual), 1e-9);
    }

    @Test
    void continuousFramesAgreeWithTheGridForEveryOrientationAndMask() {
        var destination = PortalFixtures.wall(Face.D, 5, 9, -7, 3, 5);
        for (var frame : PortalFixtures.frames()) {
            var portal = PortalFixtures.portal(frame, 2, -4, 3, 3, 5).withPlaneOffset(0.125).withShape("circle");
            var pose = PortalPose.of(portal);
            var aperture = ApertureDescriptor.fromPortal(portal.source(false, 2)).orElseThrow();
            var mask = PortalPose.Mask.of(aperture);
            assertEquals(pose, PortalPose.of(aperture));
            close(frame.getRight().toVector(), pose.right());
            close(frame.getUp().toVector(), pose.up());
            close(frame.getNormal().toVector(), pose.normal());
            var map = pose.toward(PortalPose.of(destination), 1.5);
            var expected = Similarity.between(frame, portal.center(), destination.frame(), destination.center(), 1.5);
            for (double u : new double[]{0.02, 0.31, 0.67}) {
                for (double v : new double[]{0.05, 0.27, 0.83}) {
                    Vec3d local = new Vec3d(2 * u - 1, 2 * v - 1, 0);
                    Vec3d point = pose.point(u, v);
                    close(portal.affine().point(local), pose.affine().point(local));
                    close(portal.affine().point(local), point);
                    close(expected.point(point), map.point(point));
                    assertEquals(portal.containsPoint(point, 1e-9), mask.contains(u, v));
                }
            }
        }
    }

    @Test
    void shortestArcAndDimensionsInterpolateWithoutSnapping() {
        var from = pose(Vec3d.ZERO, 170);
        var to = new PortalPose(Vec3d.UNIT_X, pose(Vec3d.ZERO, -170).rotation(), 2, 4);
        var mid = from.interpolate(to, 0.5);
        close(Vec3d.UNIT_Z.negate(), mid.normal());
        close(new Vec3d(0.5, 0, 0), mid.center());
        assertEquals(3, mid.width());
        assertEquals(3, mid.height());
        assertThrows(IllegalArgumentException.class, () -> from.interpolate(to, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new PortalPose(Vec3d.ZERO, Quaternion.IDENTITY, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new PortalPose(Vec3d.ZERO, new Quaternion(0, 0, 0, 0), 1, 1));
    }

    @Test
    void obliquePickMeasuresWorldDistanceAndRespectsSidesAndMask() {
        var pose = pose(Vec3d.UNIT_X, 32.5);
        Vec3d point = pose.point(0.35, 0.8);
        Vec3d eye = point.add(pose.normal().multiply(2));
        var hit = pose.pick(eye, pose.normal().multiply(-3), 2.01);
        close(point, hit.point());
        assertEquals(2, hit.distance(), 1e-12);
        assertEquals(0.35, hit.u(), 1e-12);
        assertEquals(0.8, hit.v(), 1e-12);
        assertTrue(hit.frontSide());
        assertFalse(pose.pick(point.subtract(pose.normal()), pose.normal(), 5).frontSide());
        assertNull(pose.pick(eye, pose.normal(), 5));
        assertNull(pose.pick(eye, pose.normal().negate(), 1.99));
        assertNull(pose.pick(eye, pose.normal().negate(), 5, (u, v) -> v < 0.5));
        assertNull(pose.pick(eye, pose.up(), 5));
        assertNull(pose.pick(eye, Vec3d.ZERO, 5));
        assertNull(new PortalMotion(pose, pose).crossing(pose.point(0.2, 0.5), pose.point(0.8, 0.5)));
    }

    @Test
    void translatingPlaneCatchesAStationaryActorOnlyInsideTheOpening() {
        var motion = new PortalMotion(pose(Vec3d.UNIT_Z.negate(), 0), pose(Vec3d.UNIT_Z.multiply(3), 0));
        var hit = motion.crossing(Vec3d.ZERO, Vec3d.ZERO);
        assertEquals(0.25, hit.fraction());
        assertTrue(hit.frontSide());
        close(Vec3d.ZERO, hit.point());
        assertNull(motion.crossing(Vec3d.ZERO, Vec3d.ZERO, (u, v) -> false));
        assertNull(motion.crossing(new Vec3d(3, 0, 0), new Vec3d(3, 0, 0)));
        assertNull(new PortalMotion(BASE, BASE).crossing(Vec3d.ZERO, Vec3d.UNIT_X));
    }

    @Test
    void rotatingPlaneFindsBothCrossingsAndSkipsGlancingContact() {
        var motion = new PortalMotion(BASE, pose(Vec3d.ZERO, 180));
        Vec3d from = new Vec3d(-1, 0, 1);
        Vec3d to = new Vec3d(-1, 0, -1);
        var first = motion.crossing(from, to);
        var second = motion.crossing(from, to, (u, v) -> u < 0.5);
        assertTrue(first.fraction() < 0.5 && first.frontSide());
        assertTrue(second.fraction() > 0.5 && !second.frontSide());
        assertEquals(1, first.fraction() + second.fraction(), 1e-9);
        assertEquals(0, first.pose().signedDistance(first.point()), 1e-9);
        assertEquals(0, second.pose().signedDistance(second.point()), 1e-9);
        assertNull(motion.crossing(Vec3d.UNIT_Z, Vec3d.UNIT_Z.negate()));
        assertNull(motion.crossing(Vec3d.ZERO, Vec3d.ZERO));
    }

    @Test
    void briefDoubleCrossingBetweenRegularSamplesIsDetected() {
        double time = 0.37651;
        var motion = new PortalMotion(pose(Vec3d.ZERO, 90 - time * 90), pose(Vec3d.ZERO, 180 - time * 90));
        Vec3d from = new Vec3d(-1e-9, 0, time);
        Vec3d to = new Vec3d(-1e-9, 0, time - 1);
        var hit = motion.crossing(from, to);
        assertTrue(hit.fraction() < time && hit.fraction() > time - 0.0001);
        assertTrue(hit.frontSide());
    }

    @Test
    void transferredVelocityMatchesTheDerivativeOfTravelBetweenMovingFrames() {
        var source = new PortalMotion(pose(Vec3d.UNIT_Z.negate(), -25), pose(Vec3d.UNIT_Z, 60));
        var target = new PortalMotion(pose(Vec3d.UNIT_Y, 170), pose(Vec3d.UNIT_X, -175));
        Vec3d from = new Vec3d(-0.4, 0, 0.5);
        Vec3d to = new Vec3d(-0.8, 0.25, -1);
        var hit = source.crossing(from, to);
        Vec3d velocity = source.transferVelocity(target, hit, to.subtract(from), 1.25);
        double a = hit.fraction() - 1e-5;
        double b = hit.fraction() + 1e-5;
        Vec3d before = source.at(a).toward(target.at(a), 1.25).point(from.lerp(to, a));
        Vec3d after = source.at(b).toward(target.at(b), 1.25).point(from.lerp(to, b));
        close(after.subtract(before).multiply(1 / (b - a)), velocity);
    }
}
