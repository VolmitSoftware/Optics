package art.arcane.optics.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import org.junit.jupiter.api.Test;

final class CaptureClockTest {
    private static final long SECOND = 1_000_000_000L;

    @Test
    void everyFrameByDefault() {
        CaptureClock clock = new CaptureClock();
        assertEquals(100, run(clock, 100, SECOND / 60L, 0L));
    }

    @Test
    void thirtyHertzAtFortyFramesTakesThreeOfEveryFour() {
        CaptureClock clock = new CaptureClock();
        clock.configure(1.0F, 30.0F);
        boolean[] pattern = new boolean[40];
        for (int frame = 0; frame < 40; frame++) {
            pattern[frame] = step(clock, frame, frame * (SECOND / 40L), false);
        }
        for (int block = 0; block < 10; block++) {
            int captures = 0;
            for (int frame = block * 4; frame < block * 4 + 4; frame++) {
                captures += pattern[frame] ? 1 : 0;
            }
            assertEquals(3, captures, "block " + block);
        }
        assertTrue(pattern[0]);
        assertFalse(pattern[1]);
    }

    @Test
    void ratioThreeQuartersTakesNinetyOfOneHundredTwenty() {
        CaptureClock clock = new CaptureClock();
        clock.configure(0.75F, 0.0F);
        assertEquals(90, run(clock, 120, SECOND / 120L, 0L));
    }

    @Test
    void ratioAndCapTogetherTakeTheSlowerOfBoth() {
        CaptureClock clock = new CaptureClock();
        clock.configure(0.5F, 10.0F);
        assertEquals(10, run(clock, 50, SECOND / 50L, 0L));
        CaptureClock fast = new CaptureClock();
        fast.configure(0.25F, 200.0F);
        assertEquals(15, run(fast, 60, SECOND / 60L, 0L));
    }

    @Test
    void phaseHoldsOverHoursWithoutDrift() {
        CaptureClock clock = new CaptureClock();
        clock.configure(1.0F, 7.0F);
        long frames = 60L * 60L * 3L * 144L;
        long period = SECOND / 144L;
        long captures = 0L;
        for (long frame = 0L; frame < frames; frame++) {
            captures += step(clock, frame, frame * period, false) ? 1L : 0L;
        }
        long elapsed = (frames - 1L) * period;
        long expected = elapsed * 7L / SECOND + 1L;
        assertTrue(Math.abs(captures - expected) <= 1L, captures + " vs " + expected);
        CaptureClock ratio = new CaptureClock();
        ratio.configure(0.1F, 0.0F);
        long ratioCaptures = 0L;
        for (long frame = 0L; frame < 1_000_000L; frame++) {
            ratioCaptures += step(ratio, frame, frame, false) ? 1L : 0L;
        }
        assertTrue(Math.abs(ratioCaptures - 100_000L) <= 1L, Long.toString(ratioCaptures));
    }

    @Test
    void aStallOwesAtMostOneCapture() {
        CaptureClock clock = new CaptureClock();
        clock.configure(1.0F, 10.0F);
        assertTrue(step(clock, 0, 0L, false));
        assertTrue(step(clock, 1, 5L * SECOND, false));
        assertFalse(step(clock, 2, 5L * SECOND + SECOND / 60L, false));
        assertFalse(step(clock, 3, 5L * SECOND + 2L * SECOND / 60L, false));
    }

    @Test
    void theFirstQueryIsAlwaysDueAndRepeatedQueriesAgree() {
        CaptureClock clock = new CaptureClock();
        clock.configure(0.01F, 0.1F);
        assertTrue(clock.due(500L, 77L, false));
        assertTrue(clock.due(500L, 77L, false));
        clock.captured(500L, 77L);
        clock.captured(500L, 77L);
        assertTrue(clock.due(500L, 80L, false));
        assertFalse(clock.due(501L, 90L, false));
        assertFalse(clock.due(501L, 90L, false));
    }

    @Test
    void aSecondCaptureInOneFrameIsHarmless() {
        CaptureClock once = new CaptureClock();
        CaptureClock twice = new CaptureClock();
        once.configure(0.5F, 0.0F);
        twice.configure(0.5F, 0.0F);
        for (int frame = 0; frame < 50; frame++) {
            boolean a = once.due(frame, frame, false);
            boolean b = twice.due(frame, frame, false);
            assertEquals(a, b);
            if (a) {
                once.captured(frame, frame);
                twice.captured(frame, frame);
                twice.captured(frame, frame);
            }
        }
    }

    @Test
    void backwardsCountersAndClocksReset() {
        CaptureClock clock = new CaptureClock();
        clock.configure(1.0F, 1.0F);
        assertTrue(step(clock, 10, 10L * SECOND, false));
        assertFalse(step(clock, 11, 10L * SECOND + 1L, false));
        assertTrue(step(clock, 3, 10L * SECOND + 2L, false));
        assertFalse(step(clock, 4, 10L * SECOND + 3L, false));
        assertTrue(step(clock, 5, 2L, false));
        assertFalse(step(clock, 6, 3L, false));
    }

    @Test
    void resetMakesTheNextQueryDue() {
        CaptureClock clock = new CaptureClock();
        clock.configure(1.0F, 1.0F);
        assertTrue(step(clock, 0, 0L, false));
        assertFalse(step(clock, 1, 1L, false));
        clock.reset();
        assertTrue(step(clock, 2, 2L, false));
        assertFalse(step(clock, 3, 3L, false));
    }

    @Test
    void changingTheParametersResetsAndSettingTheSameOnesDoesNot() {
        CaptureClock clock = new CaptureClock();
        clock.configure(1.0F, 1.0F);
        assertTrue(step(clock, 0, 0L, false));
        clock.configure(1.0F, 1.0F);
        assertFalse(step(clock, 1, 1L, false));
        clock.configure(1.0F, 2.0F);
        assertTrue(step(clock, 2, 2L, false));
    }

    @Test
    void pausedFramesAndTimeEarnNothing() {
        CaptureClock clock = new CaptureClock();
        clock.configure(1.0F, 1.0F);
        assertTrue(step(clock, 0, 0L, false));
        for (int frame = 1; frame <= 600; frame++) {
            assertFalse(step(clock, frame, frame * (SECOND / 60L), true));
        }
        long resumed = 600L * (SECOND / 60L);
        assertFalse(step(clock, 601, resumed + SECOND / 2L, false));
        assertTrue(step(clock, 602, resumed + SECOND, false));
        CaptureClock ratio = new CaptureClock();
        ratio.configure(0.25F, 0.0F);
        assertTrue(step(ratio, 0, 0L, false));
        for (int frame = 1; frame <= 100; frame++) {
            assertFalse(step(ratio, frame, frame, true));
        }
        assertFalse(step(ratio, 101, 101L, false));
        assertFalse(step(ratio, 102, 102L, false));
        assertFalse(step(ratio, 103, 103L, false));
        assertTrue(step(ratio, 104, 104L, false));
    }

    @Test
    void invalidParametersMeanEveryFrame() {
        float[][] parameters = {{Float.NaN, 0.0F}, {0.0F, 0.0F}, {-1.0F, 0.0F}, {2.0F, 0.0F}, {1.0F, Float.NaN}, {1.0F, -3.0F},
            {1.0F, Float.POSITIVE_INFINITY}, {Float.NEGATIVE_INFINITY, Float.NaN}};
        for (float[] pair : parameters) {
            CaptureClock clock = new CaptureClock();
            clock.configure(pair[0], pair[1]);
            assertEquals(30, run(clock, 30, SECOND / 60L, 0L), pair[0] + "/" + pair[1]);
        }
    }

    @Test
    void neverThrowsAndCountsMatchTheRatesOverRandomSequences() {
        Random random = new Random(0xC1_0C_4B1EL);
        for (int sequence = 0; sequence < 400; sequence++) {
            CaptureClock clock = new CaptureClock();
            float ratio = random.nextInt(8) == 0 ? Float.NaN : 1.0F / (1 + random.nextInt(16));
            float hz = random.nextInt(4) == 0 ? 0.0F : 1.0F + random.nextInt(120);
            clock.configure(ratio, hz);
            double fps = 20.0D + random.nextDouble() * 220.0D;
            long frame = random.nextInt(1000);
            long nanos = random.nextLong(1L << 40);
            long segmentFrames = 0L;
            long segmentNanos = 0L;
            long segmentCaptures = 0L;
            boolean segmentClean = true;
            for (int step = 0; step < 2000; step++) {
                int event = random.nextInt(500);
                if (event == 0) {
                    clock.reset();
                    check(segmentFrames, segmentNanos, segmentCaptures, segmentClean, ratio, hz);
                    segmentFrames = 0L;
                    segmentNanos = 0L;
                    segmentCaptures = 0L;
                    segmentClean = true;
                } else if (event == 1) {
                    frame -= 1 + random.nextInt(50);
                    segmentClean = false;
                } else if (event == 2) {
                    nanos -= 1L + random.nextInt(1_000_000);
                    segmentClean = false;
                } else if (event == 3) {
                    segmentClean = false;
                    for (int paused = random.nextInt(30); paused > 0; paused--) {
                        frame++;
                        nanos += (long) (SECOND / fps);
                        clock.due(frame, nanos, true);
                    }
                } else if (event == 4) {
                    clock.captured(frame, nanos);
                    segmentClean = false;
                }
                frame++;
                long period = (long) (SECOND / fps);
                nanos += period;
                int queries = 1 + random.nextInt(3);
                boolean first = clock.due(frame, nanos, false);
                for (int query = 1; query < queries; query++) {
                    assertEquals(first, clock.due(frame, nanos, false));
                }
                if (first) {
                    clock.captured(frame, nanos);
                    segmentCaptures++;
                }
                segmentFrames++;
                segmentNanos += period;
            }
            check(segmentFrames, segmentNanos, segmentCaptures, segmentClean, ratio, hz);
        }
    }

    private static void check(long frames, long nanos, long captures, boolean clean, float ratio, float hz) {
        if (!clean || frames < 10L) {
            return;
        }
        double perFrame = Float.isNaN(ratio) ? 1.0D : ratio;
        double byFrames = frames * perFrame;
        double byTime = hz <= 0.0F ? Double.MAX_VALUE : nanos * (double) hz / SECOND;
        double expected = Math.min(byFrames, byTime);
        assertTrue(captures <= expected + 2.0D, captures + " captures, at most " + expected);
        assertTrue(captures >= Math.min(expected, frames) * 0.5D - 2.0D, captures + " captures, about " + expected);
    }

    private static int run(CaptureClock clock, int frames, long period, long start) {
        int captures = 0;
        for (int frame = 0; frame < frames; frame++) {
            captures += step(clock, frame, start + frame * period, false) ? 1 : 0;
        }
        return captures;
    }

    private static boolean step(CaptureClock clock, long frame, long nanos, boolean paused) {
        boolean due = clock.due(frame, nanos, paused);
        if (due) {
            clock.captured(frame, nanos);
        }
        return due;
    }
}
