package art.arcane.optics.render.counters;

import java.util.Arrays;
import java.util.function.LongSupplier;

/**
 * Accumulates one frame of projection counters on the render thread. Phases nest: entering a phase pauses the one it
 * was entered from, so every clock interval lands in exactly one phase. {@link #finishFrame()} closes whatever is still
 * open, returns the frame and starts the next one from zero. Not thread safe.
 */
public final class FrameCounters {
    private static final int INITIAL_DEPTHS = 4;
    private static final int INITIAL_PHASES = 8;

    private final LongSupplier clock;
    private final long[] cpuNanos = new long[FramePhase.values().length];
    private final long[] gpuNanos = new long[GpuSpan.values().length];
    private FramePhase[] open = new FramePhase[INITIAL_PHASES];
    private int openCount;
    private long intervalStart;
    private int[] projectionsByDepth = new int[INITIAL_DEPTHS];
    private double[] coverageByDepth = new double[INITIAL_DEPTHS];
    private int depths;
    private long frame;
    private long passes;
    private long skyPasses;
    private long featurePasses;
    private long uploads;
    private long uploadBytes;
    private long draws;
    private long elements;
    private long instances;
    private long sections;
    private long clockReads;
    private long captures;
    private long surfaceDraws;
    private long pipelineBinds;
    private long pipelineNanos;
    private GpuTiming gpuTiming = GpuTiming.UNAVAILABLE;

    /** @param clock the CPU time source in nanoseconds, read once per phase boundary */
    public FrameCounters(LongSupplier clock) {
        this.clock = clock;
    }

    public void enter(FramePhase phase) {
        long now = read();
        if (openCount > 0) {
            cpuNanos[open[openCount - 1].ordinal()] += now - intervalStart;
        }
        if (openCount == open.length) {
            open = Arrays.copyOf(open, open.length * 2);
        }
        open[openCount++] = phase;
        intervalStart = now;
    }

    public void exit() {
        if (openCount == 0) {
            throw new IllegalStateException("no phase is open");
        }
        long now = read();
        cpuNanos[open[--openCount].ordinal()] += now - intervalStart;
        intervalStart = now;
    }

    public void pass() {
        passes++;
    }

    /** Marks the pass just counted as one that draws a single projection's sky. */
    public void skyPass() {
        skyPasses++;
    }

    /** Marks the pass just counted as one that draws a single projection's entities, block entities or clouds. */
    public void featurePass() {
        featurePasses++;
    }

    /** One styled view resolved into its surface this frame. */
    public void capture() {
        captures++;
    }

    /** One styled aperture drawn from its surface instead of a live view. */
    public void surfaceDraw() {
        surfaceDraws++;
    }

    /** One pipeline bound to a pass, which took {@code nanos} of CPU time including any compile it waited on. */
    public void pipelineBind(long nanos) {
        if (nanos < 0L) {
            throw new IllegalArgumentException("nanos " + nanos);
        }
        pipelineBinds++;
        pipelineNanos += nanos;
    }

    /** The CPU clock the counters time phases with, for brackets the caller times itself. */
    public long now() {
        return read();
    }

    /** One write of {@code bytes} bytes of per-frame tables to the device. */
    public void upload(long bytes) {
        if (bytes < 0L) {
            throw new IllegalArgumentException("bytes " + bytes);
        }
        uploads++;
        uploadBytes += bytes;
    }

    /** One draw call of {@code count} indices or vertices repeated for {@code instanceCount} instances. */
    public void draw(int count, int instanceCount) {
        draws++;
        elements += (long) count * instanceCount;
        instances += instanceCount;
    }

    /** One projection drawn at {@code depth} that covers {@code coverage} of the screen, in [0, 1]. */
    public void projection(int depth, double coverage) {
        if (depth < 0) {
            throw new IllegalArgumentException("depth " + depth);
        }
        if (!(coverage >= 0.0D && coverage <= 1.0D)) {
            throw new IllegalArgumentException("coverage " + coverage);
        }
        if (depth >= projectionsByDepth.length) {
            int length = Math.max(projectionsByDepth.length * 2, depth + 1);
            projectionsByDepth = Arrays.copyOf(projectionsByDepth, length);
            coverageByDepth = Arrays.copyOf(coverageByDepth, length);
        }
        projectionsByDepth[depth]++;
        coverageByDepth[depth] += coverage;
        depths = Math.max(depths, depth + 1);
    }

    public void sections(int count) {
        sections += count;
    }

    /** GPU time measured for a span. Results arrive frames after their work, so they count toward the frame they arrive in. */
    public void gpu(GpuSpan span, long nanos) {
        if (nanos < 0L) {
            throw new IllegalArgumentException("nanos " + nanos);
        }
        gpuNanos[span.ordinal()] += nanos;
    }

    public void gpuTiming(GpuTiming timing) {
        gpuTiming = timing;
    }

    public FrameSnapshot finishFrame() {
        if (openCount > 0) {
            long now = read();
            cpuNanos[open[openCount - 1].ordinal()] += now - intervalStart;
            openCount = 0;
        }
        FrameSnapshot snapshot = new FrameSnapshot(frame, passes, draws, elements, instances, sections,
            Arrays.copyOf(projectionsByDepth, depths), Arrays.copyOf(coverageByDepth, depths), cpuNanos, gpuNanos, gpuTiming, clockReads, skyPasses, featurePasses, uploads, uploadBytes, captures, surfaceDraws, pipelineBinds, pipelineNanos);
        frame++;
        captures = 0L;
        surfaceDraws = 0L;
        pipelineBinds = 0L;
        pipelineNanos = 0L;
        uploads = 0L;
        uploadBytes = 0L;
        passes = 0L;
        skyPasses = 0L;
        featurePasses = 0L;
        draws = 0L;
        elements = 0L;
        instances = 0L;
        sections = 0L;
        clockReads = 0L;
        depths = 0;
        Arrays.fill(projectionsByDepth, 0);
        Arrays.fill(coverageByDepth, 0.0D);
        Arrays.fill(cpuNanos, 0L);
        Arrays.fill(gpuNanos, 0L);
        gpuTiming = GpuTiming.UNAVAILABLE;
        return snapshot;
    }

    private long read() {
        clockReads++;
        return clock.getAsLong();
    }
}
