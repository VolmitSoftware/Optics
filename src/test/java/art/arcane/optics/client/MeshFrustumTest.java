package art.arcane.optics.client;

import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.aperture.AperturePolygon;
import art.arcane.optics.frame.Frame;
import art.arcane.optics.frame.OpticTransform;
import art.arcane.optics.math.BlockBox;
import art.arcane.optics.math.Face;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.portal.PortalPose;
import art.arcane.optics.shape.ShapeDescriptor;
import art.arcane.optics.stream.ViewStreamMessage.PortalAffine;
import art.arcane.optics.transform.Affine;
import art.arcane.optics.transform.Quaternion;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MeshFrustumTest {
    @Test
    void offCenterDoorPlanesUseTheSamePivotAsTheRenderedAperture() {
        for (Face face : Face.values()) {
            for (double offset : new double[]{-.5, -.375, 0, .375, .5}) {
                for (int turns = 0; turns < 4; turns++) {
                    var g = new ApertureDescriptor(-17, 63, -33, face.ordinal(), true, turns, false, 3, 6,
                        new long[]{262143}, ShapeDescriptor.FULL, 0, 0, 1, 96, 0, 0, 0, 0, 0, 0, 0, offset, 0, 1, List.of());
                    assertEquals(AperturePolygon.from(g).point(1.5, 3), g.planeCenter());
                }
            }
        }
    }

    @Test
    void obliqueRaysReachTheSameSectionsFromEitherEndOfARotatedLink() {
        int checked = 0;
        for (Face face : Face.values()) {
            for (boolean front : new boolean[] {true, false}) {
                ApertureDescriptor g = opening(face, front, -17);
                var base = PortalPose.of(g);
                var eye = base.center().add(base.normal().multiply(front ? 8 : -8)).add(base.right().multiply(5));
                Vec3d anchor = new Vec3d(102, 65, -427);
                var frame = Frame.canonical(Face.S);
                var grid = OpticTransform.between(frame, anchor, g.frame(), base.center());
                for (int yaw = -45; yaw <= 45; yaw += 15) {
                    for (int pitch = -45; pitch <= 45; pitch += 15) {
                        var rotation = Quaternion.axisAngleDegrees(Vec3d.UNIT_Y, yaw)
                            .multiply(Quaternion.axisAngleDegrees(Vec3d.UNIT_X, pitch));
                        var exit = new PortalPose(anchor, rotation, 4, 4);
                        var sample = new PortalAffine(1, 1, base.affine(), base.toward(exit, 1), g.shape());
                        checked += exercise(g, grid, sample, eye);
                    }
                }
            }
        }
        assertTrue(checked > 28_000);
    }

    @Test
    void reflectionScaleAndShearNearTheWorldBorderKeepEveryInBoundsRay() {
        int checked = 0;
        for (int border : new int[] {-29_999_000, 29_999_000}) {
            var g = opening(Face.S, true, border);
            var center = PortalPose.of(g).center();
            var frame = new PortalPose(new Vec3d(-37.25, 90.01, 911.5),
                Quaternion.axisAngleDegrees(Vec3d.UNIT_X, 91), 8, 2);
            var aperture = frame.affine().compose(Affine.shear(.2, 0, -.35, 0, 0, 0));
            for (double scale : new double[]{.125, .5, 1, 4, 16}) {
                var destination = new PortalPose(center, Quaternion.axisAngleDegrees(Vec3d.UNIT_Y, 32), 4, 4);
                var reflected = Affine.about(center, Affine.scale(-1, 1, 1));
                var pose = new PortalAffine(1, 1, aperture, reflected.compose(frame.toward(destination, scale)), g.shape());
                for (double distance : new double[]{0, .001, .051, 1, 12, 40}) {
                    Vec3d eye = frame.center().add(frame.normal().multiply(distance)).add(frame.right().multiply(-1.5));
                    checked += exercise(g, OpticTransform.IDENTITY, pose, eye);
                }
            }
        }
        assertTrue(checked > 1_000);
    }

    @Test
    void aStationaryEyeReplansWhenOnlyTheExitMoves() {
        var eye = Vec3d.UNIT_Z;
        var a = new PortalAffine(1, 1, Affine.IDENTITY, Affine.IDENTITY, ShapeDescriptor.FULL);
        var b = new PortalAffine(1, 2, Affine.IDENTITY, Affine.translation(2, 0, 0), ShapeDescriptor.FULL);
        assertTrue(MeshFrustum.changed(eye, eye, a, b, 2));
        assertTrue(MeshFrustum.changed(eye, eye, a, null, 1));
        assertFalse(MeshFrustum.changed(eye, eye, a, a, 1000));
        var g = opening(Face.S, true, 0);
        assertEquals(List.of(), MeshFrustum.visible(g, BlockBox.EMPTY, eye, b, OpticTransform.IDENTITY));
        assertEquals(MeshPlan.visible(g, eye), MeshFrustum.visible(g, MeshPlan.bounds(g), eye, null, OpticTransform.IDENTITY));
    }

    private static int exercise(ApertureDescriptor g, OpticTransform grid, PortalAffine pose, Vec3d eye) {
        var bounds = MeshPlan.bounds(g);
        var sections = MeshFrustum.visible(g, bounds, eye, pose, grid);
        Set<MeshPlan.Coordinate> selected = new HashSet<>();
        double last = -1;
        for (var section : sections) {
            assertTrue(selected.add(section.coordinate()));
            assertTrue(section.distance() >= last);
            last = section.distance();
        }
        int checked = 0;
        for (int u = -1; u <= 1; u++) {
            for (int v = -1; v <= 1; v++) {
                Vec3d edge = pose.apertureToSource().point(new Vec3d(u, v, 0));
                for (double t : new double[]{1.001, 1.5, 2.5, 4, 6, 7.75}) {
                    Vec3d point = grid.point(pose.sourceToDestination().point(eye.lerp(edge, t)));
                    if (bounds.contains(point.blockX(), point.blockY(), point.blockZ())) {
                        var key = new MeshPlan.Coordinate(point.blockX() >> 4, point.blockY() >> 4, point.blockZ() >> 4);
                        assertTrue(selected.contains(key), () -> "Missing " + key + " at " + point + " for " + pose);
                        checked++;
                    }
                }
            }
        }
        return checked;
    }

    private static ApertureDescriptor opening(Face face, boolean front, int x) {
        return new ApertureDescriptor(x, 63, -33, face.ordinal(), front, 0, false, 4, 4,
            new long[]{65535}, ShapeDescriptor.FULL, 0, 0, 1, 96, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, List.of());
    }
}
