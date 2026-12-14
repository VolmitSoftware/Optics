package art.arcane.optics.stream;

import static org.junit.jupiter.api.Assertions.*;

import art.arcane.optics.math.Vec3d;
import art.arcane.optics.portal.PortalPose;
import art.arcane.optics.shape.ShapeDescriptor;
import art.arcane.optics.stream.ViewStreamMessage.PortalAffine;
import art.arcane.optics.transform.Affine;
import art.arcane.optics.transform.Quaternion;
import org.junit.jupiter.api.Test;

class PortalAffineTest {
    private static PortalPose pose(double x, double yaw) {
        return new PortalPose(new Vec3d(x, 78, 211), Quaternion.axisAngleDegrees(Vec3d.UNIT_Y, yaw), 4, 6);
    }

    @Test
    void rotatingEndpointsKeepTheirOwnPivotsAndTakeIndependentShortestArcs() {
        var start = pose(10_000, 0);
        var end = pose(10_002, 115);
        var exitStart = pose(-650, 0);
        var exitEnd = pose(-660, -130);
        var a = new PortalAffine(7, 12, start.affine(), start.toward(exitStart, 1), ShapeDescriptor.FULL);
        var b = new PortalAffine(7, 13, end.affine(), end.toward(exitEnd, 2), ShapeDescriptor.FULL);
        assertSame(a, a.interpolate(b, 0));
        assertSame(b, a.interpolate(b, 1));
        var mid = a.interpolate(b, 0.5);
        assertEquals(13, mid.sampleRevision());
        var source = start.interpolate(end, 0.5);
        var destination = exitStart.interpolate(exitEnd, 0.5);
        assertEquals(0, source.center().distance(mid.apertureToSource().translation()), 1e-9);
        assertEquals(0, destination.center().distance(mid.sourceToDestination().point(source.center())), 1e-9);
        assertEquals(0, source.normal().distance(mid.apertureToSource().vector(Vec3d.UNIT_Z)), 1e-9);
        assertEquals(0, destination.normal().multiply(1.5).distance(mid.sourceToDestination().vector(source.normal())), 1e-9);
    }

    @Test
    void discreteChangesSnapAndUnrelatedSurfacesCannotBlend() {
        var a = new PortalAffine(7, 12, Affine.IDENTITY, Affine.IDENTITY, ShapeDescriptor.FULL);
        var mirrored = new PortalAffine(7, 13, Affine.scale(-1, 1, 1), Affine.IDENTITY, ShapeDescriptor.FULL);
        var circle = new PortalAffine(7, 14, Affine.IDENTITY, Affine.IDENTITY, ShapeDescriptor.parse("circle"));
        var other = new PortalAffine(8, 12, Affine.IDENTITY, Affine.IDENTITY, ShapeDescriptor.FULL);
        assertSame(mirrored, a.interpolate(mirrored, 0.5));
        assertSame(circle, a.interpolate(circle, 0.5));
        assertThrows(IllegalArgumentException.class, () -> a.interpolate(other, 0.5));
        assertThrows(IllegalArgumentException.class, () -> a.interpolate(a, Double.NaN));
    }
}
