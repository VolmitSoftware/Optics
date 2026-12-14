package art.arcane.optics.portal;

import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;

import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.frame.Frame;
import art.arcane.optics.interaction.ViewPick;
import art.arcane.optics.math.Face;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.shape.FitMode;
import art.arcane.optics.shape.ShapeDescriptor;
import art.arcane.optics.shape.Shapes;
import art.arcane.optics.stream.ViewStreamMessage.PortalAffine;
import art.arcane.optics.transform.Affine;
import art.arcane.optics.transform.Quaternion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PortalPosePickPropertyTest {
    private static final int COLUMNS = 7;
    private static final int ROWS = 4;

    @Test
    void nearParallelInteractionRaysAtTheBorderOnlyEnterOnAGenuineSideChange() {
        var random = new SplittableRandom(630843);
        var portal = PortalFixtures.wall(Face.N, 0, 0, 0, 4, 4);
        var template = ApertureDescriptor.fromPortal(portal.source(true, 16)).orElseThrow();
        var opening = ViewPick.Opening.readOnly(portal.id(), 1, template);
        for (int i = 0; i < 512; i++) {
            var yaw = Quaternion.axisAngle(Vec3d.UNIT_Y, random.nextDouble(-Math.PI, Math.PI));
            var pose = new PortalPose(new Vec3d(29_999_960, 72, -29_999_960), yaw, 4, 4);
            var view = opening.withAffine(new PortalAffine(1, i, pose.affine(), Affine.IDENTITY, ShapeDescriptor.FULL));
            Vec3d a = pose.point(0.25, 0.25);
            Vec3d b = pose.point(0.75, 0.75);
            assertFalse(Double.isFinite(view.crossingFraction(a, b)), "coplanar ray " + i);
            Vec3d offset = pose.normal().multiply(1e-6);
            assertEquals(0.5, view.crossingFraction(a.add(offset), b.subtract(offset)), 0.003, "grazing ray " + i);
        }
    }

    @Test
    void raySelectionCrossingAndInteractionShareTheRotatedCellMaskAndAnalyticRing() {
        var random = new SplittableRandom(82131);
        int open = 0;
        for (Face face : Face.values()) {
            for (int turns = 0; turns < 4; turns++) {
                for (FitMode fit : FitMode.values()) {
                    boolean front = random.nextBoolean();
                    var shape = ShapeDescriptor.of(Shapes.ring(1, 0.38), fit);
                    boolean[] cells = new boolean[COLUMNS * ROWS];
                    for (int i = 0; i < cells.length; i++) {
                        cells[i] = random.nextDouble() > 0.25;
                    }
                    var template = new ApertureDescriptor(0, 0, 0, face.ordinal(), front, turns, false, COLUMNS, ROWS,
                        ApertureDescriptor.apertureMask(COLUMNS, ROWS, cells), shape, 0, 0, 1, 12, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, List.of());
                    var mask = PortalPose.Mask.of(template);
                    double yaw = random.nextDouble(-Math.PI, Math.PI);
                    Vec3d center = new Vec3d(-29_999_900, 63, 29_999_900);
                    var pose = new PortalPose(center, Quaternion.axisAngle(Vec3d.UNIT_Y, yaw), 3.25, 5.5);
                    var motion = new PortalMotion(pose, pose);
                    var sample = new PortalAffine(1, 2, pose.affine(), Affine.IDENTITY, shape);
                    var opening = ViewPick.Opening.readOnly(new UUID(0, 1), 2, template).withAffine(sample);
                    // Construct rays from a known point on the plane using a separate yaw basis.
                    Vec3d right = new Vec3d(-Math.cos(yaw), 0, Math.sin(yaw));
                    Vec3d normal = new Vec3d(Math.sin(yaw), 0, Math.cos(yaw));
                    for (int j = 0; j < 80; j++) {
                        double u = random.nextDouble(-0.1, 1.1);
                        double v = random.nextDouble(-0.1, 1.1);
                        boolean expected = open(cells, template.frame(), fit, u, v);
                        Vec3d point = center.add(right.multiply((u - 0.5) * 3.25)).add(Vec3d.UNIT_Y.multiply((v - 0.5) * 5.5));
                        Vec3d offset = normal.multiply(front ? 2 : -2).add(right.multiply(0.75));
                        Vec3d eye = point.add(offset);
                        Vec3d end = point.subtract(offset.multiply(2));
                        var ray = pose.pick(eye, offset.multiply(-3), 4, mask);
                        var crossing = motion.crossing(eye, end, mask);
                        double fraction = opening.crossingFraction(eye, end);
                        assertEquals(expected, ray != null);
                        assertEquals(expected, crossing != null);
                        assertEquals(expected, Double.isFinite(fraction));
                        assertFalse(Double.isFinite(opening.crossingFraction(end, eye)));
                        if (expected) {
                            open++;
                            assertEquals(front, ray.frontSide());
                            assertEquals(front, crossing.frontSide());
                            assertEquals(u, ray.u(), 1e-8);
                            assertEquals(v, ray.v(), 1e-8);
                            assertEquals(offset.length(), ray.distance(), 1e-8);
                            assertEquals(1.0 / 3, fraction, 1e-8);
                            assertEquals(fraction, crossing.fraction(), 1e-8);
                            assertNull(pose.pick(eye, offset.negate(), offset.length() - 0.001, mask));
                        }
                    }
                }
            }
        }
        assertTrue(open > 1000);
    }

    // Map the painted cell rectangle and evaluate the ring equation without PlaneShape.
    private static boolean open(boolean[] cells, Frame frame, FitMode fit, double u, double v) {
        if (u < 0 || v < 0 || u > 1 || v > 1) {
            return false;
        }
        boolean swapped = frame.getRight().axisIndex() != Frame.canonical(frame.getNormal()).getRight().axisIndex();
        double x = frame.getRight().sign() > 0 ? u : 1 - u;
        double y = frame.getUp().sign() > 0 ? v : 1 - v;
        double column = (swapped ? y : x) * COLUMNS;
        double row = (swapped ? x : y) * ROWS;
        double du = (2 * column - COLUMNS) / (fit == FitMode.CONTAIN ? ROWS : COLUMNS);
        double dv = (2 * row - ROWS) / (fit == FitMode.COVER ? COLUMNS : ROWS);
        double r = Math.hypot(du, dv);
        return cells[(int) row * COLUMNS + (int) column] && r >= 0.38 && r <= 1;
    }
}
