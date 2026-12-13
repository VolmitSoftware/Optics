package art.arcane.optics.interaction;

import java.util.Objects;
import java.util.UUID;

import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.frame.Similarity;
import art.arcane.optics.math.Vec3d;

/** A single hop. A captured miss must never be retried behind the source opening. */
public record ViewPick<R, H>(Outcome outcome, Opening<R> opening, Vec3d entry, Vec3d look, H hit) {
    public enum Outcome { LOCAL, HIT, EMPTY, READ_ONLY, UNAVAILABLE }

    public record Opening<R>(UUID id, long revision, ApertureDescriptor surface, Similarity transform, R route) {
        public Opening {
            Objects.requireNonNull(id);
            Objects.requireNonNull(surface);
            if (route != null) {
                Objects.requireNonNull(transform);
            }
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
            double fraction = opening.surface.crossingFraction(eye, end);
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
        Similarity transform = selected.transform;
        Vec3d mapped = transform.direction(direction);
        Reach remaining = reach.remaining(eye.distance(entry), transform.scale());
        if (remaining.maximum() <= 0) {
            return new ViewPick<>(Outcome.EMPTY, selected, entry, mapped, null);
        }
        Segment<H> remote = picker.pick(selected.route, transform.point(entry), transform.point(end), remaining);
        Outcome outcome = !remote.available ? Outcome.UNAVAILABLE : remote.hit == null ? Outcome.EMPTY : Outcome.HIT;
        return new ViewPick<>(outcome, selected, entry, mapped, remote.hit);
    }
}
