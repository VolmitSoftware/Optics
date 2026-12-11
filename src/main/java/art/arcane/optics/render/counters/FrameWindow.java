package art.arcane.optics.render.counters;

import java.util.Arrays;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import java.util.function.ToLongFunction;

/** The last frames up to a capacity the caller picks, with min, median and max of any counter across them. */
public final class FrameWindow {
    private final FrameSnapshot[] frames;
    private int next;
    private int size;

    public FrameWindow(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity " + capacity);
        }
        frames = new FrameSnapshot[capacity];
    }

    public void add(FrameSnapshot frame) {
        frames[next] = frame;
        next = (next + 1) % frames.length;
        size = Math.min(size + 1, frames.length);
    }

    public int size() {
        return size;
    }

    public boolean full() {
        return size == frames.length;
    }

    /** The newest frame, or null when the window is empty. */
    public FrameSnapshot latest() {
        return size == 0 ? null : frames[(next - 1 + frames.length) % frames.length];
    }

    public void clear() {
        Arrays.fill(frames, null);
        next = 0;
        size = 0;
    }

    /** The counter's spread over the window. For an even count the median is the lower of the two middle frames. */
    public WindowStat stat(ToLongFunction<FrameSnapshot> counter) {
        return stat(counter, frame -> true);
    }

    /** The counter's spread over the frames the filter accepts. */
    public WindowStat stat(ToLongFunction<FrameSnapshot> counter, Predicate<FrameSnapshot> filter) {
        long[] values = new long[size];
        int matched = 0;
        for (int index = 0; index < size; index++) {
            if (filter.test(frames[index])) {
                values[matched++] = counter.applyAsLong(frames[index]);
            }
        }
        if (matched == 0) {
            throw new IllegalStateException("no frames");
        }
        Arrays.sort(values, 0, matched);
        return new WindowStat(values[0], values[(matched - 1) / 2], values[matched - 1]);
    }

    /** A fractional counter's spread over the window, with the median chosen as {@link #stat} chooses it. */
    public FractionStat fractionStat(ToDoubleFunction<FrameSnapshot> counter) {
        if (size == 0) {
            throw new IllegalStateException("no frames");
        }
        double[] values = new double[size];
        for (int index = 0; index < size; index++) {
            values[index] = counter.applyAsDouble(frames[index]);
        }
        Arrays.sort(values);
        return new FractionStat(values[0], values[(size - 1) / 2], values[size - 1]);
    }

    public int count(Predicate<FrameSnapshot> filter) {
        int matched = 0;
        for (int index = 0; index < size; index++) {
            if (filter.test(frames[index])) {
                matched++;
            }
        }
        return matched;
    }
}
