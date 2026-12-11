package art.arcane.optics.render.counters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.Predicate;

import org.junit.jupiter.api.Test;

final class FrameWindowTest {
    @Test
    void capacityMustBePositive() {
        assertThrows(IllegalArgumentException.class, () -> new FrameWindow(0));
    }

    @Test
    void emptyWindowHasNoStatistics() {
        FrameWindow window = new FrameWindow(3);
        assertEquals(0, window.size());
        assertFalse(window.full());
        assertNull(window.latest());
        assertThrows(IllegalStateException.class, () -> window.stat(FrameSnapshot::passes));
    }

    @Test
    void oddWindowReportsMinMedianMax() {
        FrameWindow window = new FrameWindow(5);
        for (int passes : new int[] {9, 2, 7, 4, 5}) {
            window.add(frame(passes));
        }
        WindowStat stat = window.stat(FrameSnapshot::passes);
        assertEquals(new WindowStat(2, 5, 9), stat);
        assertTrue(window.full());
    }

    @Test
    void evenWindowReportsTheLowerMiddleObservation() {
        FrameWindow window = new FrameWindow(4);
        for (int passes : new int[] {10, 40, 20, 30}) {
            window.add(frame(passes));
        }
        assertEquals(new WindowStat(10, 20, 40), window.stat(FrameSnapshot::passes));
    }

    @Test
    void oldestFrameLeavesWhenTheWindowIsFull() {
        FrameWindow window = new FrameWindow(3);
        window.add(frame(100));
        window.add(frame(1));
        window.add(frame(2));
        FrameSnapshot newest = frame(3);
        window.add(newest);
        assertEquals(3, window.size());
        assertEquals(new WindowStat(1, 2, 3), window.stat(FrameSnapshot::passes));
        assertSame(newest, window.latest());
    }

    @Test
    void settledValueOutlastsASpike() {
        FrameWindow window = new FrameWindow(7);
        for (int index = 0; index < 7; index++) {
            window.add(frame(index == 3 ? 500 : 12));
        }
        WindowStat stat = window.stat(FrameSnapshot::passes);
        assertEquals(12, stat.median());
        assertEquals(500, stat.max());
    }

    @Test
    void filteredStatisticsUseOnlyMatchingFrames() {
        FrameWindow window = new FrameWindow(4);
        window.add(gpuFrame(0, GpuTiming.PENDING));
        window.add(gpuFrame(300, GpuTiming.MEASURED));
        window.add(gpuFrame(0, GpuTiming.UNAVAILABLE));
        window.add(gpuFrame(100, GpuTiming.MEASURED));
        Predicate<FrameSnapshot> measured = frame -> frame.gpuTiming() == GpuTiming.MEASURED;
        assertEquals(2, window.count(measured));
        assertEquals(new WindowStat(100, 100, 300), window.stat(FrameSnapshot::gpuTotalNanos, measured));
        assertThrows(IllegalStateException.class, () -> window.stat(FrameSnapshot::passes, frame -> false));
    }

    @Test
    void fractionStatisticsReportMinMedianMax() {
        FrameWindow window = new FrameWindow(4);
        assertThrows(IllegalStateException.class, () -> window.fractionStat(FrameSnapshot::coverage));
        for (double coverage : new double[] {0.5D, 0.125D, 0.75D, 0.25D}) {
            window.add(coverageFrame(coverage));
        }
        assertEquals(new FractionStat(0.125D, 0.25D, 0.75D), window.fractionStat(FrameSnapshot::coverage));
        assertEquals(new FractionStat(0.0D, 0.0D, 0.0D), window.fractionStat(frame -> frame.coverage(3)));
    }

    @Test
    void clearEmptiesTheWindow() {
        FrameWindow window = new FrameWindow(2);
        window.add(frame(1));
        window.clear();
        assertEquals(0, window.size());
        assertNull(window.latest());
    }

    private static FrameSnapshot gpuFrame(long nanos, GpuTiming timing) {
        FrameCounters counters = new FrameCounters(() -> 0L);
        counters.gpu(GpuSpan.DESTINATION, nanos);
        counters.gpuTiming(timing);
        return counters.finishFrame();
    }

    private static FrameSnapshot coverageFrame(double coverage) {
        FrameCounters counters = new FrameCounters(() -> 0L);
        counters.projection(0, coverage);
        return counters.finishFrame();
    }

    private static FrameSnapshot frame(int passes) {
        FrameCounters counters = new FrameCounters(() -> 0L);
        for (int pass = 0; pass < passes; pass++) {
            counters.pass();
        }
        return counters.finishFrame();
    }
}
