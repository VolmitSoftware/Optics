package art.arcane.optics.plate;

import art.arcane.optics.math.BlockBox;
import art.arcane.optics.math.CellKeys;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import art.arcane.optics.view.WorldChangeTracker;

final class ViewPlateCacheTest {
    private static final UUID WORLD = UUID.fromString("00000000-0000-0000-0000-0000000000aa");

    @Test
    void sharedChangeWatchesTrackExactReachThenFallBackToTheTrackerAfterEviction() {
        WorldChangeTracker tracker = new WorldChangeTracker();
        var cache = new ViewPlateCache<String, String>(tracker, job -> { });
        var box = new BlockBox(-16, -48, 32, 16, 16, 16);
        var key = key("negative");
        var plate = new ViewPlate<>(key, PlateGrid.<String>empty(), 0L, 0L, WORLD, 0, -1, 2, -1, 2, 4096L, null, box);
        publish(cache, plate);
        var watch = plate.changeWatch();
        assertSame(watch, plate.changeWatch());
        tracker.markChanged(WORLD, -8, 128, 37);
        assertFalse(watch.dirty(tracker));
        tracker.markSectionChanged(WORLD, -1, -3, 2);
        assertTrue(watch.dirty(tracker));
        cache.invalidate(key);

        var replacement = new ViewPlate<>(key, PlateGrid.<String>empty(), 0L, 0L, WORLD, tracker.currentVersion(),
            -1, 2, -1, 2, 4096L, null, box);
        publish(cache, replacement);
        var newer = replacement.changeWatch();
        assertTrue(watch.dirty(tracker));
        assertFalse(newer.dirty(tracker));
        cache.invalidate(key);
        assertFalse(newer.dirty(tracker));
        tracker.markChanged(WORLD, -5, -45, 37);
        assertTrue(newer.dirty(tracker));
    }

    @Test
    void currentReturnsOnlyAPlateWhoseRevisionsMatchAndSchedulesOneRebuildOtherwise() {
        AtomicInteger scheduled = new AtomicInteger();
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(null, job -> scheduled.incrementAndGet());
        ViewPlateKey key = key("a");
        ViewPlate<String> plate = plate(key, 5L, 1L, 100L);
        publish(cache, plate);
        scheduled.set(0);

        assertSame(plate, cache.current(key, 5L, 1L, false, previous -> null));
        assertNull(cache.current(key, 6L, 1L, false, previous -> stubJob(key)));
        assertEquals(1, scheduled.get());
        assertNull(cache.current(key, 6L, 1L, false, previous -> stubJob(key)));
        assertEquals(1, scheduled.get(), "a rebuild already in flight is not scheduled twice");
        assertNull(cache.current(key, 5L, 2L, false, previous -> null), "a transform change invalidates the plate");
    }

    @Test
    void anUrgentRequestMarksTheScheduledJobAndPromotesOneAlreadyInFlight() {
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(null, job -> { });
        ViewPlateKey key = key("a");
        ViewPlateBuilder.Job<String, String> job = stubJob(key);
        assertNull(cache.current(key, 1L, 1L, false, previous -> job));
        assertFalse(job.urgent());

        assertNull(cache.current(key, 1L, 1L, true, previous -> stubJob(key)));
        assertTrue(job.urgent(), "a first attendance promotes the build already in flight");

        ViewPlateKey other = key("b");
        ViewPlateBuilder.Job<String, String> urgent = stubJob(other);
        assertNull(cache.current(other, 1L, 1L, true, previous -> urgent));
        assertTrue(urgent.urgent(), "a first attendance schedules its build as urgent");
        ViewPlateKey plain = key("c");
        ViewPlateBuilder.Job<String, String> budgeted = stubJob(plain);
        assertNull(cache.current(plain, 1L, 1L, false, previous -> budgeted));
        assertFalse(budgeted.urgent());
    }

    @Test
    void aSettledPlateIsServedForeverWithoutARebuild() {
        AtomicLong clock = new AtomicLong(1_000_000_000_000L);
        AtomicInteger scheduled = new AtomicInteger();
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(null, job -> scheduled.incrementAndGet(), clock::get);
        ViewPlateKey key = key("settled");
        ViewPlate<String> plate = plate(key, 1L, 1L, 100L);
        publish(cache, plate);
        scheduled.set(0);

        for (int minute = 0; minute < 60; minute++) {
            clock.addAndGet(60_000_000_000L);
            assertSame(plate, cache.current(key, 1L, 1L, false, previous -> stubJob(key)));
        }
        assertEquals(0, scheduled.get(), "unchanged content is never rebuilt on a timer");
    }

    @Test
    void aHeldPlateStaysHoweverLongItGoesUnreadAndWhateverTheCacheHolds() {
        AtomicLong clock = new AtomicLong(1_000_000_000_000L);
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(null, job -> { }, clock::get);
        List<PlateLease> leases = new ArrayList<PlateLease>();
        for (int index = 0; index < 4_000; index++) {
            ViewPlateKey key = key("section-" + index);
            publish(cache, plate(key, 1L, 1L, 10_000L));
            leases.add(cache.hold(key));
        }

        clock.addAndGet(3_600_000_000_000L);
        cache.sweep();

        assertEquals(4_000, cache.size(), "plates a view holds stay through any time unread and any total size");
        assertEquals(40_000_000L, cache.bytes());
        for (PlateLease lease : leases) {
            lease.close();
        }
    }

    @Test
    void aPlateNobodyHoldsLeavesOnlyAfterItStopsBeingRead() {
        AtomicLong clock = new AtomicLong(1_000_000_000_000L);
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(null, job -> { }, clock::get);
        ViewPlateKey read = key("read-every-pass");
        ViewPlateKey abandoned = key("abandoned");
        publish(cache, plate(read, 1L, 1L, 100L));
        publish(cache, plate(abandoned, 1L, 1L, 100L));

        for (int second = 0; second < 30; second++) {
            clock.addAndGet(1_000_000_000L);
            assertNotNull(cache.current(read, 1L, 1L, false, previous -> null));
            cache.sweep();
        }

        assertNotNull(cache.peek(read), "a plate read on every pass stays without a lease");
        assertNull(cache.peek(abandoned), "a plate nobody holds or reads is freed");
        assertEquals(cache.peek(read).bytes(), cache.bytes());
    }

    @Test
    void closingTheLastLeaseLetsThePlateGoAndClosingTwiceCountsOnce() {
        AtomicLong clock = new AtomicLong(1_000_000_000_000L);
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(null, job -> { }, clock::get);
        ViewPlateKey key = key("shared");
        publish(cache, plate(key, 1L, 1L, 100L));
        PlateLease first = cache.hold(key);
        PlateLease second = cache.hold(key);

        first.close();
        first.close();
        clock.addAndGet(ViewPlateCache.UNHELD_NANOS * 2);
        cache.sweep();
        assertTrue(cache.held(key), "the second view still holds the section");
        assertNotNull(cache.peek(key));

        second.close();
        clock.addAndGet(ViewPlateCache.UNHELD_NANOS * 2);
        cache.sweep();
        assertFalse(cache.held(key));
        assertNull(cache.peek(key), "the plate leaves once no view holds or reads it");
    }

    @Test
    void aLeaseKeepsThePlateThatReplacesTheOneItWasTakenOn() {
        AtomicLong clock = new AtomicLong(1_000_000_000_000L);
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(null, job -> { }, clock::get);
        ViewPlateKey key = key("patched");
        publish(cache, plate(key, 1L, 1L, 100L));
        PlateLease lease = cache.hold(key);
        ViewPlate<String> patched = plate(key, 1L, 2L, 120L);
        publish(cache, patched);

        clock.addAndGet(ViewPlateCache.UNHELD_NANOS * 100);
        cache.sweep();

        assertSame(patched, cache.peek(key));
        lease.close();
    }

    @Test
    void dirtyDestinationChunksMaskThePlateAndSchedulePatchesFromIt() {
        WorldChangeTracker tracker = new WorldChangeTracker();
        List<ViewPlateBuilder.Job<String, String>> scheduled = new ArrayList<ViewPlateBuilder.Job<String, String>>();
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(tracker, scheduled::add);
        ViewPlateKey key = key("a");
        long version = tracker.currentVersion();
        ViewPlate<String> plate = new ViewPlate<String>(key, PlateGrid.<String>empty(), 1L, 1L, WORLD, version,
            0, 0, 1, 1, 100L, null);
        publish(cache, plate);
        scheduled.clear();

        tracker.markChanged(UUID.fromString("00000000-0000-0000-0000-0000000000bb"), 5, 5);
        assertFalse(plate.dirty(), "changes in another world leave the plate clean");

        tracker.markChanged(WORLD, 20, 20);
        assertSame(plate, cache.peek(key), "a dirty plate keeps serving its clean chunks");
        assertTrue(plate.dirty());
        assertTrue(plate.dirtyChunks().contains(CellKeys.chunkKey(1, 1)));
        assertTrue(ViewPlate.touches(plate.dirtyChunks(), 16, 16));
        assertTrue(ViewPlate.touches(plate.dirtyChunks(), 14, 20), "buried probes two blocks away see the change");
        assertFalse(ViewPlate.touches(plate.dirtyChunks(), 3, 3));

        List<ViewPlate<String>> patchedFrom = new ArrayList<ViewPlate<String>>();
        assertSame(plate, cache.current(key, 1L, 1L, false, previous -> {
            patchedFrom.add(previous);
            return stubJob(key);
        }));
        assertEquals(List.of(plate), patchedFrom, "the patch is built from the dirty plate");
        assertEquals(1, scheduled.size());
        assertTrue(scheduled.getFirst().urgent(), "changed content uses the bounded urgent capture budget");
        assertSame(plate, cache.current(key, 1L, 1L, false, previous -> stubJob(key)));
        assertEquals(1, scheduled.size(), "one patch at a time");

        tracker.markChanged(WORLD, 40, 40);
        assertTrue(plate.dirtyChunks().contains(CellKeys.chunkKey(2, 2)),
            "the neighbouring chunk ring is watched because buried probes reach into it");
    }

    @Test
    void aSectionPlateIsDirtiedOnlyByChangesItsBlocksAndLightReach() {
        WorldChangeTracker tracker = new WorldChangeTracker();
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(tracker, job -> { });
        ViewPlateKey key = key("section");
        BlockBox reach = new BlockBox(15, 63, 15, 18, 18, 18);
        ViewPlate<String> plate = new ViewPlate<String>(key, PlateGrid.<String>empty(), 1L, 1L, WORLD, tracker.currentVersion(),
            0, 0, 2, 2, 100L, null, reach);
        publish(cache, plate);

        tracker.markChanged(WORLD, 20, 120, 20);
        tracker.markChanged(WORLD, 20, 10, 20);
        tracker.markChanged(WORLD, 40, 70, 40);
        tracker.markSectionChanged(WORLD, 1, 7, 1);
        tracker.markSectionChanged(WORLD, 3, 4, 1);
        assertFalse(plate.dirty(), "block and light changes in the plate's chunks but outside its section leave it clean");

        tracker.markSectionChanged(WORLD, 1, 4, 1);
        assertTrue(plate.dirty(), "a light change in the section dirties it");

        ViewPlateKey other = key("other-section");
        ViewPlate<String> second = new ViewPlate<String>(other, PlateGrid.<String>empty(), 1L, 1L, WORLD, tracker.currentVersion(),
            0, 0, 2, 2, 100L, null, reach);
        publish(cache, second);
        tracker.markChanged(WORLD, 32, 64, 20);
        assertTrue(second.dirty(), "a neighbour one block past the section can change its culled faces");

        ViewPlateKey third = key("column");
        ViewPlate<String> columnPlate = new ViewPlate<String>(third, PlateGrid.<String>empty(), 1L, 1L, WORLD, tracker.currentVersion(),
            0, 0, 2, 2, 100L, null, reach);
        publish(cache, columnPlate);
        tracker.markChanged(WORLD, 20, 20);
        assertTrue(columnPlate.dirty(), "a whole-column change such as new biomes reaches every section of it");
    }

    @Test
    void aSectionPlateCatchesUpOnlyOnChangesInItsReachMadeWhileItWasBuilt() {
        WorldChangeTracker tracker = new WorldChangeTracker();
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(tracker, job -> { });
        BlockBox reach = new BlockBox(15, 63, 15, 18, 18, 18);
        long builtAt = tracker.currentVersion();
        tracker.markChanged(WORLD, 20, 200, 20);
        tracker.markSectionChanged(WORLD, 1, 9, 1);
        ViewPlate<String> clean = new ViewPlate<String>(key("clean"), PlateGrid.<String>empty(), 1L, 1L, WORLD, builtAt,
            0, 0, 2, 2, 100L, null, reach);
        publish(cache, clean);
        assertFalse(clean.dirty(), "changes elsewhere in its columns during the build leave it clean");

        tracker.markChanged(WORLD, 20, 70, 20);
        ViewPlate<String> stale = new ViewPlate<String>(key("stale"), PlateGrid.<String>empty(), 1L, 1L, WORLD, builtAt,
            0, 0, 2, 2, 100L, null, reach);
        publish(cache, stale);
        assertTrue(stale.dirty(), "a change inside its reach during the build dirties it on publication");
    }

    @Test
    void aLargePlateIsBuiltPublishedAndServedWithoutRebuilds() {
        List<ViewPlateBuilder.Job<String, String>> scheduled = new ArrayList<ViewPlateBuilder.Job<String, String>>();
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(null, scheduled::add);
        ViewPlateKey key = key("mirror");

        assertNull(cache.current(key, 1L, 9L, false, previous -> predictedJob(key, 500_000_000L)));
        assertEquals(1, scheduled.size());

        ViewPlate<String> large = plate(key, 1L, 9L, 500_000_000L);
        cache.publish(scheduled.get(0), large);

        assertSame(large, cache.current(key, 1L, 9L, false, previous -> predictedJob(key, 500_000_000L)));
        assertSame(large, cache.current(key, 1L, 9L, false, previous -> predictedJob(key, 500_000_000L)));
        assertEquals(1, scheduled.size(), "the served plate is not evicted and rebuilt");
        assertEquals(500_000_000L, cache.bytes());
    }

    @Test
    void invalidatingATargetDropsOnlyThatRoutesPlates() {
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(null, job -> { });
        UUID portal = UUID.randomUUID();
        ViewPlateKey oldFront = new ViewPlateKey(portal, "overworld", true, 0, 11L);
        ViewPlateKey oldBack = new ViewPlateKey(portal, "overworld", false, 0, 11L);
        ViewPlateKey current = new ViewPlateKey(portal, "overworld", true, 0, 12L);
        ViewPlateKey otherPortal = new ViewPlateKey(UUID.randomUUID(), "overworld", true, 0, 11L);
        publish(cache, plate(oldFront, 1L, 1L, 100L));
        publish(cache, plate(oldBack, 1L, 1L, 100L));
        publish(cache, plate(current, 1L, 1L, 100L));
        publish(cache, plate(otherPortal, 1L, 1L, 100L));

        cache.invalidateTarget(portal, 11L);

        assertNull(cache.peek(oldFront));
        assertNull(cache.peek(oldBack));
        assertNotNull(cache.peek(current));
        assertNotNull(cache.peek(otherPortal));
    }

    @Test
    void aTrackedChangeMasksTheServedPlateOnTheLookupThatFollowsIt() {
        WorldChangeTracker tracker = new WorldChangeTracker();
        List<ViewPlateBuilder.Job<String, String>> scheduled = new ArrayList<ViewPlateBuilder.Job<String, String>>();
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(tracker, scheduled::add);
        ViewPlateKey key = key("rtp");
        ViewPlate<String> plate = new ViewPlate<String>(key, PlateGrid.<String>empty(), 1L, 1L, WORLD, tracker.currentVersion(),
            0, 0, 1, 1, 100L, null);
        publish(cache, plate);
        scheduled.clear();
        assertSame(plate, cache.current(key, 1L, 1L, false, previous -> stubJob(key)));
        assertTrue(scheduled.isEmpty(), "a clean plate is served without a rebuild");

        tracker.markChanged(WORLD, 20, 20);
        List<ViewPlate<String>> patchedFrom = new ArrayList<ViewPlate<String>>();

        assertSame(plate, cache.current(key, 1L, 1L, false, previous -> {
            patchedFrom.add(previous);
            return stubJob(key);
        }));
        assertTrue(plate.dirty(), "the change itself masks the chunk before any lookup or sweep runs");
        assertNull(plate.cleanCell(0L, 20, 20), "cells of the changed chunk are sampled live on this pass");
        assertEquals(List.of(plate), patchedFrom, "the same lookup schedules the patch");
        assertEquals(1, scheduled.size());
    }

    @Test
    void aPlateWhoseChangesTheTrackerForgotBeforeItsPublicationIsRebuiltFromScratch() {
        WorldChangeTracker tracker = new WorldChangeTracker();
        List<ViewPlateBuilder.Job<String, String>> scheduled = new ArrayList<ViewPlateBuilder.Job<String, String>>();
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(tracker, scheduled::add);
        ViewPlateKey key = key("mirror");
        ViewPlate<String> stale = new ViewPlate<String>(key, PlateGrid.<String>empty(), 1L, 1L, WORLD, tracker.currentVersion(),
            0, 0, 1, 1, 100L, null);
        for (int chunk = 0; chunk <= 8192; chunk++) {
            tracker.markChanged(WORLD, 10_000 + (chunk << 4), 0);
        }
        publish(cache, stale);
        assertNull(cache.peek(key), "a plate whose dirt since its build is unknown is not installed");
        scheduled.clear();
        List<ViewPlate<String>> rebuiltFrom = new ArrayList<ViewPlate<String>>();

        assertNull(cache.current(key, 1L, 1L, false, previous -> {
            rebuiltFrom.add(previous);
            return stubJob(key);
        }));
        assertNull(cache.peek(key));
        assertEquals(1, scheduled.size());
        assertEquals(1, rebuiltFrom.size());
        assertNull(rebuiltFrom.get(0), "the rebuild cannot patch a plate whose dirt is unknown");
    }

    @Test
    void aFailedBuildBacksOffInsteadOfReschedulingOnTheNextPass() {
        List<ViewPlateBuilder.Job<String, String>> scheduled = new ArrayList<ViewPlateBuilder.Job<String, String>>();
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(null, scheduled::add);
        ViewPlateKey key = key("rtp");
        assertNull(cache.current(key, 1L, 1L, false, previous -> stubJob(key)));
        assertEquals(1, scheduled.size());

        cache.buildFailed(scheduled.get(0));

        assertFalse(cache.isBuilding(scheduled.get(0)));
        assertNull(cache.current(key, 1L, 1L, false, previous -> stubJob(key)));
        assertEquals(1, scheduled.size(), "the failed capture is not re-leased on the very next pass");
    }

    @Test
    void invalidatingThePortalForgetsItsFailureBackoff() {
        List<ViewPlateBuilder.Job<String, String>> scheduled = new ArrayList<ViewPlateBuilder.Job<String, String>>();
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(null, scheduled::add);
        UUID portal = UUID.randomUUID();
        ViewPlateKey key = new ViewPlateKey(portal, "overworld", true, 0, 5L);
        assertNull(cache.current(key, 1L, 1L, false, previous -> stubJob(key)));
        cache.buildFailed(scheduled.get(0));

        cache.invalidatePortal(portal);

        assertNull(cache.current(key, 1L, 1L, false, previous -> stubJob(key)));
        assertEquals(2, scheduled.size(), "a reconfigured portal builds again right away");
    }

    @Test
    void invalidatingATargetCancelsItsInFlightBuildAndDropsItsLatePublish() {
        List<ViewPlateBuilder.Job<String, String>> scheduled = new ArrayList<ViewPlateBuilder.Job<String, String>>();
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(null, scheduled::add);
        UUID portal = UUID.randomUUID();
        ViewPlateKey retired = new ViewPlateKey(portal, "overworld", true, 0, 11L);
        ViewPlateKey live = new ViewPlateKey(portal, "overworld", true, 0, 12L);
        assertNull(cache.current(retired, 1L, 1L, false, previous -> stubJob(retired)));
        assertNull(cache.current(live, 1L, 1L, false, previous -> stubJob(live)));
        ViewPlateBuilder.Job<String, String> retiredJob = scheduled.get(0);
        ViewPlateBuilder.Job<String, String> liveJob = scheduled.get(1);

        cache.invalidateTarget(portal, 11L);

        assertFalse(cache.isBuilding(retiredJob), "the retired route's capture is no longer wanted");
        assertTrue(cache.isBuilding(liveJob));
        cache.publish(retiredJob, plate(retired, 1L, 1L, 100L));
        assertNull(cache.peek(retired), "a plate finished for a retired route is dropped");
        assertEquals(0L, cache.bytes());
    }

    @Test
    void invalidatingAPortalCancelsEveryInFlightBuildOfIt() {
        List<ViewPlateBuilder.Job<String, String>> scheduled = new ArrayList<ViewPlateBuilder.Job<String, String>>();
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(null, scheduled::add);
        UUID portal = UUID.randomUUID();
        ViewPlateKey front = new ViewPlateKey(portal, "overworld", true, 0, 0L);
        assertNull(cache.current(front, 1L, 1L, false, previous -> stubJob(front)));

        cache.invalidatePortal(portal);

        assertFalse(cache.isBuilding(scheduled.get(0)));
        assertNull(cache.current(front, 1L, 1L, false, previous -> stubJob(front)));
        assertEquals(2, scheduled.size(), "the portal's next pass schedules a fresh build");
    }

    @Test
    void aStaleBuildCannotPublishOverOrCancelTheBuildThatReplacedIt() {
        List<ViewPlateBuilder.Job<String, String>> scheduled = new ArrayList<ViewPlateBuilder.Job<String, String>>();
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(null, scheduled::add);
        UUID portal = UUID.randomUUID();
        ViewPlateKey key = new ViewPlateKey(portal, "overworld", true, 0, 0L);
        assertNull(cache.current(key, 1L, 1L, false, previous -> stubJob(key)));
        ViewPlateBuilder.Job<String, String> stale = scheduled.get(0);
        cache.invalidatePortal(portal);
        assertNull(cache.current(key, 1L, 2L, false, previous -> stubJob(key)));
        ViewPlateBuilder.Job<String, String> replacement = scheduled.get(1);

        cache.buildFailed(stale);
        cache.publish(stale, plate(key, 1L, 1L, 100L));

        assertNull(cache.peek(key));
        assertTrue(cache.isBuilding(replacement), "the stale build's outcome leaves the replacement in flight");
        ViewPlate<String> fresh = plate(key, 1L, 2L, 100L);
        cache.publish(replacement, fresh);
        assertSame(fresh, cache.current(key, 1L, 2L, false, previous -> stubJob(key)));
        assertEquals(2, scheduled.size());
    }

    private static <W> void publish(ViewPlateCache<String, W> cache, ViewPlate<String> plate) {
        ViewPlateBuilder.Job<String, W> job = resultJob(plate);
        cache.current(plate.key(), plate.destinationRevision(), plate.transformRevision(), false, previous -> job);
        cache.publish(job, plate);
    }

    private static <W> ViewPlateBuilder.Job<String, W> resultJob(ViewPlate<String> plate) {
        return new ViewPlateBuilder.Job<String, W>(plate.key()) {
            @Override
            public boolean step(int cellBudget) {
                return true;
            }

            @Override
            public ViewPlate<String> result() {
                return plate;
            }
        };
    }

    private static ViewPlateKey key(String name) {
        return new ViewPlateKey(UUID.nameUUIDFromBytes(name.getBytes()), name, true, 0, 0L);
    }

    private static ViewPlate<String> plate(ViewPlateKey key, long destinationRevision, long transformRevision, long bytes) {
        return new ViewPlate<String>(key, PlateGrid.<String>empty(), destinationRevision, transformRevision, null,
            Long.MIN_VALUE, 0, 0, 0, 0, bytes, null);
    }

    private static ViewPlateBuilder.Job<String, String> predictedJob(ViewPlateKey key, long predictedBytes) {
        return new ViewPlateBuilder.Job<String, String>(key) {
            @Override
            public long predictedBytes() {
                return predictedBytes;
            }

            @Override
            public boolean step(int cellBudget) {
                return true;
            }

            @Override
            public ViewPlate<String> result() {
                return null;
            }
        };
    }

    private static ViewPlateBuilder.Job<String, String> stubJob(ViewPlateKey key) {
        return new ViewPlateBuilder.Job<String, String>(key) {
            @Override
            public boolean step(int cellBudget) {
                return true;
            }

            @Override
            public ViewPlate<String> result() {
                return null;
            }
        };
    }
}
