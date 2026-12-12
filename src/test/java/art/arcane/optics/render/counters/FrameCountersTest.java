package art.arcane.optics.render.counters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.function.LongSupplier;

import org.junit.jupiter.api.Test;

final class FrameCountersTest {
    @Test
    void countsAccumulateWithinAFrame() {
        FrameCounters counters = new FrameCounters(new StepClock());
        counters.pass();
        counters.pass();
        counters.draw(36, 1);
        counters.draw(6, 4);
        counters.projection(0, 0.0D);
        counters.projection(0, 0.0D);
        counters.projection(2, 0.0D);
        counters.sections(12);
        counters.sections(3);
        FrameSnapshot frame = counters.finishFrame();
        assertEquals(2, frame.passes());
        assertEquals(2, frame.draws());
        assertEquals(36 + 24, frame.elements());
        assertEquals(5, frame.instances());
        assertEquals(3, frame.projections());
        assertEquals(2, frame.projections(0));
        assertEquals(0, frame.projections(1));
        assertEquals(1, frame.projections(2));
        assertEquals(0, frame.projections(7));
        assertEquals(3, frame.depths());
        assertEquals(15, frame.sections());
    }

    @Test
    void skyAndFeaturePassesAreCountedApartAndReset() {
        FrameCounters counters = new FrameCounters(new StepClock());
        counters.pass();
        counters.pass();
        counters.skyPass();
        counters.pass();
        counters.featurePass();
        counters.pass();
        counters.featurePass();
        FrameSnapshot frame = counters.finishFrame();
        assertEquals(4, frame.passes());
        assertEquals(1, frame.skyPasses());
        assertEquals(2, frame.featurePasses());
        FrameSnapshot next = counters.finishFrame();
        assertEquals(0, next.skyPasses());
        assertEquals(0, next.featurePasses());
    }

    @Test
    void surfaceCapturesAndDrawsAreCountedApartAndReset() {
        FrameCounters counters = new FrameCounters(new StepClock());
        counters.capture();
        counters.surfaceDraw();
        counters.surfaceDraw();
        FrameSnapshot frame = counters.finishFrame();
        assertEquals(1, frame.captures());
        assertEquals(2, frame.surfaceDraws());
        assertEquals(0, frame.passes());
        assertEquals(0, frame.draws());
        FrameSnapshot next = counters.finishFrame();
        assertEquals(0, next.captures());
        assertEquals(0, next.surfaceDraws());
    }

    @Test
    void uploadsCountPerFrame() {
        FrameCounters counters = new FrameCounters(new StepClock());
        counters.upload(16384L);
        counters.upload(0L);
        FrameSnapshot frame = counters.finishFrame();
        assertEquals(2, frame.uploads());
        assertEquals(16384L, frame.uploadBytes());
        FrameSnapshot next = counters.finishFrame();
        assertEquals(0, next.uploads());
        assertEquals(0L, next.uploadBytes());
        assertThrows(IllegalArgumentException.class, () -> counters.upload(-1L));
    }

    @Test
    void negativeDepthIsRejected() {
        FrameCounters counters = new FrameCounters(new StepClock());
        assertThrows(IllegalArgumentException.class, () -> counters.projection(-1, 0.0D));
    }

    @Test
    void coverageSumsPerDepth() {
        FrameCounters counters = new FrameCounters(new StepClock());
        counters.projection(0, 0.25D);
        counters.projection(0, 0.5D);
        counters.projection(2, 0.125D);
        FrameSnapshot frame = counters.finishFrame();
        assertEquals(0.75D, frame.coverage(0));
        assertEquals(0.0D, frame.coverage(1));
        assertEquals(0.125D, frame.coverage(2));
        assertEquals(0.0D, frame.coverage(7));
        assertEquals(0.0D, frame.coverage(-1));
        assertEquals(0.875D, frame.coverage());
        FrameSnapshot next = counters.finishFrame();
        assertEquals(0.0D, next.coverage(0));
        assertEquals(0.0D, next.coverage());
    }

    @Test
    void coverageOutsideTheScreenIsRejected() {
        FrameCounters counters = new FrameCounters(new StepClock());
        for (double coverage : new double[]{-0.1D, 1.5D, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> counters.projection(0, coverage));
        }
        assertEquals(0, counters.finishFrame().projections());
    }

    @Test
    void phaseTimeIsTheClockDifference() {
        StepClock clock = new StepClock();
        FrameCounters counters = new FrameCounters(clock);
        clock.now = 100;
        counters.enter(FramePhase.SELECT);
        clock.now = 130;
        counters.exit();
        clock.now = 200;
        counters.enter(FramePhase.SELECT);
        clock.now = 210;
        counters.exit();
        FrameSnapshot frame = counters.finishFrame();
        assertEquals(40, frame.cpuNanos(FramePhase.SELECT));
        assertEquals(40, frame.cpuTotalNanos());
        assertEquals(4, frame.clockReads());
    }

    @Test
    void nestedPhasesAreNotCountedTwice() {
        StepClock clock = new StepClock();
        FrameCounters counters = new FrameCounters(clock);
        clock.now = 0;
        counters.enter(FramePhase.OTHER);
        clock.now = 10;
        counters.enter(FramePhase.CULL_ORDER);
        clock.now = 15;
        counters.enter(FramePhase.TRANSLUCENT_SORT);
        clock.now = 25;
        counters.exit();
        clock.now = 30;
        counters.exit();
        clock.now = 40;
        counters.exit();
        FrameSnapshot frame = counters.finishFrame();
        assertEquals(20, frame.cpuNanos(FramePhase.OTHER));
        assertEquals(10, frame.cpuNanos(FramePhase.CULL_ORDER));
        assertEquals(10, frame.cpuNanos(FramePhase.TRANSLUCENT_SORT));
        assertEquals(40, frame.cpuTotalNanos());
    }

    @Test
    void recursiveEntryOfTheSamePhaseCountsItsTimeOnce() {
        StepClock clock = new StepClock();
        FrameCounters counters = new FrameCounters(clock);
        clock.now = 0;
        counters.enter(FramePhase.PASS_ENCODE);
        clock.now = 5;
        counters.enter(FramePhase.SELECT);
        clock.now = 7;
        counters.enter(FramePhase.PASS_ENCODE);
        clock.now = 17;
        counters.exit();
        clock.now = 20;
        counters.exit();
        clock.now = 30;
        counters.exit();
        FrameSnapshot frame = counters.finishFrame();
        assertEquals(25, frame.cpuNanos(FramePhase.PASS_ENCODE));
        assertEquals(5, frame.cpuNanos(FramePhase.SELECT));
        assertEquals(30, frame.cpuTotalNanos());
    }

    @Test
    void exitWithoutAnOpenPhaseFails() {
        FrameCounters counters = new FrameCounters(new StepClock());
        assertThrows(IllegalStateException.class, counters::exit);
    }

    @Test
    void finishingAFrameClosesPhasesLeftOpen() {
        StepClock clock = new StepClock();
        FrameCounters counters = new FrameCounters(clock);
        clock.now = 0;
        counters.enter(FramePhase.OTHER);
        clock.now = 4;
        counters.enter(FramePhase.FEATURES);
        clock.now = 9;
        FrameSnapshot frame = counters.finishFrame();
        assertEquals(4, frame.cpuNanos(FramePhase.OTHER));
        assertEquals(5, frame.cpuNanos(FramePhase.FEATURES));
        clock.now = 50;
        counters.enter(FramePhase.SELECT);
        clock.now = 53;
        counters.exit();
        FrameSnapshot next = counters.finishFrame();
        assertEquals(0, next.cpuNanos(FramePhase.OTHER));
        assertEquals(0, next.cpuNanos(FramePhase.FEATURES));
        assertEquals(3, next.cpuNanos(FramePhase.SELECT));
    }

    @Test
    void frameRolloverStartsFromZeroAndNumbersFrames() {
        FrameCounters counters = new FrameCounters(new StepClock());
        counters.pass();
        counters.draw(3, 1);
        counters.projection(1, 0.5D);
        counters.gpu(GpuSpan.DESTINATION, 500);
        counters.gpuTiming(GpuTiming.MEASURED);
        FrameSnapshot first = counters.finishFrame();
        FrameSnapshot second = counters.finishFrame();
        assertEquals(0, first.frame());
        assertEquals(1, second.frame());
        assertEquals(1, first.passes());
        assertEquals(0, second.passes());
        assertEquals(0, second.draws());
        assertEquals(0, second.projections());
        assertEquals(0, second.depths());
        assertEquals(0.5D, first.coverage(1));
        assertEquals(0.0D, second.coverage(1));
        assertEquals(500, first.gpuNanos(GpuSpan.DESTINATION));
        assertEquals(0, second.gpuTotalNanos());
        assertEquals(GpuTiming.MEASURED, first.gpuTiming());
        assertEquals(GpuTiming.UNAVAILABLE, second.gpuTiming());
    }

    @Test
    void gpuSpansSumToTheTotal() {
        FrameCounters counters = new FrameCounters(new StepClock());
        counters.gpu(GpuSpan.DESTINATION, 700);
        counters.gpu(GpuSpan.APERTURE, 200);
        counters.gpu(GpuSpan.DESTINATION, 100);
        counters.gpu(GpuSpan.PUBLISH, 50);
        FrameSnapshot frame = counters.finishFrame();
        assertEquals(800, frame.gpuNanos(GpuSpan.DESTINATION));
        assertEquals(200, frame.gpuNanos(GpuSpan.APERTURE));
        assertEquals(50, frame.gpuNanos(GpuSpan.PUBLISH));
        assertEquals(1050, frame.gpuTotalNanos());
    }

    @Test
    void negativeGpuTimeIsRejected() {
        FrameCounters counters = new FrameCounters(new StepClock());
        assertThrows(IllegalArgumentException.class, () -> counters.gpu(GpuSpan.APERTURE, -1));
    }

    @Test
    void snapshotsDoNotChangeWhenCountingContinues() {
        FrameCounters counters = new FrameCounters(new StepClock());
        counters.projection(0, 0.25D);
        FrameSnapshot frame = counters.finishFrame();
        counters.projection(0, 0.25D);
        counters.projection(0, 0.25D);
        assertEquals(1, frame.projections(0));
        assertEquals(1, frame.projections());
        assertEquals(0.25D, frame.coverage(0));
    }

    private static final class StepClock implements LongSupplier {
        private long now;

        @Override
        public long getAsLong() {
            return now;
        }
    }
}
