package art.arcane.optics.crossing;

import java.util.Objects;

import art.arcane.optics.transform.Quaternion;

/**
 * The visual turn between two gravity frames: the camera and model rotate from {@code from} to {@code to} over
 * {@code ticks} game ticks with a cubic ease-out. The physics frame switches at once; only the picture eases.
 */
public record GravityEase(GravityFrame from, GravityFrame to, long startTick, int ticks) {
    public static final int MAX_TICKS = 200;

    public GravityEase {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (ticks < 0 || ticks > MAX_TICKS) {
            throw new IllegalArgumentException("Ease must be 0 to " + MAX_TICKS + " ticks: " + ticks);
        }
    }

    public static GravityEase settled(GravityFrame frame) {
        return new GravityEase(frame, frame, 0L, 0);
    }

    public double progress(double time) {
        if (ticks == 0 || from.equals(to)) {
            return 1.0D;
        }
        double linear = Math.clamp((time - startTick) / ticks, 0.0D, 1.0D);
        double remaining = 1.0D - linear;
        return 1.0D - remaining * remaining * remaining;
    }

    public boolean done(double time) {
        return progress(time) >= 1.0D;
    }

    /**
     * The world rotation of the eased frame at {@code time}, in game ticks with the partial tick added.
     */
    public Quaternion rotation(double time) {
        Quaternion target = Quaternion.of(to.orientation());
        double progress = progress(time);
        if (progress >= 1.0D) {
            return target;
        }
        return Quaternion.of(from.orientation()).slerp(target, progress).normalize();
    }
}
