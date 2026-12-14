package art.arcane.optics.scan;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import art.arcane.optics.math.CellKeys;
import static org.junit.jupiter.api.Assertions.assertTrue;
import art.arcane.optics.view.WorldChangeTracker;

class ProjectorResampleScheduleTest {
    private static final ResampleSchedule.Cadence CADENCE = new ResampleSchedule.Cadence(1, 4, 4, 1);
    private static final ViewCadence STANDARD_VIEW = new ViewCadence(64, 60, 10, true);

    @Test
    void editsDuringDeliveryRemainPendingAndCannotDelayTheFullRefresh() {
        var tracker = new WorldChangeTracker();
        var world = UUID.randomUUID();
        var footprint = new RemoteFootprint();
        footprint.record(-1, 64, 16);
        var schedule = new ResampleSchedule(() -> STANDARD_VIEW, () -> tracker, () -> CADENCE);
        schedule.consumeForcedResample(true);
        schedule.noteSourceViewRevision(7);
        tracker.markChanged(world, -1, 64, 16);
        tracker.markChanged(world, -1, 64, 16);
        tracker.markChanged(world, 1000, 64, 16);
        schedule.beginBlockPass(4);
        assertTrue(schedule.stableResample(true, 7, false, world, 0, 0, footprint));
        var edits = schedule.pendingBlocks(world, footprint, 7);
        assertEquals(1, edits.keys().size());
        assertTrue(edits.keys().contains(CellKeys.pack(-1, 64, 16)));
        tracker.markChanged(world, -2, 64, 16);
        schedule.acceptBlocks(edits);
        schedule.beginBlockPass(8);
        assertTrue(schedule.stableResample(true, 7, false, world, 0, 0, footprint));
        var second = schedule.pendingBlocks(world, footprint, 7);
        assertEquals(1, second.keys().size());
        assertTrue(second.keys().contains(CellKeys.pack(-2, 64, 16)));
        assertNull(schedule.pendingBlocks(world, footprint, 8));
        schedule.acceptBlocks(second);
        schedule.beginBlockPass(1200);
        assertTrue(schedule.stableResample(true, 7, false, world, 0, 0, footprint));
        assertNull(schedule.pendingBlocks(world, footprint, 7));
    }

    @Test
    void sectionColumnOrLostHistoryCannotBeTreatedAsPointEdits() {
        for (int mode = 0; mode < 3; mode++) {
            var tracker = new WorldChangeTracker();
            var world = UUID.randomUUID();
            var footprint = new RemoteFootprint();
            footprint.record(0, 64, 0);
            var schedule = new ResampleSchedule(() -> STANDARD_VIEW, () -> tracker, () -> CADENCE);
            schedule.consumeForcedResample(true);
            schedule.noteSourceViewRevision(0);
            if (mode == 0) tracker.markSectionChanged(world, 0, 4, 0);
            if (mode == 1) tracker.markChanged(world, 0, 0);
            if (mode == 2) tracker.clearWorld(world);
            tracker.markChanged(world, 0, 64, 0);
            schedule.beginBlockPass(4);
            assertTrue(schedule.stableResample(true, 0, false, world, 0, 0, footprint));
            assertNull(schedule.pendingBlocks(world, footprint, 0));
        }
    }

    @Test
    void unchangedRemoteRevisionDoesNotTriggerPeriodicResamples() {
        ResampleSchedule schedule = new ResampleSchedule(() -> STANDARD_VIEW,
            () -> null, () -> CADENCE);
        long revision = 7L;

        assertTrue(schedule.stableResample(false, revision, true, null, 0.0D, 0.0D, new RemoteFootprint()));
        schedule.noteSourceViewRevision(revision);

        for (int pass = 0; pass < 2_000; pass++) {
            schedule.beginBlockPass(schedule.passCount() + 1L);
            assertFalse(schedule.stableResample(true, revision, true, null, 0.0D, 0.0D, new RemoteFootprint()));
        }
    }

    @Test
    void farDestinationChurnNeverForcesACadenceResampleAndNearChangesWaitForTheCadence() {
        WorldChangeTracker tracker = new WorldChangeTracker();
        UUID worldId = UUID.nameUUIDFromBytes("resample-churn".getBytes(StandardCharsets.UTF_8));
        RemoteFootprint footprint = new RemoteFootprint();
        footprint.record(8, 64, 8);
        ResampleSchedule schedule = new ResampleSchedule(() -> STANDARD_VIEW,
            () -> tracker, () -> CADENCE);

        assertTrue(schedule.stableResample(false, 0L, false, worldId, 8.0D, 8.0D, footprint));
        assertTrue(schedule.consumeForcedResample(true));
        schedule.noteSourceViewRevision(0L);

        int forced = 0;
        for (int pass = 1; pass <= 120; pass++) {
            for (int change = 0; change < 5_000; change++) {
                tracker.markChanged(worldId, 1_600 + (change & 63), 64, 1_600 + (change >> 6));
            }
            schedule.beginBlockPass(schedule.passCount() + 1L);
            if (schedule.stableResample(true, 0L, false, worldId, 8.0D, 8.0D, footprint)) {
                forced++;
                schedule.consumeForcedResample(true);
            }
        }
        assertEquals(0, forced, "churn outside the footprint must not force cadence resamples");

        schedule.consumeForcedResample(true);
        schedule.beginBlockPass(schedule.passCount() + 1L);
        tracker.markChanged(worldId, 8, 64, 8);
        long passes = schedule.passCount();
        int passesUntilForced = 0;
        while (!schedule.stableResample(true, 0L, false, worldId, 8.0D, 8.0D, footprint)) {
            passesUntilForced++;
            assertTrue(passesUntilForced < 8, "a change inside the footprint must force the next cadence pass");
            schedule.beginBlockPass(schedule.passCount() + 1L);
        }
        assertEquals(0L, (passes + passesUntilForced) % 4L, "the forced resample lands on a cadence pass");
        schedule.consumeForcedResample(true);
        for (int pass = 0; pass < 12; pass++) {
            schedule.beginBlockPass(schedule.passCount() + 1L);
            assertFalse(schedule.stableResample(true, 0L, false, worldId, 8.0D, 8.0D, footprint));
        }
    }

    @Test
    void sparseSelectionsUseElapsedTicksAndRetainDirtyChangesUntilConsumed() {
        WorldChangeTracker tracker = new WorldChangeTracker();
        UUID worldId = UUID.nameUUIDFromBytes("sparse-resample".getBytes(StandardCharsets.UTF_8));
        RemoteFootprint footprint = new RemoteFootprint();
        footprint.record(8, 64, 8);
        ResampleSchedule schedule = new ResampleSchedule(() -> new ViewCadence(16, 60, 10, false),
            () -> tracker, () -> CADENCE);
        schedule.beginBlockPass(1L);
        assertTrue(schedule.stableResample(false, 0L, false, worldId, 8.0D, 8.0D, footprint));
        schedule.consumeForcedResample(true);
        schedule.noteSourceViewRevision(0L);
        tracker.markChanged(worldId, 8, 64, 8);

        for (long tick : new long[] {21L, 41L, 60L}) {
            schedule.beginBlockPass(tick);
            assertFalse(schedule.stableResample(true, 0L, false, worldId, 8.0D, 8.0D, footprint));
            assertTrue(schedule.destinationChangePending());
        }
        schedule.beginBlockPass(61L);
        assertTrue(schedule.stableResample(true, 0L, false, worldId, 8.0D, 8.0D, footprint));
        assertTrue(schedule.destinationChangePending());
        schedule.consumeForcedResample(true);
        assertFalse(schedule.destinationChangePending());
        schedule.beginBlockPass(61L);
        assertFalse(schedule.stableResample(true, 0L, false, worldId, 8.0D, 8.0D, footprint));
        assertEquals(6L, schedule.passCount());
    }

    @Test
    void irregularSelectionsRefreshAfterDeadlineWithoutModuloAlignment() {
        WorldChangeTracker tracker = new WorldChangeTracker();
        UUID worldId = UUID.nameUUIDFromBytes("irregular-resample".getBytes(StandardCharsets.UTF_8));
        RemoteFootprint footprint = new RemoteFootprint();
        footprint.record(8, 64, 8);
        ResampleSchedule schedule = new ResampleSchedule(() -> STANDARD_VIEW, () -> tracker, () -> CADENCE);
        schedule.beginBlockPass(7L);
        schedule.consumeForcedResample(true);
        schedule.noteSourceViewRevision(0L);
        tracker.markChanged(worldId, 8, 64, 8);
        schedule.beginBlockPass(10L);
        assertFalse(schedule.stableResample(true, 0L, false, worldId, 8.0D, 8.0D, footprint));
        schedule.beginBlockPass(13L);
        assertTrue(schedule.stableResample(true, 0L, false, worldId, 8.0D, 8.0D, footprint));
        schedule.consumeForcedResample(true);
        tracker.markChanged(worldId, 1_600, 64, 1_600);
        schedule.beginBlockPass(57L);
        assertFalse(schedule.stableResample(true, 0L, false, worldId, 8.0D, 8.0D, footprint));
        schedule.beginBlockPass(1_214L);
        assertTrue(schedule.stableResample(true, 0L, false, worldId, 8.0D, 8.0D, footprint));
    }

    @Test
    void destinationChangeStaysPendingUntilTheForcedResample() {
        WorldChangeTracker tracker = new WorldChangeTracker();
        UUID worldId = UUID.nameUUIDFromBytes("resample-pending".getBytes(StandardCharsets.UTF_8));
        RemoteFootprint footprint = new RemoteFootprint();
        footprint.record(8, 64, 8);
        ResampleSchedule schedule = new ResampleSchedule(() -> STANDARD_VIEW, () -> tracker, () -> CADENCE);
        schedule.stableResample(false, 0L, false, worldId, 8.0D, 8.0D, footprint);
        schedule.consumeForcedResample(true);
        schedule.noteSourceViewRevision(0L);
        schedule.beginBlockPass(schedule.passCount() + 1L);
        assertFalse(schedule.stableResample(true, 0L, false, worldId, 8.0D, 8.0D, footprint));
        assertFalse(schedule.destinationChangePending());

        tracker.markChanged(worldId, 8, 64, 8);
        schedule.beginBlockPass(schedule.passCount() + 1L);
        assertFalse(schedule.stableResample(true, 0L, false, worldId, 8.0D, 8.0D, footprint));
        assertTrue(schedule.destinationChangePending(), "a change inside the footprint waits for the cadence pass");
        do {
            schedule.beginBlockPass(schedule.passCount() + 1L);
        } while (!schedule.stableResample(true, 0L, false, worldId, 8.0D, 8.0D, footprint));
        assertTrue(schedule.destinationChangePending());
        schedule.consumeForcedResample(true);
        assertFalse(schedule.destinationChangePending(), "the forced resample settles the pending change");
    }

    @Test
    void cadenceIntervalsFollowTheSuppliedRefreshInterval() {
        WorldChangeTracker tracker = new WorldChangeTracker();
        UUID worldId = UUID.nameUUIDFromBytes("resample-cadence".getBytes(StandardCharsets.UTF_8));
        RemoteFootprint footprint = new RemoteFootprint();
        footprint.record(8, 64, 8);
        ResampleSchedule schedule = new ResampleSchedule(() -> STANDARD_VIEW,
            () -> tracker, () -> new ResampleSchedule.Cadence(2, 8, 4, 1));
        schedule.stableResample(false, 0L, false, worldId, 8.0D, 8.0D, footprint);
        schedule.consumeForcedResample(true);
        schedule.noteSourceViewRevision(0L);

        tracker.markChanged(worldId, 8, 64, 8);
        int passesUntilForced = 0;
        do {
            schedule.beginBlockPass((schedule.passCount() + 1L) * 2L);
            passesUntilForced++;
        } while (!schedule.stableResample(true, 0L, false, worldId, 8.0D, 8.0D, footprint));
        assertEquals(4, passesUntilForced, "an 8 tick cadence at a 2 tick refresh interval resamples every 4 passes");
        assertTrue(schedule.lightingUpdatePass(true), "lighting refreshes every 2 passes at a 4 tick interval");
        schedule.beginBlockPass((schedule.passCount() + 1L) * 2L);
        assertFalse(schedule.lightingUpdatePass(true));
    }

    @Test
    void invalidatedDestinationForcesTheNextResample() {
        WorldChangeTracker tracker = new WorldChangeTracker();
        UUID worldId = UUID.nameUUIDFromBytes("resample-invalidate".getBytes(StandardCharsets.UTF_8));
        RemoteFootprint footprint = new RemoteFootprint();
        footprint.record(8, 64, 8);
        ResampleSchedule schedule = new ResampleSchedule(() -> STANDARD_VIEW,
            () -> tracker, () -> CADENCE);
        schedule.stableResample(false, 0L, false, worldId, 8.0D, 8.0D, footprint);
        schedule.consumeForcedResample(true);
        schedule.noteSourceViewRevision(0L);
        schedule.beginBlockPass(schedule.passCount() + 1L);
        assertFalse(schedule.consumeForcedResample(schedule.stableResample(true, 0L, false, worldId, 8.0D, 8.0D, footprint)));

        schedule.invalidateDestination();
        schedule.beginBlockPass(schedule.passCount() + 1L);
        assertTrue(schedule.stableResample(true, 0L, false, worldId, 8.0D, 8.0D, footprint));
        assertTrue(schedule.consumeForcedResample(false));
        assertFalse(schedule.isRemoteResamplePending());
    }

    @Test
    void cadenceIsReadOncePerBlockPassAndReloadsTakeEffectOnTheNextPass() {
        WorldChangeTracker tracker = new WorldChangeTracker();
        UUID worldId = UUID.nameUUIDFromBytes("resample-cadence".getBytes(StandardCharsets.UTF_8));
        RemoteFootprint footprint = new RemoteFootprint();
        footprint.record(8, 64, 8);
        AtomicInteger reads = new AtomicInteger();
        AtomicReference<ResampleSchedule.Cadence> configured = new AtomicReference<>(CADENCE);
        ResampleSchedule schedule = new ResampleSchedule(() -> STANDARD_VIEW, () -> tracker, () -> {
            reads.incrementAndGet();
            return configured.get();
        });
        schedule.stableResample(false, 0L, false, worldId, 8.0D, 8.0D, footprint);
        schedule.noteSourceViewRevision(0L);

        for (int pass = 0; pass < 10; pass++) {
            schedule.beginBlockPass(schedule.passCount() + 1L);
            schedule.stableResample(true, 0L, false, worldId, 8.0D, 8.0D, footprint);
            schedule.lightingUpdatePass(true);
            schedule.entityUpdateDue();
        }
        assertEquals(10, reads.get());

        schedule.beginBlockPass(schedule.passCount() + 1L);
        assertFalse(schedule.lightingUpdatePass(true));
        configured.set(new ResampleSchedule.Cadence(4, 8, 4, 1));
        assertFalse(schedule.lightingUpdatePass(true));
        schedule.beginBlockPass(schedule.passCount() + 1L);
        assertTrue(schedule.lightingUpdatePass(true));
    }
}
