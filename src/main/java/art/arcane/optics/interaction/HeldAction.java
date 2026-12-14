package art.arcane.optics.interaction;

import java.util.Objects;

/** Ordered input for one actor. Target identity includes the route revision. Time is supplied by the host. */
public final class HeldAction<T> {
    public enum Step { IDLE, EXPIRED, PAUSED, ADVANCE }

    private long started = Long.MIN_VALUE;
    private long evaluated = Long.MIN_VALUE;
    private boolean fresh;
    private long id;
    private long sequence;
    private long lastInput;
    private T target;

    public boolean start(long next, T target, long tick) {
        if (next <= id) {
            return false;
        }
        if (started == tick) {
            id = next;
            cancel();
            return false;
        }
        started = tick;
        this.target = Objects.requireNonNull(target);
        id = next;
        sequence = 0;
        lastInput = tick;
        fresh = true;
        return true;
    }

    public boolean hold(long action, long next, T current, long tick) {
        if (id != action || target == null || next <= sequence || tick < lastInput) {
            return false;
        }
        if (!target.equals(current)) {
            cancel();
            return false;
        }
        sequence = next;
        lastInput = tick;
        fresh = true;
        return true;
    }

    public boolean cancel(long action, long next) {
        if (action != id || target == null || next <= sequence) {
            return false;
        }
        cancel();
        return true;
    }

    public void cancel() {
        target = null;
    }

    public T target() {
        return target;
    }

    /** Consume at most one unit of work per host tick. Revalidate the target even when input pauses. */
    public Step step(long tick, long timeout) {
        if (target == null || tick <= evaluated) {
            return Step.IDLE;
        }
        evaluated = tick;
        if (expired(tick, timeout)) {
            cancel();
            return Step.EXPIRED;
        }
        if (!fresh) {
            return Step.PAUSED;
        }
        fresh = false;
        return Step.ADVANCE;
    }

    public boolean expired(long tick, long timeout) {
        return target != null && tick - lastInput > timeout;
    }

    public long id() {
        return id;
    }
}
