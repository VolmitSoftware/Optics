package art.arcane.optics.claim;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class ClaimOwnershipTest {
    private final UUID a = new UUID(1, 1);
    private final UUID b = new UUID(2, 2);
    private final ClaimSet<Cell> claims = new ClaimSet<>();
    private final Cell dark = new Cell(false);
    private final Cell bright = new Cell(true);

    private record Cell(boolean isFullBright) implements Claim<Cell> {
        public boolean isHeld() { return false; }
        public boolean isMaskAir() { return false; }
        public boolean sameBlock(Cell other) { return true; }
        public boolean sameLightSource(Cell other) { return equals(other); }
    }

    private static Long2ObjectOpenHashMap<Cell> layer(Cell cell) {
        var map = new Long2ObjectOpenHashMap<Cell>();
        for (long key : new long[]{0, -1, Long.MIN_VALUE, Long.MAX_VALUE}) map.put(key, cell);
        return map;
    }

    @Test
    void firstViewHonorsStagedRemovalAndIsolatesRepairKeysFromLightKeys() {
        var staged = new LongOpenHashSet();
        var view = layer(dark);
        var updated = layer(bright);
        updated.remove(-1L);
        updated.put(42L, dark);
        claims.stagePortalClaims(a, "a", 1, view, staged);
        claims.stagePortalDelta(a, "a", 1, new ClaimSet.ClaimDelta<>(view, updated,
            updated.keySet(), LongSets.singleton(-1L)), staged);
        assertTrue(claims.isEmpty());
        var result = claims.resolveStaged(staged);
        assertTrue(staged.contains(-1L));
        assertEquals(updated.keySet(), result.getPacketChangeKeys());
        assertEquals(updated, claims.getWinningClaims());
        assertEquals(4, result.getWinnerChanges());
        assertEquals(0, result.getReverts());
        assertTrue(claims.hasFullBrightClaims());
        staged.clear();
        result.getPacketChangeKeys().add(27L);
        assertEquals(updated.keySet(), result.getDirtyLightingKeys());
        assertEquals(5, result.getPacketChangeKeys().size());
        claims.stagePortalRelease(a, staged);
        assertEquals(4, claims.resolveStaged(staged).getReverts());
        assertFalse(claims.hasFullBrightClaims());
    }

    @Test
    void detachedKeysSurviveSameFrameReplacementWithoutChangingPublishedWinners() {
        var original = layer(bright);
        claims.replacePortalClaims(a, "a", 1, original);
        var detached = claims.detachPortal(a);
        assertFalse(claims.hasPortals());
        assertFalse(claims.isEmpty());
        assertTrue(claims.detachPortal(a).isEmpty());
        var staged = new LongOpenHashSet();
        var next = new Long2ObjectOpenHashMap<Cell>();
        next.put(0L, dark);
        next.put(53L, bright);
        claims.stagePortalClaims(a, "a", 1, next, staged);
        assertTrue(claims.hasPortals());
        assertEquals(original.keySet(), detached);
        staged.addAll(detached);
        var result = claims.resolveStaged(staged);
        assertEquals(3, result.getReverts());
        assertEquals(1, result.getWinnerChanges());
        assertTrue(result.requiresImmediateLightingUpdate());
        assertEquals(next, claims.getWinningClaims());
    }

    @Test
    void firstViewDoesNotPublishReleasedOrUnscheduledKeys() {
        var staged = new LongOpenHashSet();
        claims.stagePortalClaims(a, "a", 1, layer(bright), staged);
        claims.stagePortalRelease(a, staged);
        var other = LongOpenHashSet.of(17L);
        var view = new Long2ObjectOpenHashMap<Cell>();
        view.put(17L, dark);
        claims.stagePortalClaims(b, "b", 1, view, other);
        assertEquals(0, claims.resolveStaged(staged).getWinnerChanges());
        assertFalse(claims.hasFullBrightClaims());
        assertTrue(claims.isEmpty());
        assertEquals(1, claims.resolveStaged(other).getWinnerChanges());
        assertTrue(claims.wins(b, 17L, dark));
    }

    @Test
    void sameValuesDifferentOwnersAndUnresolvedReleasesUseThePublishedWinner() {
        var view = layer(dark);
        claims.replacePortalClaims(a, "a", 2, view);
        claims.replacePortalClaims(b, "b", 1, view);
        var staged = new LongOpenHashSet();
        claims.stagePortalRelease(b, staged);
        for (long key : view.keySet()) {
            assertFalse(claims.wins(a, key, dark));
            assertTrue(claims.wins(b, key, new Cell(false)));
            assertFalse(claims.wins(b, key, bright));
            assertFalse(claims.wins(b, key, null));
        }
        claims.resolveStaged(staged);
        assertTrue(claims.wins(a, 0L, new Cell(false)));
        assertFalse(claims.wins(b, 0L, dark));
        assertFalse(claims.wins(a, 99L, dark));
        claims.releasePortal(a);
        assertFalse(claims.wins(a, 0L, dark));
    }

    @Test
    void stagedOwnerReplacementWithSameDataKeepsLightAndCountsOwnership() {
        var view = layer(bright);
        claims.replacePortalClaims(a, "a", 0, view);
        var staged = new LongOpenHashSet();
        claims.stagePortalRelease(a, staged);
        claims.stagePortalClaims(b, "b", 0, view, staged);
        var result = claims.resolveStaged(staged);
        assertEquals(4, result.getWinnerChanges());
        assertTrue(result.getDirtyLightingKeys().isEmpty());
        assertTrue(result.getPacketChangeKeys().isEmpty());
        assertTrue(claims.hasFullBrightClaims());

        var changed = claims.replacePortalClaims(a, "a", 0, layer(dark));
        assertEquals(4, changed.getWinnerChanges());
        assertTrue(changed.requiresImmediateLightingUpdate());
        assertFalse(claims.hasFullBrightClaims());
        assertEquals(4, claims.releasePortal(a).getWinnerChanges());
        assertEquals(4, claims.releasePortal(b).getReverts());
        assertTrue(claims.isEmpty());
        assertFalse(claims.hasFullBrightClaims());
    }

    @Test
    void priorityAndDataDeltaResolveEachConflictOnceAndDrainDisplacements() {
        var view = layer(dark);
        claims.replacePortalClaims(a, "a", 1, view);
        claims.replacePortalClaims(b, "b", 0, view);
        var lost = new LongOpenHashSet();
        var restored = new LongOpenHashSet();
        assertTrue(claims.drainLosingTransitions(a, lost, restored, true));
        assertEquals(view.keySet(), lost);
        lost.clear();
        var next = view.clone();
        next.put(0, bright);
        var delta = new ClaimSet.ClaimDelta<>(view, next, LongOpenHashSet.of(0L, -1L), LongSets.EMPTY_SET);
        var result = claims.replacePortalDelta(a, "a", 0, delta);
        assertEquals(4, result.getConflicts());
        assertEquals(4, result.getWinnerChanges());
        assertEquals(LongSets.singleton(0L), result.getDirtyLightingKeys());
        assertTrue(claims.drainLosingTransitions(a, lost, restored, false));
        assertTrue(lost.isEmpty());
        assertEquals(view.keySet(), restored);
        restored.clear();
        claims.releasePortal(a);
        assertTrue(claims.drainLosingTransitions(b, lost, restored, false));
        assertEquals(view.keySet(), restored);
        claims.clear();
        assertEquals(4, claims.replacePortalClaims(b, "b", 1, view).getWinnerChanges());
    }
}
