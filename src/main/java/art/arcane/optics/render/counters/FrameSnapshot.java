package art.arcane.optics.render.counters;

import java.util.Arrays;

/** One finished frame's projection counters. Immutable. */
public final class FrameSnapshot {
    private final long frame;
    private final long passes;
    private final long draws;
    private final long elements;
    private final long instances;
    private final long sections;
    private final int[] projectionsByDepth;
    private final double[] coverageByDepth;
    private final long[] cpuNanos;
    private final long[] gpuNanos;
    private final GpuTiming gpuTiming;
    private final long clockReads;
    private final long skyPasses;
    private final long featurePasses;
    private final long uploads;
    private final long uploadBytes;
    private final long captures;
    private final long surfaceDraws;
    private final long pipelineBinds;
    private final long pipelineNanos;

    FrameSnapshot(long frame, long passes, long draws, long elements, long instances, long sections, int[] projectionsByDepth,
                  double[] coverageByDepth, long[] cpuNanos, long[] gpuNanos, GpuTiming gpuTiming, long clockReads, long skyPasses, long featurePasses, long uploads,
                  long uploadBytes, long captures, long surfaceDraws, long pipelineBinds, long pipelineNanos) {
        this.frame = frame;
        this.passes = passes;
        this.draws = draws;
        this.elements = elements;
        this.instances = instances;
        this.sections = sections;
        this.projectionsByDepth = projectionsByDepth.clone();
        this.coverageByDepth = coverageByDepth.clone();
        this.cpuNanos = cpuNanos.clone();
        this.gpuNanos = gpuNanos.clone();
        this.gpuTiming = gpuTiming;
        this.clockReads = clockReads;
        this.skyPasses = skyPasses;
        this.featurePasses = featurePasses;
        this.uploads = uploads;
        this.uploadBytes = uploadBytes;
        this.captures = captures;
        this.surfaceDraws = surfaceDraws;
        this.pipelineBinds = pipelineBinds;
        this.pipelineNanos = pipelineNanos;
    }

    /** Pipelines bound to portal passes. */
    public long pipelineBinds() {
        return pipelineBinds;
    }

    /** CPU time spent binding them, including any pipeline compile a bind waited on. */
    public long pipelineNanos() {
        return pipelineNanos;
    }

    /** Styled views resolved into their surfaces. */
    public long captures() {
        return captures;
    }

    /** Styled apertures drawn from their surfaces. */
    public long surfaceDraws() {
        return surfaceDraws;
    }

    /** Writes of per-frame tables to the device the frame made. */
    public long uploads() {
        return uploads;
    }

    /** Bytes those writes carried. */
    public long uploadBytes() {
        return uploadBytes;
    }

    /** The frame's position in the sequence its counters produced, starting at zero. */
    public long frame() {
        return frame;
    }

    public long passes() {
        return passes;
    }

    /** Passes that each draw one projection's sky; included in {@link #passes()}. */
    public long skyPasses() {
        return skyPasses;
    }

    /** Passes that each draw one projection's entities, block entities or clouds; included in {@link #passes()}. */
    public long featurePasses() {
        return featurePasses;
    }

    public long draws() {
        return draws;
    }

    /** Indices drawn by indexed draws plus vertices drawn by plain draws, each times its instance count. */
    public long elements() {
        return elements;
    }

    public long instances() {
        return instances;
    }

    public long sections() {
        return sections;
    }

    /** Projections drawn at every recursion depth. */
    public long projections() {
        long total = 0L;
        for (int count : projectionsByDepth) {
            total += count;
        }
        return total;
    }

    public int projections(int depth) {
        return depth >= 0 && depth < projectionsByDepth.length ? projectionsByDepth[depth] : 0;
    }

    /** Screen fractions of every projection drawn, summed; overlapping projections each count. */
    public double coverage() {
        double total = 0.0D;
        for (double coverage : coverageByDepth) {
            total += coverage;
        }
        return total;
    }

    /** Screen fractions of the projections drawn at {@code depth}, summed. */
    public double coverage(int depth) {
        return depth >= 0 && depth < coverageByDepth.length ? coverageByDepth[depth] : 0.0D;
    }

    /** One past the deepest recursion depth that drew a projection. */
    public int depths() {
        return projectionsByDepth.length;
    }

    public long cpuNanos(FramePhase phase) {
        return cpuNanos[phase.ordinal()];
    }

    public long cpuTotalNanos() {
        return Arrays.stream(cpuNanos).sum();
    }

    public long gpuNanos(GpuSpan span) {
        return gpuNanos[span.ordinal()];
    }

    public long gpuTotalNanos() {
        return Arrays.stream(gpuNanos).sum();
    }

    public GpuTiming gpuTiming() {
        return gpuTiming;
    }

    /** How often the CPU clock was read for this frame, which bounds what timing the frame cost. */
    public long clockReads() {
        return clockReads;
    }
}
