package art.arcane.optics.interaction;

import java.util.Objects;
import java.util.UUID;

import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.frame.Similarity;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.portal.PortalPose;
import art.arcane.optics.stream.ViewStreamMessage;
import art.arcane.optics.transform.Affine;

/** A single hop. A captured miss must never be retried behind the source opening. */
public record ViewPick<R, H>(Outcome outcome, Opening<R> opening, Vec3d entry, Vec3d look, H hit) {
    public enum Outcome { LOCAL, HIT, EMPTY, READ_ONLY, UNAVAILABLE }

    public record Opening<R>(UUID id, long revision, ApertureDescriptor surface, Similarity transform, R route,
                             Affine apertureToSource, Affine sourceToDestination) {
        public Opening(UUID id, long revision, ApertureDescriptor surface, Similarity transform, R route) {
            this(id, revision, surface, transform, route, null, null);
        }

        public Opening {
            Objects.requireNonNull(id);
            Objects.requireNonNull(surface);
            if ((apertureToSource == null) != (sourceToDestination == null)) {
                throw new IllegalArgumentException("An affine opening needs both plane and travel transforms");
            }
            if (route != null && sourceToDestination == null) {
                Objects.requireNonNull(transform);
            }
        }

        /** Retain the stable route identity and revision as the aperture animates. */
        public Opening<R> withAffine(ViewStreamMessage.PortalAffine sample) {
            if (sample == null) {
                return this;
            }
            ApertureDescriptor shape = surface.shape().equals(sample.shape()) ? surface : surface.withShape(sample.shape());
            return new Opening<>(id, revision, shape, transform, route, sample.apertureToSource(), sample.sourceToDestination());
        }

        public Vec3d targetPoint(Vec3d point) {
            return sourceToDestination == null ? transform.point(point) : sourceToDestination.point(point);
        }

        public Vec3d targetLook(Vec3d look) {
            return sourceToDestination == null ? transform.direction(look) : sourceToDestination.vector(look).normalize();
        }

        private double scale(Vec3d direction) {
            return sourceToDestination == null ? transform.scale() : sourceToDestination.vector(direction).length();
        }

        public double crossingFraction(Vec3d from, Vec3d to) {
            if (apertureToSource == null) {
                return surface.crossingFraction(from, to);
            }
            Affine inverse = apertureToSource.inverse();
            // Subtract the plane origin before rotation to preserve grazing angles at large coordinates.
            Vec3d center = apertureToSource.translation();
            Vec3d a = inverse.vector(from.subtract(center));
            Vec3d b = inverse.vector(to.subtract(center));
            double side = surface.frontSide() ? 1 : -1;
            if (!(side * a.z() > 0 && side * b.z() <= 0)) {
                return Double.POSITIVE_INFINITY;
            }
            Vec3d normal = new Vec3d(inverse.element(2, 0), inverse.element(2, 1), inverse.element(2, 2));
            if (Math.abs(a.z() - b.z()) <= 1e-12 * normal.length()
                + from.projectionRoundingError(normal) + to.projectionRoundingError(normal)) {
                return Double.POSITIVE_INFINITY;
            }
            double fraction = a.z() / (a.z() - b.z());
            Vec3d local = a.lerp(b, fraction);
            return PortalPose.Mask.of(surface).contains((local.x() + 1) * 0.5, (local.y() + 1) * 0.5)
                ? fraction : Double.POSITIVE_INFINITY;
        }

        public static <R> Opening<R> readOnly(UUID id, long revision, ApertureDescriptor surface) {
            return new Opening<>(id, revision, surface, null, null);
        }
    }

    public record Reach(double block, double entity) {
        public Reach {
            if (!Double.isFinite(block) || !Double.isFinite(entity) || block < 0 || entity < 0) {
                throw new IllegalArgumentException("Invalid reach");
            }
        }

        public double maximum() {
            return Math.max(block, entity);
        }

        Reach remaining(double spent, double scale) {
            return new Reach(Math.max(0, block - spent) * scale, Math.max(0, entity - spent) * scale);
        }
    }

    /** A loaded segment may have no hit. H retains the host's exact position, normal and target. */
    public record Segment<H>(boolean available, H hit) {
        public static <H> Segment<H> unavailable() {
            return new Segment<>(false, null);
        }
    }

    @FunctionalInterface
    public interface Picker<R, H> {
        /** A null route denotes the source. Respect both reach limits and stop at the first obstruction. */
        Segment<H> pick(R route, Vec3d start, Vec3d end, Reach reach);
    }

    public static <R, H> ViewPick<R, H> trace(Vec3d eye, Vec3d look, Reach reach, Iterable<Opening<R>> openings,
                                               Picker<R, H> picker) {
        if (!eye.isFinite() || !look.isFinite() || !(look.lengthSquared() > 0)) {
            throw new IllegalArgumentException("Invalid ray");
        }
        Vec3d direction = look.normalize();
        Vec3d end = eye.add(direction.multiply(reach.maximum()));
        Opening<R> selected = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (Opening<R> opening : openings) {
            double fraction = opening.crossingFraction(eye, end);
            if (fraction < nearest || fraction == nearest && selected != null && opening.id.compareTo(selected.id) < 0) {
                nearest = fraction;
                selected = opening;
            }
        }
        if (selected == null) {
            return new ViewPick<>(Outcome.LOCAL, null, null, direction, null);
        }
        Vec3d entry = eye.lerp(end, nearest);
        Segment<H> local = picker.pick(null, eye, entry, reach);
        if (!local.available) {
            return new ViewPick<>(Outcome.UNAVAILABLE, selected, entry, direction, null);
        }
        if (local.hit != null) {
            return new ViewPick<>(Outcome.LOCAL, null, null, direction, local.hit);
        }
        if (selected.route == null || selected.surface.mirror()) {
            return new ViewPick<>(Outcome.READ_ONLY, selected, entry, direction, null);
        }
        Vec3d mapped = selected.targetLook(direction);
        Reach remaining = reach.remaining(eye.distance(entry), selected.scale(direction));
        if (remaining.maximum() <= 0) {
            return new ViewPick<>(Outcome.EMPTY, selected, entry, mapped, null);
        }
        Segment<H> remote = picker.pick(selected.route, selected.targetPoint(entry), selected.targetPoint(end), remaining);
        Outcome outcome = !remote.available ? Outcome.UNAVAILABLE : remote.hit == null ? Outcome.EMPTY : Outcome.HIT;
        return new ViewPick<>(outcome, selected, entry, mapped, remote.hit);
    }
}
