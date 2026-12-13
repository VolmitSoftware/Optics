package art.arcane.optics.plate;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import art.arcane.optics.math.CellKeys;
import art.arcane.optics.view.WorldChangeTracker;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;

/**
 * Random sequences of block and column changes in two worlds, plates built from a tracker version and published later,
 * replaced, invalidated and evicted, and ticks: after every tick each cached plate's dirty chunks must be exactly the
 * chunks of its world inside its chunk box grown by one ring that changed after the version it was built from, the
 * result of a full rescan of the tracker for every plate.
 */
final class ViewPlateDirtPropertyTest {
    private static final UUID[] WORLDS = {UUID.fromString("00000000-0000-0000-0000-0000000000a1"), UUID.fromString("00000000-0000-0000-0000-0000000000a2")};
    private static final int SEQUENCES = 300;
    private static final int OPERATIONS = 160;
    private static final int REACH = 6;
    private static final int KEYS = 6;

    @Test
    void dirtyChunksAfterEveryTickMatchAFullRescanOfTheTracker() {
        for (int sequence = 0; sequence < SEQUENCES; sequence++) {
            run(new Random(0x5EEDL * 31L + sequence), sequence);
        }
    }

    private static void run(Random random, int sequence) {
        WorldChangeTracker tracker = new WorldChangeTracker();
        AtomicLong clock = new AtomicLong(1_000_000_000_000L);
        ViewPlateCache<String, String> cache = new ViewPlateCache<String, String>(tracker, job -> { }, clock::get);
        List<Change> changes = new ArrayList<Change>();
        List<Pending> pending = new ArrayList<Pending>();
        long revision = 0L;
        for (int operation = 0; operation < OPERATIONS; operation++) {
            int choice = random.nextInt(100);
            UUID world = WORLDS[random.nextInt(WORLDS.length)];
            int blockX = random.nextInt(REACH * 32) - REACH * 16;
            int blockZ = random.nextInt(REACH * 32) - REACH * 16;
            if (choice < 35) {
                tracker.markChanged(world, blockX, random.nextInt(64), blockZ);
                changes.add(new Change(world, blockX >> 4, blockZ >> 4, tracker.currentVersion()));
            } else if (choice < 45) {
                tracker.markChanged(world, blockX, blockZ);
                changes.add(new Change(world, blockX >> 4, blockZ >> 4, tracker.currentVersion()));
            } else if (choice < 60) {
                int minX = random.nextInt(REACH * 2) - REACH;
                int minZ = random.nextInt(REACH * 2) - REACH;
                ViewPlateKey key = key(random.nextInt(KEYS));
                revision++;
                pending.add(new Pending(new ViewPlate<String>(key, PlateGrid.<String>empty(), revision, 1L, random.nextInt(8) == 0 ? null : world,
                    tracker.currentVersion(), minX, minZ, minX + random.nextInt(4), minZ + random.nextInt(4), 100L + random.nextInt(2_000), null), revision));
            } else if (choice < 72 && !pending.isEmpty()) {
                Pending build = pending.remove(random.nextInt(pending.size()));
                ViewPlateBuilder.Job<String, String> job = job(build.plate());
                cache.current(build.plate().key(), build.revision(), 1L, false, previous -> job);
                cache.publish(job, build.plate());
            } else if (choice < 76) {
                cache.invalidate(key(random.nextInt(KEYS)));
            } else if (choice < 79) {
                clock.addAndGet(random.nextInt(10_000) * 1_000_000L);
                cache.sweep();
            } else {
                for (int index = 0; index < KEYS; index++) {
                    ViewPlate<String> plate = cache.peek(key(index));
                    if (plate != null) {
                        assertEquals(rescan(plate, changes), new LongOpenHashSet(plate.dirtyChunks()),
                            "sequence " + sequence + " operation " + operation + " plate " + plate.key().destinationViewIdentity());
                    }
                }
            }
        }
    }

    private static LongSet rescan(ViewPlate<String> plate, List<Change> changes) {
        LongOpenHashSet dirty = new LongOpenHashSet();
        if (plate.destinationWorldId() == null) {
            return dirty;
        }
        for (Change change : changes) {
            if (change.world().equals(plate.destinationWorldId()) && change.version() > plate.trackerVersion()
                && change.chunkX() >= plate.minChunkX() - 1 && change.chunkX() <= plate.maxChunkX() + 1
                && change.chunkZ() >= plate.minChunkZ() - 1 && change.chunkZ() <= plate.maxChunkZ() + 1) {
                dirty.add(CellKeys.chunkKey(change.chunkX(), change.chunkZ()));
            }
        }
        return dirty;
    }

    private static ViewPlateKey key(int index) {
        return new ViewPlateKey(UUID.nameUUIDFromBytes(("plate" + index).getBytes()), "plate" + index, true, 0, 0L);
    }

    private static ViewPlateBuilder.Job<String, String> job(ViewPlate<String> plate) {
        return new ViewPlateBuilder.Job<String, String>(plate.key()) {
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

    private record Change(UUID world, int chunkX, int chunkZ, long version) {
    }

    private record Pending(ViewPlate<String> plate, long revision) {
    }
}
