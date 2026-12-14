package art.arcane.optics.portal;

import java.util.SplittableRandom;

import art.arcane.optics.frame.Frame;
import art.arcane.optics.math.Face;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.transform.Quaternion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PortalMotionPropertyTest {
    private static final Vec3d BORDER = new Vec3d(29_999_960.2, 91.1, -29_999_970.4);

    private static Vec3d vector(SplittableRandom random) {
        return new Vec3d(random.nextDouble(-1, 1), random.nextDouble(-1, 1), random.nextDouble(-1, 1));
    }

    private static Quaternion turn(SplittableRandom random) {
        return Quaternion.axisAngle(vector(random), random.nextDouble(-Math.PI, Math.PI));
    }

    @Test
    void halfTurnsUseTheSameArcForThePlaneTheVisiblePoseAndTheVelocity() {
        var random = new SplittableRandom(450489);
        for (int i = 0; i < 512; i++) {
            Quaternion first = turn(random);
            Quaternion last = Quaternion.axisAngle(vector(random), Math.PI).multiply(first);
            var motion = new PortalMotion(new PortalPose(Vec3d.ZERO, first, 8, 8), new PortalPose(Vec3d.ZERO, last, 8, 8));
            Vec3d from = vector(random);
            Vec3d to = vector(random);
            var hit = motion.crossing(from, to);
            if (hit != null) {
                assertEquals(0, hit.pose().signedDistance(hit.point()), 1e-9, "sweep " + i);
            }
            // Track an off-axis material point independently of the analytic angular velocity.
            double t = random.nextDouble(0.1, 0.9);
            double h = 1e-5;
            Vec3d before = motion.at(t - h).point(0.25, 0.8);
            Vec3d after = motion.at(t + h).point(0.25, 0.8);
            Vec3d expected = after.subtract(before).multiply(0.5 / h);
            Vec3d actual = motion.velocity(motion.at(t).point(0.25, 0.8), t);
            assertEquals(0, expected.distance(actual), 1e-7, "spin " + i);
        }
    }

    @Test
    void velocityThroughTwoMovingFramesMatchesTheTrajectoryAndRoundTrips() {
        var random = new SplittableRandom(685617);
        for (int i = 0; i < 512; i++) {
            PortalMotion source = motion(random);
            PortalMotion target = motion(random);
            double scale = random.nextDouble(0.25, 4);
            double t = random.nextDouble(0.1, 0.9);
            var pose = source.at(t);
            double u = random.nextDouble();
            double v = random.nextDouble();
            Vec3d point = pose.point(u, v);
            var hit = new PortalMotion.Crossing(pose, point, u, v, t, true);
            Vec3d velocity = vector(random);
            Vec3d mapped = source.transferVelocity(target, hit, velocity, scale);
            // Differentiate the same trajectory independently in the two local bases.
            double h = 1e-5;
            Vec3d before = mappedPoint(source, target, point.subtract(velocity.multiply(h)), t - h, scale);
            Vec3d after = mappedPoint(source, target, point.add(velocity.multiply(h)), t + h, scale);
            assertEquals(0, after.subtract(before).multiply(0.5 / h).distance(mapped), 1e-7, "trajectory " + i);
            var exit = target.at(t);
            Vec3d placed = mappedPoint(source, target, point, t, scale);
            var back = new PortalMotion.Crossing(exit, placed, exit.u(placed), exit.v(placed), t, false);
            assertEquals(0, target.transferVelocity(source, back, mapped, 1 / scale).distance(velocity), 1e-10, "round trip " + i);
        }
    }

    private static PortalMotion motion(SplittableRandom random) {
        Vec3d start = vector(random).multiply(16);
        return new PortalMotion(new PortalPose(start, turn(random), 4, 6),
            new PortalPose(start.add(vector(random)), turn(random), 4, 6));
    }

    private static Vec3d mappedPoint(PortalMotion source, PortalMotion target, Vec3d position, double t, double scale) {
        var from = source.at(t);
        var to = target.at(t);
        Vec3d p = position.subtract(from.center()).multiply(scale);
        return to.center().add(to.right().multiply(p.dot(from.right()))).add(to.up().multiply(p.dot(from.up())))
            .add(to.normal().multiply(p.dot(from.normal())));
    }

    @Test
    void slidingAcrossThePlaneAtTheWorldBorderDoesNotTriggerTravel() {
        var random = new SplittableRandom(20261214);
        for (int i = 0; i < 512; i++) {
            PortalPose pose = new PortalPose(BORDER, turn(random), 6, 4);
            PortalMotion motion = new PortalMotion(pose, pose);
            var from = pose.point(0.1, 0.25);
            var to = pose.point(0.9, 0.75);
            assertNull(motion.crossing(from, to), "coplanar " + i);
            Vec3d step = pose.normal().multiply(1e-6);
            var crossing = motion.crossing(from.add(step), to.subtract(step));
            assertNotNull(crossing);
            assertTrue(crossing.frontSide());
            assertEquals(0.5, crossing.fraction(), 0.003);
        }
        // Precision in X and Z must not swallow a vertical crossing measured entirely in Y.
        var floor = PortalPose.of(BORDER, Frame.canonical(Face.U), 2, 2);
        var step = Vec3d.UNIT_Y.multiply(1e-10);
        assertNotNull(new PortalMotion(floor, floor).crossing(BORDER.add(step), BORDER.subtract(step)));
    }

    @Test
    void anExactMidpointRootSurvivesASecondCrossingInTheNeighboringInterval() {
        var first = new PortalPose(Vec3d.ZERO, Quaternion.IDENTITY, 2, 2);
        var last = new PortalPose(Vec3d.ZERO, Quaternion.axisAngleDegrees(Vec3d.UNIT_Y, 150), 2, 2);
        Vec3d from = Vec3d.UNIT_Z.multiply(0.5);
        // d(t) = (0.5 - t) cos(150° t). First the actor crosses the center, then the plane sweeps back.
        var forward = new PortalMotion(first, last).crossing(from, from.negate());
        var reverse = new PortalMotion(last, first).crossing(from.negate(), from);
        assertEquals(0.5, forward.fraction(), 1e-12);
        assertEquals(0.4, reverse.fraction(), 1e-12);
        assertTrue(forward.frontSide());
        assertTrue(reverse.frontSide());
    }

    @Test
    void rotatingSweepAgreesWithAnIndependentSignedDistanceScanInBothDirections() {
        var random = new SplittableRandom(109038);
        int multiple = 0;
        for (int i = 0; i < 1200; i++) {
            double yaw = random.nextDouble(-Math.PI, Math.PI);
            double turn = random.nextDouble(-Math.PI, Math.PI);
            var center = vector(random).multiply(30);
            var next = center.add(vector(random));
            var a = vector(random);
            var b = vector(random);
            var first = new PortalPose(center, Quaternion.axisAngle(Vec3d.UNIT_Y, yaw), 4, 4);
            var last = new PortalPose(next, Quaternion.axisAngle(Vec3d.UNIT_Y, yaw + turn), 4, 4);
            var forward = new PortalMotion(first, last).crossing(center.add(a), next.add(b));
            var reverse = new PortalMotion(last, first).crossing(next.add(b), center.add(a));
            Scan oracle = new Scan(a, b, yaw, turn);
            double entry = oracle.firstRoot(0, 1);
            double exit = oracle.firstRoot(1, 0);
            if (Double.isNaN(entry)) {
                assertNull(forward, "forward " + i);
                assertNull(reverse, "reverse " + i);
                continue;
            }
            if (exit - entry > 1e-6) {
                multiple++;
            }
            assertEquals(entry, forward.fraction(), 1e-9, "forward " + i);
            assertEquals(1 - exit, reverse.fraction(), 1e-9, "reverse " + i);
            assertEquals(oracle.distance(0) > 0, forward.frontSide());
            assertEquals(oracle.distance(1) > 0, reverse.frontSide());
        }
        assertTrue(multiple > 30);
    }

    /** Yaw-only closed form sampled in time, independent of quaternion and adaptive sweep code. */
    private record Scan(Vec3d a, Vec3d b, double yaw, double turn) {
        double distance(double t) {
            double angle = yaw + turn * t;
            return ((1 - t) * a.x() + t * b.x()) * Math.sin(angle)
                + ((1 - t) * a.z() + t * b.z()) * Math.cos(angle);
        }

        double firstRoot(double start, double end) {
            boolean side = distance(start) > 0;
            double lo = start;
            for (int i = 1; i <= 512; i++) {
                double hi = start + (end - start) * i / 512;
                if ((distance(hi) > 0) != side) {
                    for (int j = 0; j < 42; j++) {
                        double mid = (lo + hi) * 0.5;
                        if ((distance(mid) > 0) == side) {
                            lo = mid;
                        } else {
                            hi = mid;
                        }
                    }
                    return (lo + hi) * 0.5;
                }
                lo = hi;
            }
            return Double.NaN;
        }
    }
}
