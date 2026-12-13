package art.arcane.optics.interaction;

import java.util.Objects;

/** Ordered input for one actor. Target identity includes the route revision. Time is supplied by the host. */
public final class HeldAction<T> {
    private long id;
    private long sequence;
    private long lastInput;
    private T target;

    public boolean start(long next, T target, long tick) {
        if (next <= id) {
            return false;
        }
        this.target = Objects.requireNonNull(target);
        id = next;
        sequence = 0;
        lastInput = tick;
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

    public boolean expired(long tick, long timeout) {
        return target != null && tick - lastInput > timeout;
    }

    public long id() {
        return id;
    }
}
