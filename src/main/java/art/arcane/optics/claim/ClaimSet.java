package art.arcane.optics.claim;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import it.unimi.dsi.fastutil.objects.ObjectIterator;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

public final class ClaimSet<C extends Claim<C>> {
    private static final double PRIORITY_EPSILON = 1.0E-7D;

    public record ClaimDelta<C>(Long2ObjectMap<C> previousClaims,
                      Long2ObjectMap<C> claims,
                      LongSet changedKeys,
                      LongSet removedKeys) {
    }

    private final Map<UUID, PortalClaims<C>> portals;
    // A single portal normally owns the entire view. Store only exceptions to
    // that owner, retaining UUIDs so a staged release never pins a retired map.
    private UUID defaultOwner;
    private final Long2ObjectOpenHashMap<UUID> otherOwners = new Long2ObjectOpenHashMap<>(8);
    private final Long2ObjectOpenHashMap<C> winningClaims;
    private PortalClaims<C> solePortal;
    private final LongOpenHashSet contestedKeys;
    private final LongArrayList affectedScratch;
    private final WinnerChoice<C> winnerScratch;
    private int fullBrightWinnerCount;

    public ClaimSet() {
        this.portals = new HashMap<UUID, PortalClaims<C>>();
        this.winningClaims = new Long2ObjectOpenHashMap<C>(256);
        this.contestedKeys = new LongOpenHashSet(16);
        this.affectedScratch = new LongArrayList(256);
        this.winnerScratch = new WinnerChoice<C>();
        this.fullBrightWinnerCount = 0;
    }

    public Result replacePortalClaims(UUID portalId,
                                                 String tieKey,
                                                 double priorityDistance,
                                                 Long2ObjectMap<C> claims) {
        LongArrayList affected = affectedScratch;
        affected.clear();
        replacePortalClaimState(portalId, tieKey, priorityDistance, claims, affected);
        return recomputeAffected(affected);
    }

    public void stagePortalClaims(UUID portalId,
                           String tieKey,
                           double priorityDistance,
                           Long2ObjectMap<C> claims,
                           LongOpenHashSet stagedKeys) {
        replacePortalClaimState(portalId, tieKey, priorityDistance, claims, stagedKeys);
    }

    public Result replacePortalDelta(UUID portalId, String tieKey,
                                                double priorityDistance, ClaimDelta<C> delta) {
        affectedScratch.clear();
        replacePortalDeltaState(portalId, tieKey, priorityDistance, delta, affectedScratch);
        return recomputeAffected(affectedScratch);
    }

    public void stagePortalDelta(UUID portalId, String tieKey, double priorityDistance,
                          ClaimDelta<C> delta, LongOpenHashSet stagedKeys) {
        replacePortalDeltaState(portalId, tieKey, priorityDistance, delta, stagedKeys);
    }

    public Result releasePortal(UUID portalId) {
        LongArrayList affected = affectedScratch;
        affected.clear();
        releasePortalState(portalId, affected);
        return recomputeAffected(affected);
    }

    public void stagePortalRelease(UUID portalId, LongOpenHashSet stagedKeys) {
        releasePortalState(portalId, stagedKeys);
    }

    public Result resolveStaged(LongOpenHashSet stagedKeys) {
        prepareWinners();
        if (solePortal != null && winningClaims.isEmpty() && !stagedKeys.isEmpty()) {
            return resolveFirstView(stagedKeys);
        }
        Result result = new Result(stagedKeys.size());
        LongIterator iterator = stagedKeys.iterator();
        while (iterator.hasNext()) {
            recomputeKey(iterator.nextLong(), result);
        }
        return result;
    }

    private Result resolveFirstView(LongOpenHashSet stagedKeys) {
        // With no previous winners, every surviving key changes both the packet
        // and the light source. Later packet repair must not mutate either input.
        Result result = new Result(stagedKeys.size());
        result.packetChangeKeys = stagedKeys.clone();
        var keys = stagedKeys.iterator();
        while (keys.hasNext()) {
            long key = keys.nextLong();
            C claim = solePortal.claims.get(key);
            if (claim == null) {
                result.packetChangeKeys.remove(key);
                continue;
            }
            winningClaims.put(key, claim);
            if (claim.isFullBright()) fullBrightWinnerCount++;
        }
        if (!winningClaims.isEmpty()) defaultOwner = solePortal.portalId;
        result.winnerChanges = winningClaims.size();
        result.dirtyLightingKeys = result.packetChangeKeys.clone();
        return result;
    }

    private void replacePortalClaimState(UUID portalId,
                                         String tieKey,
                                         double priorityDistance,
                                         Long2ObjectMap<C> claims,
                                         LongCollection affected) {
        if (claims == null || claims.isEmpty()) {
            releasePortalState(portalId, affected);
            return;
        }

        PortalClaims<C> existing = portals.get(portalId);
        PortalClaims<C> portalClaims;
        boolean priorityChanged;
        if (existing == null) {
            portalClaims = new PortalClaims<C>(portalId);
            portals.put(portalId, portalClaims);
            solePortal = portals.size() == 1 ? portalClaims : null;
            priorityChanged = false;
        } else {
            portalClaims = existing;
            priorityChanged = hasPriorityChanged(existing, tieKey, priorityDistance);
        }

        // Incoming open-addressed maps iterate in bucket order. Inserting a
        // large run into a smaller table folds consecutive ranges on top of
        // one another, creating long probe chains before the next resize.
        portalClaims.claims.ensureCapacity(claims.size());
        int previousSize = portalClaims.claims.size();
        // A repeat submission may have no changes. Reserve the large table
        // only once a differing cell actually needs to be staged.
        LongOpenHashSet reserve = affected instanceof LongOpenHashSet set ? set : null;
        int carriedOver = 0;
        ObjectIterator<Long2ObjectMap.Entry<C>> incoming = Long2ObjectMaps.fastIterator(claims);
        while (incoming.hasNext()) {
            Long2ObjectMap.Entry<C> entry = incoming.next();
            long key = entry.getLongKey();
            C nextClaim = entry.getValue();
            C previous = portalClaims.claims.get(key);
            if (previous != null) {
                carriedOver++;
            }
            if (!sameClaim(previous, nextClaim)) {
                portalClaims.claims.put(key, nextClaim);
            } else if (!priorityChanged || !contestedKeys.contains(key)) {
                continue;
            }
            if (reserve != null) {
                reserve.ensureCapacity(reserve.size() + claims.size());
                reserve = null;
            }
            affected.add(key);
        }

        if (carriedOver != previousSize) {
            if (affected instanceof LongOpenHashSet staged) {
                staged.ensureCapacity(staged.size() + previousSize - carriedOver);
            }
            LongIterator existingKeys = portalClaims.claims.keySet().iterator();
            while (existingKeys.hasNext()) {
                long key = existingKeys.nextLong();
                if (!claims.containsKey(key)) {
                    existingKeys.remove();
                    updateLosing(portalClaims, key, false);
                    affected.add(key);
                }
            }
        }

        portalClaims.tieKey = tieKey;
        portalClaims.priorityDistance = priorityDistance;
        portalClaims.submittedClaims = claims;
    }

    private void replacePortalDeltaState(UUID portalId, String tieKey, double priorityDistance,
                                         ClaimDelta<C> delta, LongCollection affected) {
        PortalClaims<C> portalClaims = portals.get(portalId);
        if (portalClaims == null || delta.previousClaims() == null
            || portalClaims.submittedClaims != delta.previousClaims()) {
            replacePortalClaimState(portalId, tieKey, priorityDistance, delta.claims(), affected);
            return;
        }
        if (delta.claims().isEmpty()) {
            releasePortalState(portalId, affected);
            return;
        }
        boolean priorityChanged = hasPriorityChanged(portalClaims, tieKey, priorityDistance);
        portalClaims.claims.ensureCapacity(delta.claims().size());
        if (affected instanceof LongOpenHashSet staged) {
            staged.ensureCapacity(staged.size() + delta.changedKeys().size() + delta.removedKeys().size());
        }
        LongIterator removed = delta.removedKeys().iterator();
        while (removed.hasNext()) {
            long key = removed.nextLong();
            if (delta.claims().containsKey(key)) {
                continue;
            }
            if (portalClaims.claims.remove(key) != null) {
                updateLosing(portalClaims, key, false);
                affected.add(key);
            }
        }
        LongIterator changed = delta.changedKeys().iterator();
        while (changed.hasNext()) {
            long key = changed.nextLong();
            C nextClaim = delta.claims().get(key);
            if (nextClaim == null) {
                continue;
            }
            if (!sameClaim(portalClaims.claims.get(key), nextClaim)) {
                portalClaims.claims.put(key, nextClaim);
                affected.add(key);
            } else if (priorityChanged && contestedKeys.contains(key)) {
                affected.add(key);
            }
        }
        portalClaims.tieKey = tieKey;
        portalClaims.priorityDistance = priorityDistance;
        portalClaims.submittedClaims = delta.claims();
        if (priorityChanged && !contestedKeys.isEmpty()) {
            LongIterator contested = contestedKeys.iterator();
            while (contested.hasNext()) {
                long key = contested.nextLong();
                if (!delta.changedKeys().contains(key) && portalClaims.claims.containsKey(key)) {
                    affected.add(key);
                }
            }
        }
    }

    /**
     * Detach a layer without copying its keys. Include the returned keys in the
     * next staged resolution unless the entire view is being discarded.
     */
    public LongSet detachPortal(UUID portalId) {
        PortalClaims<C> existing = portals.remove(portalId);
        if (existing == null) return LongSets.EMPTY_SET;
        solePortal = portals.size() == 1 ? portals.values().iterator().next() : null;
        return existing.claims.keySet();
    }

    private void releasePortalState(UUID portalId, LongCollection affected) {
        LongSet keys = detachPortal(portalId);
        if (keys.isEmpty()) return;
        if (affected instanceof LongOpenHashSet staged) {
            staged.ensureCapacity(staged.size() + keys.size());
        }
        affected.addAll(keys);
    }

    public void clear() {
        portals.clear();
        solePortal = null;
        defaultOwner = null;
        otherOwners.clear();
        winningClaims.clear();
        contestedKeys.clear();
        affectedScratch.clear();
        fullBrightWinnerCount = 0;
    }

    /** Includes staged submissions and releases, even before winners are resolved. */
    public boolean hasPortals() {
        return !portals.isEmpty();
    }

    public boolean isEmpty() {
        return winningClaims.isEmpty();
    }

    public boolean drainLosingTransitions(UUID portalId, LongSet displaced, LongSet restored, boolean resync) {
        PortalClaims<C> portalClaims = portals.get(portalId);
        if (portalClaims == null) {
            return false;
        }
        boolean drained;
        if (resync) {
            displaced.addAll(portalClaims.losingKeys);
            drained = !portalClaims.losingKeys.isEmpty();
        } else {
            drained = !portalClaims.displacedKeys.isEmpty() || !portalClaims.restoredKeys.isEmpty();
            displaced.addAll(portalClaims.displacedKeys);
            restored.addAll(portalClaims.restoredKeys);
        }
        portalClaims.displacedKeys.clear();
        portalClaims.restoredKeys.clear();
        return drained;
    }

    public boolean hasFullBrightClaims() {
        return fullBrightWinnerCount > 0;
    }

    public Long2ObjectOpenHashMap<C> getWinningClaims() {
        return winningClaims;
    }

    public C getWinningClaim(long key) {
        return winningClaims.get(key);
    }

    /** Match the resolved owner independently of sampled value identity. */
    public boolean wins(UUID portalId, long key, C candidate) {
        return candidate != null && portalId != null
            && portalId.equals(otherOwners.getOrDefault(key, defaultOwner))
            && sameClaim(winningClaims.get(key), candidate);
    }

    public static <C extends Claim<C>> boolean isHigherPriority(double candidateDistance, String candidateTieKey, double currentDistance, String currentTieKey) {
        return isHigherPriority(candidateDistance, candidateTieKey, null, currentDistance, currentTieKey, null);
    }

    public static <C extends Claim<C>> boolean isHigherPriority(double candidateDistance,
                                    String candidateTieKey,
                                    C candidateClaim,
                                    double currentDistance,
                                    String currentTieKey,
                                    C currentClaim) {
        int maskTier = compareMaskTier(candidateClaim, currentClaim);
        if (maskTier != 0) {
            return maskTier > 0;
        }
        int heldTier = compareHeldTier(candidateClaim, currentClaim);
        if (heldTier != 0) {
            return heldTier > 0;
        }
        return isNearer(candidateDistance, candidateTieKey, currentDistance, currentTieKey);
    }

    private static <C extends Claim<C>> int compareMaskTier(C candidateClaim, C currentClaim) {
        if (candidateClaim == null || currentClaim == null) {
            return 0;
        }
        if (candidateClaim.isMaskAir() == currentClaim.isMaskAir()) {
            return 0;
        }
        return candidateClaim.isMaskAir() ? -1 : 1;
    }

    private static <C extends Claim<C>> int compareHeldTier(C candidateClaim, C currentClaim) {
        if (candidateClaim == null || currentClaim == null) {
            return 0;
        }
        if (candidateClaim.isHeld() == currentClaim.isHeld()) {
            return 0;
        }
        return candidateClaim.isHeld() ? -1 : 1;
    }

    private static boolean isNearer(double candidateDistance, String candidateTieKey, double currentDistance, String currentTieKey) {
        if (candidateDistance < currentDistance - PRIORITY_EPSILON) {
            return true;
        }
        if (candidateDistance > currentDistance + PRIORITY_EPSILON) {
            return false;
        }
        return candidateTieKey.compareTo(currentTieKey) < 0;
    }

    private void prepareWinners() {
        if (solePortal != null) {
            winningClaims.ensureCapacity(solePortal.claims.size());
        }
    }

    private Result recomputeAffected(LongArrayList affected) {
        prepareWinners();
        int affectedCount = affected.size();
        Result result = new Result(affectedCount);
        for (int i = 0; i < affectedCount; i++) {
            recomputeKey(affected.getLong(i), result);
        }
        return result;
    }

    private void recomputeKey(long key, Result result) {
        C previous = winningClaims.get(key);
        WinnerChoice<C> choice = chooseWinner(key);
        if (choice.claimCount > 1) {
            contestedKeys.add(key);
            result.conflicts++;
            markLosingClaimants(key, choice.owner, choice.claim);
        } else if (contestedKeys.remove(key) && choice.owner != null) {
            updateLosing(choice.owner, key, false);
        }
        if (choice.owner == null) {
            if (previous != null) {
                if (previous.isFullBright()) {
                    fullBrightWinnerCount--;
                    result.immediateLightingUpdate = true;
                }
                otherOwners.remove(key);
                winningClaims.remove(key);
                if (winningClaims.isEmpty()) {
                    defaultOwner = null;
                }
                result.addPacketChange(key);
                result.addDirtyLighting(key);
                result.reverts++;
            }
            return;
        }

        UUID nextOwner = choice.owner.portalId;
        if (defaultOwner == null) {
            defaultOwner = nextOwner;
        }
        UUID previousOwner = otherOwners.isEmpty() ? defaultOwner : otherOwners.getOrDefault(key, defaultOwner);
        boolean ownerChanged = previous == null || !nextOwner.equals(previousOwner);
        if (ownerChanged) {
            if (nextOwner.equals(defaultOwner)) {
                if (!otherOwners.isEmpty()) otherOwners.remove(key);
            } else {
                otherOwners.put(key, nextOwner);
            }
        }
        C nextClaim = choice.claim;
        if (previous == nextClaim) {
            if (ownerChanged) {
                result.winnerChanges++;
            }
            return;
        }
        boolean dataChanged = previous == null || !previous.sameBlock(nextClaim);
        boolean lightChanged = previous == null || !previous.sameLightSource(nextClaim);
        boolean wasBright = previous != null && previous.isFullBright();
        if (wasBright != nextClaim.isFullBright()) {
            fullBrightWinnerCount += wasBright ? -1 : 1;
            result.immediateLightingUpdate |= wasBright;
        }
        winningClaims.put(key, nextClaim);
        if (dataChanged) {
            result.addPacketChange(key);
        }
        if (ownerChanged) {
            result.winnerChanges++;
        }
        if (lightChanged) {
            result.addDirtyLighting(key);
        }
    }

    private void markLosingClaimants(long key, PortalClaims<C> winner, C winningClaim) {
        boolean liveWinner = !winningClaim.isHeld();
        Iterator<PortalClaims<C>> iterator = portals.values().iterator();
        while (iterator.hasNext()) {
            PortalClaims<C> portalClaims = iterator.next();
            if (portalClaims.claims.containsKey(key)) {
                updateLosing(portalClaims, key, liveWinner && portalClaims != winner);
            }
        }
    }

    private static <C> void updateLosing(PortalClaims<C> portalClaims, long key, boolean losing) {
        if (losing) {
            if (portalClaims.losingKeys.add(key)) {
                portalClaims.displacedKeys.add(key);
                portalClaims.restoredKeys.remove(key);
            }
        } else if (portalClaims.losingKeys.remove(key)) {
            portalClaims.restoredKeys.add(key);
            portalClaims.displacedKeys.remove(key);
        }
    }

    private WinnerChoice<C> chooseWinner(long key) {
        WinnerChoice<C> choice = winnerScratch;
        choice.owner = null;
        choice.claim = null;
        choice.claimCount = 0;
        if (solePortal != null) {
            C claim = solePortal.claims.get(key);
            if (claim != null) {
                choice.owner = solePortal;
                choice.claim = claim;
                choice.claimCount = 1;
            }
            return choice;
        }

        Iterator<PortalClaims<C>> iterator = portals.values().iterator();
        while (iterator.hasNext()) {
            PortalClaims<C> portalClaims = iterator.next();
            C claim = portalClaims.claims.get(key);
            if (claim == null) {
                continue;
            }
            choice.claimCount++;
            if (choice.owner == null
                || isHigherPriority(portalClaims.priorityDistance, portalClaims.tieKey, claim,
                    choice.owner.priorityDistance, choice.owner.tieKey, choice.claim)) {
                choice.owner = portalClaims;
                choice.claim = claim;
            }
        }
        return choice;
    }

    private static <C extends Claim<C>> boolean hasPriorityChanged(PortalClaims<C> existing, String tieKey, double priorityDistance) {
        if (!existing.tieKey.equals(tieKey)) {
            return true;
        }
        return Math.abs(existing.priorityDistance - priorityDistance) > PRIORITY_EPSILON;
    }

    private static <C extends Claim<C>> boolean sameClaim(C previous, C next) {
        if (previous == next) {
            return true;
        }
        if (previous == null || next == null) {
            return false;
        }
        return previous.isMaskAir() == next.isMaskAir()
            && previous.isHeld() == next.isHeld()
            && previous.sameBlock(next)
            && previous.sameLightSource(next);
    }

    public static final class Result {
        private final int expectedKeys;
        private LongOpenHashSet packetChangeKeys;
        private LongOpenHashSet dirtyLightingKeys;
        private int conflicts;
        private int winnerChanges;
        private int reverts;
        private boolean immediateLightingUpdate;

        public Result() {
            this(0);
        }

        Result(int expectedKeys) {
            this.expectedKeys = expectedKeys;
            this.conflicts = 0;
            this.winnerChanges = 0;
            this.reverts = 0;
            this.immediateLightingUpdate = false;
        }

        public LongOpenHashSet getPacketChangeKeys() {
            if (packetChangeKeys == null) {
                packetChangeKeys = new LongOpenHashSet(0);
            }
            return packetChangeKeys;
        }

        public LongOpenHashSet getDirtyLightingKeys() {
            if (dirtyLightingKeys == null) {
                dirtyLightingKeys = new LongOpenHashSet(0);
            }
            return dirtyLightingKeys;
        }

        private void addPacketChange(long key) {
            if (packetChangeKeys == null) {
                packetChangeKeys = new LongOpenHashSet(expectedKeys);
            }
            packetChangeKeys.add(key);
        }

        private void addDirtyLighting(long key) {
            if (dirtyLightingKeys == null) {
                dirtyLightingKeys = new LongOpenHashSet(expectedKeys);
            }
            dirtyLightingKeys.add(key);
        }

        public int getConflicts() {
            return conflicts;
        }

        public int getWinnerChanges() {
            return winnerChanges;
        }

        public int getReverts() {
            return reverts;
        }

        public boolean requiresImmediateLightingUpdate() {
            return immediateLightingUpdate;
        }
    }

    private static final class PortalClaims<C> {
        private final UUID portalId;
        private final Long2ObjectOpenHashMap<C> claims;
        private Long2ObjectMap<C> submittedClaims;
        private String tieKey;
        private double priorityDistance;
        private final LongOpenHashSet losingKeys = new LongOpenHashSet(8);
        private final LongOpenHashSet displacedKeys;
        private final LongOpenHashSet restoredKeys;

        private PortalClaims(UUID portalId) {
            this.portalId = portalId;
            this.claims = new Long2ObjectOpenHashMap<C>(256);
            this.tieKey = portalId.toString();
            this.priorityDistance = 0.0D;
            this.displacedKeys = new LongOpenHashSet(8);
            this.restoredKeys = new LongOpenHashSet(8);
        }
    }

    private static final class WinnerChoice<C> {
        private PortalClaims<C> owner;
        private C claim;
        private int claimCount;

        private WinnerChoice() {
            this.owner = null;
            this.claim = null;
            this.claimCount = 0;
        }
    }
}
