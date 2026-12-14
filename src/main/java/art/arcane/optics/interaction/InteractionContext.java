package art.arcane.optics.interaction;

import java.util.Objects;

import art.arcane.optics.frame.Similarity;
import art.arcane.optics.interaction.ViewPick.Reach;
import art.arcane.optics.math.Angles;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.transform.Affine;

/**
 * Destination coordinates for one validated interaction. Range checks from the mapped eye
 * use the full scaled reach. A new ray may only start at the opening with the remaining reach.
 * The original similarity is available through {@link #transform()} for grid views only.
 * Use {@link #affine()} for the complete mapping on either kind of view.
 */
public record InteractionContext<W, T>(W world, T target, Similarity transform, Vec3d position, Vec3d eye,
                                       Angles.Look look, Vec3d entry, Reach reach, Reach remaining, Affine affine) {
    public InteractionContext(W world, T target, Similarity transform, Vec3d position, Vec3d eye,
                              Angles.Look look, Vec3d entry, Reach reach, Reach remaining) {
        this(world, target, transform, position, eye, look, entry, reach, remaining, null);
    }

    public InteractionContext {
        Objects.requireNonNull(world);
        Objects.requireNonNull(target);
        if (transform != null) {
            affine = Affine.of(transform);
        } else if (!affine.isFinite() || !(Math.abs(affine.determinant()) >= 1e-12)) {
            throw new IllegalArgumentException("Invalid interaction transform");
        }
        Objects.requireNonNull(look);
        Objects.requireNonNull(reach);
        Objects.requireNonNull(remaining);
        if (!position.isFinite() || !eye.isFinite() || !entry.isFinite()) {
            throw new IllegalArgumentException("Non-finite interaction coordinates");
        }
    }

    public static <W, T> InteractionContext<W, T> map(W world, T target, Similarity transform, Vec3d position,
                                                      Vec3d eye, Angles.Look look, Vec3d entry, Reach reach) {
        return new InteractionContext<>(world, target, transform, transform.point(position), transform.point(eye),
            transform.look(look), transform.point(entry), reach.remaining(0, transform.scale()),
            reach.remaining(eye.distance(entry), transform.scale()));
    }

    /** Non-uniform transforms stretch reach along the validated ray. */
    public static <W, T> InteractionContext<W, T> map(W world, T target, Affine transform, Vec3d position,
                                                      Vec3d eye, Angles.Look look, Vec3d entry, Reach reach) {
        Vec3d mapped = transform.vector(Angles.direction(look.yaw(), look.pitch()));
        double scale = mapped.length();
        return new InteractionContext<>(world, target, null, transform.point(position), transform.point(eye),
            Angles.look(mapped.x(), mapped.y(), mapped.z()), transform.point(entry), reach.remaining(0, scale),
            reach.remaining(eye.distance(entry), scale), transform);
    }

    /** Position of a destination event as perceived from the source. */
    public Vec3d toSource(Vec3d event) {
        return transform == null ? affine.inverse().point(event) : transform.inverse().point(event);
    }
}
