package art.arcane.optics.aperture;

import art.arcane.optics.frame.Frame;
import art.arcane.optics.math.Face;
import art.arcane.optics.math.Vec3d;

/**
 * Coordinates across the bounding rectangle of an aperture on its plane: {@code point(u, v) = corner + u * u() + v * v()}
 * for {@code u, v} in {@code [0, 1]}. {@code v} runs along the aperture frame's up, {@code u} to the right of a viewer on
 * the side the aperture serves.
 */
public record ApertureUvFrame(Vec3d corner, Vec3d u, Vec3d v) {
    public static ApertureUvFrame of(ApertureDescriptor geometry) {
        AperturePolygon polygon = AperturePolygon.from(geometry);
        Frame frame = geometry.frame();
        Face up = frame.getUp();
        Face right = geometry.frontSide() ? frame.getRight().reverse() : frame.getRight();
        Vec3d[] corners = {polygon.point(0, 0), polygon.point(geometry.apertureWidth(), 0), polygon.point(0, geometry.apertureHeight()),
            polygon.point(geometry.apertureWidth(), geometry.apertureHeight())};
        double minU = Double.POSITIVE_INFINITY;
        double maxU = Double.NEGATIVE_INFINITY;
        double minV = Double.POSITIVE_INFINITY;
        double maxV = Double.NEGATIVE_INFINITY;
        for (Vec3d point : corners) {
            minU = Math.min(minU, component(point, right));
            maxU = Math.max(maxU, component(point, right));
            minV = Math.min(minV, component(point, up));
            maxV = Math.max(maxV, component(point, up));
        }
        Vec3d corner = corners[0];
        for (Vec3d point : corners) {
            if (component(point, right) == minU && component(point, up) == minV) {
                corner = point;
            }
        }
        double width = maxU - minU;
        double height = maxV - minV;
        return new ApertureUvFrame(corner, new Vec3d(right.x() * width, right.y() * width, right.z() * width),
            new Vec3d(up.x() * height, up.y() * height, up.z() * height));
    }

    public Vec3d point(double s, double t) {
        return new Vec3d(corner.x() + s * u.x() + t * v.x(), corner.y() + s * u.y() + t * v.y(), corner.z() + s * u.z() + t * v.z());
    }

    /** The {@code (u, v)} of a point on the aperture plane. */
    public double[] uv(Vec3d point) {
        double x = point.x() - corner.x();
        double y = point.y() - corner.y();
        double z = point.z() - corner.z();
        return new double[]{(x * u.x() + y * u.y() + z * u.z()) / lengthSquared(u), (x * v.x() + y * v.y() + z * v.z()) / lengthSquared(v)};
    }

    /** The same frame with its corner relative to {@code (x, y, z)}, such as the origin an aperture mesh is built around. */
    public ApertureUvFrame relativeTo(double x, double y, double z) {
        return new ApertureUvFrame(new Vec3d(corner.x() - x, corner.y() - y, corner.z() - z), u, v);
    }

    public double width() {
        return Math.sqrt(lengthSquared(u));
    }

    public double height() {
        return Math.sqrt(lengthSquared(v));
    }

    private static double component(Vec3d point, Face direction) {
        return point.x() * direction.x() + point.y() * direction.y() + point.z() * direction.z();
    }

    private static double lengthSquared(Vec3d vector) {
        return vector.x() * vector.x() + vector.y() * vector.y() + vector.z() * vector.z();
    }
}
