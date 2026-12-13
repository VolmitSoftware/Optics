package art.arcane.optics.plate;

import art.arcane.optics.math.CellKeys;
import art.arcane.optics.view.WorldChangeListener;
import art.arcane.optics.view.WorldChangeTracker;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The cached plates by destination world and by every chunk their dirt covers (the plate's chunks and a ring of one
 * around them), fed by the change tracker: a column change marks the plates covering its chunk, and a block or section
 * change marks only those whose reach takes it in. A plate
 * joins with one catch-up read of the changes made since its build, so nothing between its build and its publication
 * is missed; afterwards it is never rescanned.
 */
final class PlateDirtIndex<B> implements WorldChangeListener {
    private final WorldChangeTracker tracker;
    private final Map<UUID, Long2ObjectOpenHashMap<List<ViewPlate<B>>>> worlds = new HashMap<UUID, Long2ObjectOpenHashMap<List<ViewPlate<B>>>>();

    PlateDirtIndex(WorldChangeTracker tracker) {
        this.tracker = tracker;
        tracker.addListener(this);
    }

    /**
     * Indexes the plate and marks what changed under it since its build. False, with the plate left out, when the tracker
     * no longer holds the changes since that build (its chunk table overflowed), so the plate cannot be trusted.
     */
    synchronized boolean add(ViewPlate<B> plate) {
        if (!plate.tracksChanges()) {
            return true;
        }
        Long2ObjectOpenHashMap<List<ViewPlate<B>>> chunks = worlds.computeIfAbsent(plate.destinationWorldId(),
            ignored -> new Long2ObjectOpenHashMap<List<ViewPlate<B>>>());
        for (int chunkX = plate.minChunkX() - 1; chunkX <= plate.maxChunkX() + 1; chunkX++) {
            for (int chunkZ = plate.minChunkZ() - 1; chunkZ <= plate.maxChunkZ() + 1; chunkZ++) {
                chunks.computeIfAbsent(CellKeys.chunkKey(chunkX, chunkZ), ignored -> new ArrayList<ViewPlate<B>>(2)).add(plate);
            }
        }
        plate.indexed(true);
        LongArrayList changed = new LongArrayList();
        if (!plate.collectTracked(tracker, changed)) {
            remove(plate);
            return false;
        }
        if (!changed.isEmpty()) {
            plate.markDirty(changed);
        }
        return true;
    }

    synchronized void remove(ViewPlate<B> plate) {
        if (!plate.indexed()) {
            return;
        }
        plate.indexed(false);
        Long2ObjectOpenHashMap<List<ViewPlate<B>>> chunks = worlds.get(plate.destinationWorldId());
        if (chunks == null) {
            return;
        }
        for (int chunkX = plate.minChunkX() - 1; chunkX <= plate.maxChunkX() + 1; chunkX++) {
            for (int chunkZ = plate.minChunkZ() - 1; chunkZ <= plate.maxChunkZ() + 1; chunkZ++) {
                long key = CellKeys.chunkKey(chunkX, chunkZ);
                List<ViewPlate<B>> covering = chunks.get(key);
                if (covering != null && covering.remove(plate) && covering.isEmpty()) {
                    chunks.remove(key);
                }
            }
        }
        if (chunks.isEmpty()) {
            worlds.remove(plate.destinationWorldId());
        }
    }

    synchronized void clear() {
        for (Long2ObjectOpenHashMap<List<ViewPlate<B>>> chunks : worlds.values()) {
            for (List<ViewPlate<B>> covering : chunks.values()) {
                for (ViewPlate<B> plate : covering) {
                    plate.indexed(false);
                }
            }
        }
        worlds.clear();
    }

    @Override
    public synchronized void blockChanged(UUID worldId, long blockKey) {
        int x = CellKeys.unpackX(blockKey);
        int y = CellKeys.unpackY(blockKey);
        int z = CellKeys.unpackZ(blockKey);
        List<ViewPlate<B>> covering = covering(worldId, CellKeys.chunkKey(x >> 4, z >> 4));
        if (covering != null) {
            long chunk = CellKeys.chunkKey(x >> 4, z >> 4);
            for (int index = 0; index < covering.size(); index++) {
                ViewPlate<B> plate = covering.get(index);
                if (plate.reaches(x, y, z)) {
                    plate.markDirty(chunk);
                }
            }
        }
    }

    @Override
    public synchronized void sectionChanged(UUID worldId, int sectionX, int sectionY, int sectionZ) {
        List<ViewPlate<B>> covering = covering(worldId, CellKeys.chunkKey(sectionX, sectionZ));
        if (covering != null) {
            long chunk = CellKeys.chunkKey(sectionX, sectionZ);
            for (int index = 0; index < covering.size(); index++) {
                ViewPlate<B> plate = covering.get(index);
                if (plate.reachesSection(sectionX, sectionY, sectionZ)) {
                    plate.markDirty(chunk);
                }
            }
        }
    }

    @Override
    public synchronized void columnChanged(UUID worldId, int chunkX, int chunkZ) {
        List<ViewPlate<B>> covering = covering(worldId, CellKeys.chunkKey(chunkX, chunkZ));
        if (covering != null) {
            long chunk = CellKeys.chunkKey(chunkX, chunkZ);
            for (int index = 0; index < covering.size(); index++) {
                covering.get(index).markDirty(chunk);
            }
        }
    }

    /** A cleared world drops its change history; the plates in it keep the dirt they already have. */
    @Override
    public void worldCleared(UUID worldId) {
    }

    private List<ViewPlate<B>> covering(UUID worldId, long chunk) {
        Long2ObjectOpenHashMap<List<ViewPlate<B>>> chunks = worlds.get(worldId);
        return chunks == null ? null : chunks.get(chunk);
    }
}
