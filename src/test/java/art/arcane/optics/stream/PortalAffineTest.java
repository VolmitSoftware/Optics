package art.arcane.optics.stream;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.SplittableRandom;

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
    void streamedResizesPreserveUniformTravelScaleAndIndependentRotationsAtTheBorder() throws ViewStreamProtocolException {
        var codec = new ViewStreamCodec(List.of());
        var random = new SplittableRandom(270108);
        for (int i = 0; i < 512; i++) {
            double t = random.nextDouble();
            double entryTurn = random.nextDouble(-179, 179);
            double exitTurn = random.nextDouble(-179, 179);
            double newScale = random.nextDouble(0.25, 4);
            var a = pose(29_999_950, 0);
            var b = new PortalPose(a.center().add(Vec3d.UNIT_Y), Quaternion.axisAngleDegrees(Vec3d.UNIT_Y, entryTurn),
                random.nextDouble(1, 12), random.nextDouble(1, 12));
            var x = pose(-29_999_950, 0);
            var y = pose(-29_999_940, exitTurn);
            var start = new PortalAffine(7, i, a.affine(), a.toward(x, 1), ShapeDescriptor.FULL);
            var end = new PortalAffine(7, i + 1, b.affine(), b.toward(y, newScale), ShapeDescriptor.FULL);
            var wire = codec.decodeS2C(codec.encodeS2C(end, i, 0), ViewStreamCapability.ALL).message();
            assertEquals(end, wire);
            var sample = start.interpolate((PortalAffine) wire, t);
            var travel = sample.sourceToDestination();
            Vec3d center = sample.apertureToSource().translation();
            assertEquals(0, x.center().lerp(y.center(), t).distance(travel.point(center)), 1e-7);
            double scale = (1 - t) + t * newScale;
            double angle = Math.toRadians((exitTurn - entryTurn) * t);
            Vec3d expected = new Vec3d(Math.sin(angle), 0, Math.cos(angle)).multiply(scale);
            assertEquals(0, expected.distance(travel.vector(Vec3d.UNIT_Z)), 1e-9);
            assertEquals(scale, travel.vector(Vec3d.UNIT_X).length(), 1e-9);
            assertEquals(scale, travel.vector(Vec3d.UNIT_Y).length(), 1e-9);
            var backwards = end.interpolate(start, 1 - t);
            Vec3d probe = center.add(new Vec3d(1, 2, 3));
            assertEquals(0, backwards.sourceToDestination().point(probe).distance(travel.point(probe)), 1e-7);
        }
    }

    @Test
    void preparedTransitionCanBeSampledOutOfOrderWithoutMovingEitherPivot() {
        var a = pose(120, 0);
        var b = pose(155, -95);
        var x = pose(-900, -100);
        var y = pose(-350, 60);
        var start = new PortalAffine(4, 8, a.affine(), a.toward(x, 1), ShapeDescriptor.FULL);
        var end = new PortalAffine(4, 9, b.affine(), b.toward(y, .5), ShapeDescriptor.FULL);
        var transition = start.interpolation(end);
        for (double t : new double[]{.5, .99, .05, .1, .5, .3}) {
            var step = transition.apply(t);
            var center = step.apertureToSource().translation();
            assertEquals(0, center.distance(a.center().lerp(b.center(), t)), 1e-9);
            assertEquals(0, step.sourceToDestination().point(center).distance(x.center().lerp(y.center(), t)), 1e-9);
            assertEquals(1 - .5 * t, step.sourceToDestination().vector(Vec3d.UNIT_Y).length(), 1e-9);
        }
        assertSame(start, transition.apply(0));
        assertSame(end, transition.apply(1));
        assertThrows(IllegalArgumentException.class, () -> transition.apply(-.1));
        assertThrows(IllegalArgumentException.class, () -> transition.apply(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> transition.apply(1.01));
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
