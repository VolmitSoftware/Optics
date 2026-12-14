package art.arcane.optics.portal;

import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.aperture.AperturePolygon;
import art.arcane.optics.frame.Frame;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.shape.PlaneShape;
import art.arcane.optics.shape.PlaneTransform;
import art.arcane.optics.transform.Affine;
import art.arcane.optics.transform.Quaternion;

/**
 * A portal centered on its plane, with full dimensions in world units. Rotation maps +Z to
 * the normal and +Y to up. As in {@link Frame}, right is normal cross up (local -X).
 * Aperture coordinates run from zero to one along right and up, independent of viewing side.
 */
public record PortalPose(Vec3d center, Quaternion rotation, double width, double height) {
    public PortalPose {
        if (!center.isFinite() || !(width > 0 && height > 0) || !Double.isFinite(width) || !Double.isFinite(height)) {
            throw new IllegalArgumentException("A portal needs a finite center and finite positive dimensions");
        }
        double length = rotation.lengthSquared();
        if (!(length > 0) || !Double.isFinite(length)) {
            throw new IllegalArgumentException("A portal needs a finite nonzero rotation");
        }
        if (Math.abs(length - 1) > 1e-15) {
            rotation = rotation.normalize();
        }
    }

    public static PortalPose of(Vec3d center, Frame frame, double width, double height) {
        return new PortalPose(center, Quaternion.lookAlong(frame.getNormal().toVector(), frame.getUp().toVector()), width, height);
    }

    public static PortalPose of(PortalDefinition portal) {
        return of(portal.center(), portal.frame(), portal.frameWidth(), portal.frameHeight());
    }

    public static PortalPose of(ApertureDescriptor aperture) {
        int columns = aperture.apertureWidth();
        int rows = aperture.apertureHeight();
        Vec3d center = AperturePolygon.from(aperture).point(columns * 0.5, rows * 0.5);
        return (aperture.frameQuarterTurns() & 1) == 0 ? of(center, aperture.frame(), columns, rows)
            : of(center, aperture.frame(), rows, columns);
    }

    public Vec3d normal() {
        return rotation.rotate(Vec3d.UNIT_Z);
    }

    public Vec3d up() {
        return rotation.rotate(Vec3d.UNIT_Y);
    }

    public Vec3d right() {
        return rotation.rotate(Vec3d.UNIT_X).negate();
    }

    public double signedDistance(Vec3d point) {
        return normal().dot(point.subtract(center));
    }

    public double u(Vec3d point) {
        return 0.5 + right().dot(point.subtract(center)) / width;
    }

    public double v(Vec3d point) {
        return 0.5 + up().dot(point.subtract(center)) / height;
    }

    public Vec3d point(double u, double v) {
        return center.add(rotation.rotate(new Vec3d((0.5 - u) * width, (v - 0.5) * height, 0)));
    }

    /** Matches {@link PortalDefinition#affine()} with plane coordinates in [-1, 1]. */
    public Affine affine() {
        return Affine.trs(center, rotation, new Vec3d(-0.5 * width, 0.5 * height, 1));
    }

    /** Maps the source frame to the destination frame with an explicit uniform travel scale. */
    public Affine toward(PortalPose destination, double scale) {
        if (!(scale > 0) || !Double.isFinite(scale)) {
            throw new IllegalArgumentException("Travel scale must be finite and positive");
        }
        Quaternion turn = destination.rotation.multiply(rotation.conjugate());
        return Affine.trs(destination.center, turn, new Vec3d(scale, scale, scale)).compose(Affine.translation(center.negate()));
    }

    public PortalPose interpolate(PortalPose end, double t) {
        if (!(t >= 0 && t <= 1)) {
            throw new IllegalArgumentException("Pose fraction must be in [0, 1]");
        }
        if (t == 0 || this == end) {
            return this;
        }
        return t == 1 ? end : new PortalPose(center.lerp(end.center, t), rotation.slerp(end.rotation, t),
            width + (end.width - width) * t, height + (end.height - height) * t);
    }

    public Hit pick(Vec3d origin, Vec3d direction, double maxDistance) {
        return pick(origin, direction, maxDistance, Mask.FULL);
    }

    /** Returns the nearest forward intersection on either side, or null. Distance is in world units. */
    public Hit pick(Vec3d origin, Vec3d direction, double maxDistance, Mask mask) {
        Vec3d normal = normal();
        Vec3d ray = direction.normalize();
        double speed = ray.dot(normal);
        if (!(Math.abs(speed) > 1e-14)) {
            return null;
        }
        double distance = center.subtract(origin).dot(normal) / speed;
        if (!(distance >= 0 && distance <= maxDistance)) {
            return null;
        }
        return hit(origin.add(ray.multiply(distance)), distance, speed < 0, mask);
    }

    Hit hit(Vec3d point, double distance, boolean frontSide, Mask mask) {
        Vec3d local = rotation.conjugate().rotate(point.subtract(center));
        double u = 0.5 - local.x() / width;
        double v = 0.5 + local.y() / height;
        return u >= 0 && u <= 1 && v >= 0 && v <= 1 && mask.contains(u, v)
            ? new Hit(point, u, v, distance, frontSide) : null;
    }

    public record Hit(Vec3d point, double u, double v, double distance, boolean frontSide) {}

    @FunctionalInterface
    public interface Mask {
        Mask FULL = (u, v) -> true;

        boolean contains(double u, double v);

        /** Reuses the original cell mask and analytic shape even when the pose moves or resizes. */
        static Mask of(ApertureDescriptor aperture) {
            PlaneTransform frame = aperture.frameOrientation();
            PlaneShape shape = aperture.shape().isFull() ? null : aperture.planeShape();
            return (u, v) -> {
                double column = (0.5 + frame.a() * (u - 0.5) + frame.b() * (v - 0.5)) * aperture.apertureWidth();
                double row = (0.5 + frame.c() * (u - 0.5) + frame.d() * (v - 0.5)) * aperture.apertureHeight();
                return column >= 0 && row >= 0 && aperture.apertureOpen((int) column, (int) row)
                    && (shape == null || shape.contains(column, row));
            };
        }
    }
}
