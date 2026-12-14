package art.arcane.optics.interaction;

import java.util.Objects;

import art.arcane.optics.frame.Similarity;
import art.arcane.optics.interaction.ViewPick.Reach;
import art.arcane.optics.math.Angles;
import art.arcane.optics.math.Vec3d;

/**
 * Destination coordinates for one validated interaction. Range checks from the mapped eye
 * use the full scaled reach. A new ray may only start at the opening with the remaining reach.
 */
public record InteractionContext<W, T>(W world, T target, Similarity transform, Vec3d position, Vec3d eye,
                                       Angles.Look look, Vec3d entry, Reach reach, Reach remaining) {
    public InteractionContext {
        Objects.requireNonNull(world);
        Objects.requireNonNull(target);
        Objects.requireNonNull(transform);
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

    /** Position of a destination event as perceived from the source. */
    public Vec3d toSource(Vec3d event) {
        return transform.inverse().point(event);
    }
}
