package art.arcane.optics.plate;

import art.arcane.optics.math.CellKeys;

import art.arcane.optics.math.BlockBox;

import java.util.UUID;

import art.arcane.optics.view.WorldChangeFilter;
import art.arcane.optics.view.WorldChangeTracker;
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;

/**
 * Immutable, versioned result of one portal-scoped build. Cells are addressed by local cell key; the
 * grid is frozen after construction and shared read-only between every observer of the portal. Chunks
 * that changed after the build are recorded as dirty so observers sample those cells live until a
 * patched plate replaces this one; while the plate is in a cache, the cache's dirt index records them
 * as they change.
 */
public final class ViewPlate<B> {
    static final int DIRTY_MARGIN = 2;
    private static final long BASE_BYTES = 256L;

    private final ViewPlateKey key;
    private final PlateGrid<B> grid;
    private final long destinationRevision;
    private final long transformRevision;
    private final UUID destinationWorldId;
    private final long trackerVersion;
    private final int minChunkX;
    private final int minChunkZ;
    private final int maxChunkX;
    private final int maxChunkZ;
    private final long bytes;
    private final PlateEnvironment environment;
    private final BlockBox reach;
    private volatile long lastUsedNanos;
    private final ChangeWatch watch;
    private volatile LongOpenHashSet dirtyChunks;

    public ViewPlate(ViewPlateKey key,
                     PlateGrid<B> grid,
                     long destinationRevision,
                     long transformRevision,
                     UUID destinationWorldId,
                     long trackerVersion,
                     int minChunkX,
                     int minChunkZ,
                     int maxChunkX,
                     int maxChunkZ,
                     long bytes, PlateEnvironment environment) {
        this(key, grid, destinationRevision, transformRevision, destinationWorldId, trackerVersion, minChunkX, minChunkZ, maxChunkX, maxChunkZ,
            bytes, environment, null);
    }

    /**
     * @param reach the destination blocks whose block or light changes can alter this plate, or null when any change in
     *              its chunks or the ring around them can
     */
    public ViewPlate(ViewPlateKey key,
                     PlateGrid<B> grid,
                     long destinationRevision,
                     long transformRevision,
                     UUID destinationWorldId,
                     long trackerVersion,
                     int minChunkX,
                     int minChunkZ,
                     int maxChunkX,
                     int maxChunkZ,
                     long bytes, PlateEnvironment environment, BlockBox reach) {
        this.reach = reach;
        this.key = key;
        this.grid = grid;
        this.destinationRevision = destinationRevision;
        this.transformRevision = transformRevision;
        this.destinationWorldId = destinationWorldId;
        this.trackerVersion = trackerVersion;
        this.minChunkX = minChunkX;
        this.minChunkZ = minChunkZ;
        this.maxChunkX = maxChunkX;
        this.maxChunkZ = maxChunkZ;
        watch = new ChangeWatch(new ChangeRegion(destinationWorldId, trackerVersion, minChunkX, minChunkZ, maxChunkX, maxChunkZ));
        this.bytes = Math.max(BASE_BYTES, bytes) + (environment == null ? 0 : environment.bytes());
        this.environment = environment;
    }

    public static long predictBytes(BlockBox box) {
        return BASE_BYTES + PlateGrid.predictBytes(box);
    }

    public static <B> long estimateBytes(PlateGrid<B> grid) {
        return BASE_BYTES + grid.bytes();
    }

    public PlateEnvironment environment() {
        return environment;
    }

    public ViewPlateKey key() {
        return key;
    }

    public BlockBox box() {
        return grid.box();
    }

    public PlateCell<B> cell(long localKey) {
        return grid.cell(localKey);
    }

    public int cellRef(int x, int y, int z) {
        return grid.ref(x, y, z);
    }

    public PlateCell<B> paletteCell(int ref) {
        return grid.paletteCell(ref);
    }

    public int paletteSize() {
        return grid.paletteSize();
    }

    public PlateCell<B> cleanCell(long localKey, int remoteX, int remoteZ) {
        LongOpenHashSet dirty = dirtyChunks;
        if (dirty != null && touches(dirty, remoteX, remoteZ)) {
            return null;
        }
        return grid.cell(localKey);
    }

    public boolean dirty() {
        return dirtyChunks != null;
    }

    public ChangeRegion changeRegion() {
        return watch.region;
    }

    /** Small shared handle that lets an observer check for edits without keeping the terrain alive. */
    public ChangeWatch changeWatch() {
        return watch;
    }

    public LongSet dirtyChunks() {
        LongOpenHashSet dirty = dirtyChunks;
        return dirty == null ? LongSets.EMPTY_SET : LongSets.unmodifiable(dirty);
    }

    public boolean collectDirt(WorldChangeTracker tracker, LongCollection out) {
        LongOpenHashSet dirty = dirtyChunks;
        if (dirty != null) {
            out.addAll(dirty);
        }
        return collectTracked(tracker, out);
    }

    /** Whether a cache's dirt index records this plate's changes as they happen; once out of a cache it no longer does. */
    public boolean indexed() {
        return watch.indexed;
    }

    void indexed(boolean indexed) {
        watch.indexed = indexed;
    }

    /** Whether changes in the destination can dirty this plate: it was built against a tracker version over real chunks. */
    boolean tracksChanges() {
        return destinationWorldId != null && trackerVersion != Long.MIN_VALUE && minChunkX <= maxChunkX;
    }

    public LongSet cellKeys() {
        return grid.cellKeys();
    }

    public int cellCount() {
        return grid.cellCount();
    }

    public boolean isEmpty() {
        return grid.cellCount() == 0;
    }

    public long destinationRevision() {
        return destinationRevision;
    }

    public long transformRevision() {
        return transformRevision;
    }

    public UUID destinationWorldId() {
        return destinationWorldId;
    }

    public long trackerVersion() {
        return trackerVersion;
    }

    public int minChunkX() {
        return minChunkX;
    }

    public int minChunkZ() {
        return minChunkZ;
    }

    public int maxChunkX() {
        return maxChunkX;
    }

    public int maxChunkZ() {
        return maxChunkZ;
    }

    public long bytes() {
        return bytes;
    }

    long lastUsedNanos() {
        return lastUsedNanos;
    }

    void touch(long nowNanos) {
        lastUsedNanos = nowNanos;
    }

    boolean matches(long expectedDestinationRevision, long expectedTransformRevision) {
        return destinationRevision == expectedDestinationRevision && transformRevision == expectedTransformRevision;
    }

    PlateGrid<B> grid() {
        return grid;
    }

    synchronized void markDirty(LongCollection chunks) {
        LongOpenHashSet current = dirtyChunks;
        if (current != null && current.containsAll(chunks)) {
            return;
        }
        LongOpenHashSet merged = current == null ? new LongOpenHashSet(chunks) : new LongOpenHashSet(current);
        merged.addAll(chunks);
        dirtyChunks = merged;
        watch.changed = true;
    }

    synchronized void markDirty(long chunk) {
        LongOpenHashSet current = dirtyChunks;
        if (current != null && current.contains(chunk)) {
            return;
        }
        LongOpenHashSet merged = current == null ? new LongOpenHashSet() : new LongOpenHashSet(current);
        merged.add(chunk);
        dirtyChunks = merged;
        watch.changed = true;
    }

    boolean collectTracked(WorldChangeTracker tracker, LongCollection out) {
        if (!tracksChanges()) {
            return true;
        }
        if (reach == null) {
            return tracker.collectDirtySince(destinationWorldId, minChunkX - 1, minChunkZ - 1, maxChunkX + 1, maxChunkZ + 1,
                trackerVersion, out);
        }
        long through = tracker.unaffectedThrough(destinationWorldId, minChunkX - 1, minChunkZ - 1, maxChunkX + 1, maxChunkZ + 1,
            trackerVersion, new ReachFilter(reach));
        if (through == WorldChangeTracker.AFFECTED) {
            for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
                for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                    out.add(CellKeys.chunkKey(chunkX, chunkZ));
                }
            }
        }
        return true;
    }

    /** Whether a block or light change at this destination block can alter the plate. */
    boolean reaches(int x, int y, int z) {
        return reach == null || reach.contains(x, y, z);
    }

    /** Whether a change confined to this destination section can alter the plate. */
    boolean reachesSection(int sectionX, int sectionY, int sectionZ) {
        return reach == null || ReachFilter.overlaps(reach, sectionX, sectionY, sectionZ);
    }

    static boolean touches(LongSet dirty, int remoteX, int remoteZ) {
        int minChunkX = (remoteX - DIRTY_MARGIN) >> 4;
        int maxChunkX = (remoteX + DIRTY_MARGIN) >> 4;
        int minChunkZ = (remoteZ - DIRTY_MARGIN) >> 4;
        int maxChunkZ = (remoteZ + DIRTY_MARGIN) >> 4;
        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                if (dirty.contains(CellKeys.chunkKey(chunkX, chunkZ))) {
                    return true;
                }
            }
        }
        return false;
    }

    private record ReachFilter(BlockBox reach) implements WorldChangeFilter {
        @Override
        public boolean affectsBlock(int x, int y, int z) {
            return reach.contains(x, y, z);
        }

        @Override
        public boolean affectsColumn(int chunkX, int chunkZ) {
            return true;
        }

        @Override
        public boolean affectsSection(int sectionX, int sectionY, int sectionZ) {
            return overlaps(reach, sectionX, sectionY, sectionZ);
        }

        static boolean overlaps(BlockBox reach, int sectionX, int sectionY, int sectionZ) {
            int minX = sectionX << 4;
            int minY = sectionY << 4;
            int minZ = sectionZ << 4;
            return minX <= reach.maxX() && minX + 15 >= reach.minX() && minY <= reach.maxY() && minY + 15 >= reach.minY()
                && minZ <= reach.maxZ() && minZ + 15 >= reach.minZ();
        }
    }

    public static final class ChangeWatch {
        private final ChangeRegion region;
        private volatile boolean indexed;
        private volatile boolean changed;

        private ChangeWatch(ChangeRegion region) {
            this.region = region;
        }

        public boolean dirty(WorldChangeTracker tracker) {
            return changed || !indexed && region.dirty(tracker);
        }
    }

    public record ChangeRegion(UUID worldId, long version, int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
        public boolean dirty(WorldChangeTracker tracker) {
            return worldId != null && version != Long.MIN_VALUE && minChunkX <= maxChunkX
                && tracker.dirtySince(worldId, minChunkX - 1, minChunkZ - 1, maxChunkX + 1, maxChunkZ + 1, version);
        }
    }
}
