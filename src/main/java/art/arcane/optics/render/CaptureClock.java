package art.arcane.optics.render;

import java.math.BigInteger;

/**
 * Paces the captures of a view by a frame ratio and a rate cap. Each new frame earns the ratio in frame credit and the time
 * since the previous frame times the cap in time credit; a frame is due when both hold a whole capture, and a capture spends
 * one from each. Credit carries the remainder, so captures keep their phase (30 Hz at 40 fps takes 3 of every 4 frames), and
 * holds less than two captures, so a stall owes one capture and no more. Both credits are integers scaled by the exact
 * binary value of the float parameter, so nothing drifts however long the clock runs.
 * <p>
 * Nothing here throws. The first query after construction, {@link #reset()} or a parameter change is due. A frame number or
 * clock that goes backwards resets the clock. Queries in one frame all answer as the first did. A second capture in one
 * frame spends nothing. Paused frames earn nothing: the caller passes {@code paused} for every frame drawn while the game is
 * paused, and the time those frames span earns nothing either. Invalid parameters mean every frame.
 */
public final class CaptureClock {
    private static final long SECOND = 1_000_000_000L;

    private final Credit frames = new Credit();
    private final Credit time = new Credit();
    private float frameRatio = 1.0F;
    private float maxHz;
    private boolean started;
    private long lastFrame;
    private long lastNanos;
    private long answeredFrame;
    private boolean answer;
    private boolean capturedThisFrame;

    public CaptureClock() {
        configure(1.0F, 0.0F);
    }

    /** Sets the ratio and cap; a change resets the clock. */
    public void configure(float frameRatio, float maxHz) {
        float ratio = frameRatio > 0.0F && frameRatio <= 1.0F && frameRatio >= ViewStyle.MIN_FRAME_RATIO ? frameRatio : 1.0F;
        float cap = maxHz >= ViewStyle.MIN_HZ && maxHz <= ViewStyle.MAX_HZ ? maxHz : 0.0F;
        if (started && Float.floatToIntBits(ratio) == Float.floatToIntBits(this.frameRatio)
            && Float.floatToIntBits(cap) == Float.floatToIntBits(this.maxHz)) {
            return;
        }
        this.frameRatio = ratio;
        this.maxHz = cap;
        frames.rate(ratio, 1L);
        time.rate(cap, SECOND);
        reset();
    }

    /** Forgets every frame seen: the next query is due. For a level change, a resize or a style change. */
    public void reset() {
        started = false;
        capturedThisFrame = false;
        frames.fill();
        time.fill();
    }

    /** Whether frame {@code frame}, drawn at {@code nanos}, captures. */
    public boolean due(long frame, long nanos, boolean paused) {
        if (started && frame == lastFrame) {
            return answer;
        }
        if (started && (frame < lastFrame || nanos < lastNanos)) {
            reset();
        }
        if (started && !paused) {
            frames.earn(frame - lastFrame);
            time.earn(nanos - lastNanos);
        }
        started = true;
        lastFrame = frame;
        lastNanos = nanos;
        answeredFrame = frame;
        capturedThisFrame = false;
        answer = frames.whole() && time.whole();
        return answer;
    }

    /** Records that frame {@code frame} captured. */
    public void captured(long frame, long nanos) {
        if (started && frame == answeredFrame && capturedThisFrame) {
            return;
        }
        if (!started || frame != lastFrame) {
            due(frame, nanos, false);
        }
        capturedThisFrame = true;
        frames.spend();
        time.spend();
    }

    public float frameRatio() {
        return frameRatio;
    }

    public float maxHz() {
        return maxHz;
    }

    /**
     * Credit in units of the parameter's binary mantissa: a rate {@code m * 2^-s} per unit of {@code per} earns {@code m} per
     * unit, and a whole capture is {@code per * 2^s}. A zero rate is always whole.
     */
    private static final class Credit {
        private long perUnit;
        private long whole;
        private long credit;

        private void rate(float value, long per) {
            if (value <= 0.0F) {
                perUnit = 0L;
                whole = 0L;
                credit = 0L;
                return;
            }
            int bits = Float.floatToIntBits(value);
            long mantissa = (bits & 0x7FFFFF) | 0x800000;
            int shift = 23 - Math.getExponent(value);
            while ((mantissa & 1L) == 0L && shift > 0) {
                mantissa >>= 1;
                shift--;
            }
            perUnit = mantissa;
            whole = per << shift;
        }

        private void fill() {
            credit = whole;
        }

        private boolean whole() {
            return perUnit == 0L || credit >= whole;
        }

        private void earn(long units) {
            if (perUnit == 0L || units <= 0L) {
                return;
            }
            long next;
            try {
                next = Math.addExact(credit, Math.multiplyExact(units, perUnit));
            } catch (ArithmeticException overflow) {
                BigInteger total = BigInteger.valueOf(credit).add(BigInteger.valueOf(units).multiply(BigInteger.valueOf(perUnit)));
                next = whole + total.subtract(BigInteger.valueOf(whole)).mod(BigInteger.valueOf(whole)).longValueExact();
            }
            credit = next >= 2L * whole ? whole + (next - whole) % whole : next;
        }

        private void spend() {
            if (perUnit != 0L) {
                credit = Math.max(0L, credit - whole);
            }
        }
    }
}
