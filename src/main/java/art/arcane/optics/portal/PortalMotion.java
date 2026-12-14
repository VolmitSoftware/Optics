package art.arcane.optics.portal;

import java.util.Objects;

import art.arcane.optics.math.Vec3d;
import art.arcane.optics.transform.Affine;
import art.arcane.optics.transform.Quaternion;

/** Linear center and size interpolation with shortest-arc rotation over one host time interval. */
public record PortalMotion(PortalPose start, PortalPose end) {
    private static final double DISTANCE_EPSILON = 1e-12;

    public PortalMotion {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
    }

    public PortalPose at(double fraction) {
        return start.interpolate(end, fraction);
    }

    private Quaternion relativeRotation() {
        // At a half-turn the scalar part of the Hamilton product may round to the
        // opposite sign of slerp's dot product. Use exactly the same hemisphere test.
        Quaternion a = start.rotation().normalize();
        Quaternion b = end.rotation().normalize();
        double dot = a.dot(b);
        Quaternion turn = (dot < 0 ? b.negate() : b).multiply(a.conjugate());
        return new Quaternion(turn.x(), turn.y(), turn.z(), Math.abs(dot));
    }

    /** Velocity of the rigid frame at a world point in world units per interval. */
    public Vec3d velocity(Vec3d worldPoint, double fraction) {
        Quaternion turn = relativeRotation();
        Vec3d spin = turn.axis().multiply(turn.angle());
        return end.center().subtract(start.center()).add(spin.cross(worldPoint.subtract(at(fraction).center())));
    }

    /** Transfer motion relative to both moving frames. The travel scale is constant over the interval. */
    public Vec3d transferVelocity(PortalMotion destination, Crossing crossing, Vec3d velocity, double scale) {
        double t = crossing.fraction();
        Affine toward = crossing.pose().toward(destination.at(t), scale);
        Vec3d relative = velocity.subtract(velocity(crossing.point(), t));
        return toward.vector(relative).add(destination.velocity(toward.point(crossing.point()), t));
    }

    public Crossing crossing(Vec3d from, Vec3d to) {
        return crossing(from, to, PortalPose.Mask.FULL);
    }

    /**
     * Earliest crossing inside the moving opening, or null. A rotation can sweep across the
     * same point twice, even if the point starts and ends on the same side of the plane.
     */
    public Crossing crossing(Vec3d from, Vec3d to, PortalPose.Mask mask) {
        Vec3d a = from.subtract(start.center());
        Vec3d b = to.subtract(end.center());
        if (!a.isFinite() || !b.isFinite()) {
            return null;
        }
        Vec3d normal = start.normal();
        if (start.rotation().equals(end.rotation())) {
            double before = a.dot(normal);
            double after = b.dot(normal);
            if (!brackets(before, after) || Math.abs(before - after) <= DISTANCE_EPSILON
                + from.projectionRoundingError(normal) + to.projectionRoundingError(normal)) {
                return null;
            }
            return hit(from, to, mask, before / (before - after), before > after);
        }
        Quaternion turn = relativeRotation();
        Vec3d axis = turn.axis();
        Vec3d tangent = axis.cross(normal);
        Vec3d radial = tangent.cross(axis);
        // Rodrigues' formula projected onto the relative segment. Only the sine and cosine
        // terms curve, so coplanar motion and rotation about the normal require no subdivision.
        Vec3d first = new Vec3d(a.dot(radial), a.dot(tangent), a.dot(normal));
        Vec3d last = new Vec3d(b.dot(radial), b.dot(tangent), b.dot(normal));
        double angle = turn.angle();
        double curvature = angle * angle * Math.max(radius(first), radius(last)) + 2 * angle * radius(last.subtract(first));
        if (!Double.isFinite(curvature)) {
            return null;
        }
        Sweep sweep = new Sweep(this, first, last, angle, from, to, mask);
        Vec3d endNormal = end.normal();
        double after = b.dot(endNormal);
        double tolerance = DISTANCE_EPSILON + from.projectionRoundingError(normal) + to.projectionRoundingError(endNormal);
        if (curvature <= tolerance && Math.abs(first.z() - after) <= tolerance) {
            return null;
        }
        return sweep.search(0, first.z(), 1, after, curvature / 8);
    }

    private static double radius(Vec3d value) {
        return Math.hypot(value.x(), value.y());
    }

    private static boolean brackets(double a, double b) {
        return a != b && (a <= 0 && b >= 0 || b <= 0 && a >= 0);
    }

    private Crossing hit(Vec3d from, Vec3d to, PortalPose.Mask mask, double t, boolean frontSide) {
        PortalPose pose = at(t);
        PortalPose.Hit hit = pose.hit(from.lerp(to, t), from.distance(to) * t, frontSide, mask);
        return hit == null ? null : new Crossing(pose, hit.point(), hit.u(), hit.v(), t, frontSide);
    }

    public record Crossing(PortalPose pose, Vec3d point, double u, double v, double fraction, boolean frontSide) {}

    private record Sweep(PortalMotion motion, Vec3d first, Vec3d last, double angle, Vec3d from, Vec3d to, PortalPose.Mask mask) {
        private double distance(double t) {
            Vec3d p = first.lerp(last, t);
            return p.z() + p.x() * (Math.cos(angle * t) - 1) + p.y() * Math.sin(angle * t);
        }

        private double slope(double t) {
            Vec3d p = first.lerp(last, t);
            Vec3d d = last.subtract(first);
            double sin = Math.sin(angle * t);
            double cos = Math.cos(angle * t);
            return d.z() + d.x() * (cos - 1) + d.y() * sin + angle * (p.y() * cos - p.x() * sin);
        }

        // The largest deviation from a chord of length h is h² max|distance''| / 8.
        // Search earlier intervals first and continue past crossings rejected by the mask.
        private Crossing search(double lo, double a, double hi, double b, double error) {
            boolean bracket = brackets(a, b);
            if (!bracket && Math.min(Math.abs(a), Math.abs(b)) > error) {
                return null;
            }
            if (error <= DISTANCE_EPSILON || hi - lo < 1e-12 || Math.abs(a - b) > 4 * error) {
                if (!bracket || a == 0 && lo != 0) {
                    return null;
                }
                // A transverse root exactly at a subdivision boundary is a crossing even
                // when a second root in the next interval restores the original side.
                if (b == 0 && hi < 1 && Math.abs(slope(hi)) <= DISTANCE_EPSILON
                    && !brackets(a, distance(hi + Math.min(hi - lo, 1 - hi)))) {
                    return null;
                }
                double t = root(lo, a, hi, b);
                return motion.hit(from, to, mask, t, a > b);
            }
            double mid = (lo + hi) * 0.5;
            double value = distance(mid);
            Crossing firstHit = search(lo, a, mid, value, error * 0.25);
            return firstHit != null ? firstHit : search(mid, value, hi, b, error * 0.25);
        }

        private double root(double lo, double a, double hi, double b) {
            if (a == 0 || b == 0) {
                return a == 0 ? lo : hi;
            }
            if (angle == 0) {
                return lo + (hi - lo) * a / (a - b);
            }
            while (hi - lo > 1e-12) {
                double mid = (lo + hi) * 0.5;
                double value = distance(mid);
                if (value == 0) {
                    return mid;
                }
                if ((value < 0) == (a < 0)) {
                    lo = mid;
                } else {
                    hi = mid;
                }
            }
            return (lo + hi) * 0.5;
        }
    }
}
