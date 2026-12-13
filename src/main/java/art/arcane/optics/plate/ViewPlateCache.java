package art.arcane.optics.plate;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;

import art.arcane.optics.view.WorldChangeTracker;

/**
 * Shared store of view plates, sized by what views need. {@link #current} hands back a plate whose revisions
 * match and otherwise schedules exactly one rebuild per key through its job sink; a plate with dirty chunks
 * keeps serving its clean cells while a patch replaces it, and a failed build backs its key off before it is
 * retried. A plate is rebuilt only when it is missing, dirty or built for other revisions, never on a timer.
 * A plate stays while a view holds a {@link #hold lease} on its key, however long it goes unread and whatever the
 * cache's size; a plate nobody holds stays only while something keeps reading it, and {@link #sweep} frees it
 * {@link #UNHELD_NANOS} after its last read.
 * With a change tracker, every cached plate is held in a dirt index that marks it as its content changes.
 * Only the job a key is currently building may publish or fail it, so a build retired by an
 * invalidation neither lands nor disturbs the build that replaced it.
 */
public final class ViewPlateCache<B, W> {
    private static final long FAILURE_BACKOFF_NANOS = 2_000_000_000L;
    private static final long MAX_FAILURE_BACKOFF_NANOS = 60_000_000_000L;
    private static final int MAX_BACKOFF_DOUBLINGS = 5;
    /**
     * How long a plate no lease holds stays after its last read. Readers without leases sample their plate on every
     * pass, at most 20 ticks apart, so five seconds keeps their plates through a lagging server while a plate whose
     * last view went away leaves soon after.
     */
    static final long UNHELD_NANOS = 5_000_000_000L;
    private static final long SWEEP_NANOS = 1_000_000_000L;

    private final Map<ViewPlateKey, ViewPlate<B>> plates;
    private final Map<ViewPlateKey, PendingBuild<B, W>> building;
    private final Map<ViewPlateKey, Backoff> failures;
    private final Map<ViewPlateKey, Integer> holds;
    private final AtomicLong bytes;
    private final AtomicLong builds;
    private final Consumer<ViewPlateBuilder.Job<B, W>> scheduler;
    private final PlateDirtIndex<B> dirt;
    private final LongSupplier clock;
    private long sweptNanos;

    /** @param tracker the destination changes that dirty cached plates, or null when nothing dirties them */
    public ViewPlateCache(WorldChangeTracker tracker, Consumer<ViewPlateBuilder.Job<B, W>> scheduler) {
        this(tracker, scheduler, System::nanoTime);
    }

    public ViewPlateCache(WorldChangeTracker tracker, Consumer<ViewPlateBuilder.Job<B, W>> scheduler, LongSupplier clock) {
        this.plates = new ConcurrentHashMap<ViewPlateKey, ViewPlate<B>>();
        this.building = new ConcurrentHashMap<ViewPlateKey, PendingBuild<B, W>>();
        this.failures = new ConcurrentHashMap<ViewPlateKey, Backoff>();
        this.holds = new ConcurrentHashMap<ViewPlateKey, Integer>();
        this.bytes = new AtomicLong();
        this.builds = new AtomicLong();
        this.scheduler = scheduler;
        this.dirt = tracker == null ? null : new PlateDirtIndex<B>(tracker);
        this.clock = clock;
        this.sweptNanos = clock.getAsLong();
    }

    public ViewPlate<B> current(ViewPlateKey key,
                                long destinationRevision,
                                long transformRevision,
                                boolean urgent,
                                Function<ViewPlate<B>, ViewPlateBuilder.Job<B, W>> jobFactory) {
        long now = clock.getAsLong();
        ViewPlate<B> plate = plates.get(key);
        if (plate != null && plate.matches(destinationRevision, transformRevision)) {
            plate.touch(now);
            if (plate.dirty() && canSchedule(key, jobFactory, now)) {
                schedule(key, plate, jobFactory, true, now);
            } else if (plate.dirty()) {
                promote(key);
            }
            return plate;
        }
        if (canSchedule(key, jobFactory, now)) {
            schedule(key, null, jobFactory, urgent, now);
        } else if (urgent) {
            promote(key);
        }
        return null;
    }

    public ViewPlate<B> peek(ViewPlateKey key) {
        return plates.get(key);
    }

    /** Keeps the plate of this key, and every plate that replaces it, cached until the returned lease is closed. */
    public PlateLease hold(ViewPlateKey key) {
        holds.merge(key, 1, Integer::sum);
        AtomicBoolean open = new AtomicBoolean(true);
        return () -> {
            if (open.compareAndSet(true, false)) {
                holds.computeIfPresent(key, (held, count) -> count <= 1 ? null : count - 1);
            }
        };
    }

    public boolean held(ViewPlateKey key) {
        return holds.containsKey(key);
    }

    public boolean isBuilding(ViewPlateBuilder.Job<B, W> job) {
        PendingBuild<B, W> pending = building.get(job.key());
        return pending != null && pending.job == job;
    }

    public boolean captureQueued(ViewPlateKey key) {
        PendingBuild<B, W> pending = building.get(key);
        return pending != null && pending.job instanceof PlateCaptureJob<B, W, ?> capture && capture.waitingForBudget();
    }

    public synchronized void publish(ViewPlateBuilder.Job<B, W> job, ViewPlate<B> plate) {
        if (plate == null) {
            buildFailed(job);
            return;
        }
        PendingBuild<B, W> pending = building.get(job.key());
        if (pending == null || pending.job != job) {
            return;
        }
        if (dirt != null && !dirt.add(plate)) {
            if (building.remove(job.key(), pending)) {
                failures.remove(job.key());
            }
            return;
        }
        plate.touch(clock.getAsLong());
        ViewPlate<B> previous = plates.put(plate.key(), plate);
        if (previous != null) {
            unindex(previous);
            bytes.addAndGet(-previous.bytes());
        }
        bytes.addAndGet(plate.bytes());
        building.remove(job.key(), pending);
        failures.remove(job.key());
        builds.incrementAndGet();
    }

    public synchronized void buildFailed(ViewPlateBuilder.Job<B, W> job) {
        PendingBuild<B, W> pending = building.get(job.key());
        if (pending == null || pending.job != job || !building.remove(job.key(), pending)) {
            return;
        }
        long now = clock.getAsLong();
        failures.compute(job.key(), (key, previous) -> Backoff.after(previous, now));
    }

    public synchronized void invalidate(ViewPlateKey key) {
        ViewPlate<B> removed = plates.remove(key);
        if (removed != null) {
            unindex(removed);
            bytes.addAndGet(-removed.bytes());
        }
    }

    public synchronized void invalidatePortal(UUID portalId) {
        for (ViewPlateKey key : plates.keySet()) {
            if (key.portalId().equals(portalId)) {
                invalidate(key);
            }
        }
        building.keySet().removeIf(key -> key.portalId().equals(portalId));
        failures.keySet().removeIf(key -> key.portalId().equals(portalId));
    }

    public synchronized void invalidateTarget(UUID portalId, long targetIdentity) {
        for (ViewPlateKey key : plates.keySet()) {
            if (isTarget(key, portalId, targetIdentity)) {
                invalidate(key);
            }
        }
        building.keySet().removeIf(key -> isTarget(key, portalId, targetIdentity));
        failures.keySet().removeIf(key -> isTarget(key, portalId, targetIdentity));
    }

    /** Frees the plates no lease holds and nothing has read for {@link #UNHELD_NANOS}; runs at most once a second. */
    public synchronized void sweep() {
        long now = clock.getAsLong();
        if (now - sweptNanos < SWEEP_NANOS) {
            return;
        }
        sweptNanos = now;
        long idleBefore = now - UNHELD_NANOS;
        Iterator<ViewPlate<B>> cached = plates.values().iterator();
        while (cached.hasNext()) {
            ViewPlate<B> plate = cached.next();
            if (plate.lastUsedNanos() - idleBefore < 0L && !holds.containsKey(plate.key())) {
                cached.remove();
                unindex(plate);
                bytes.addAndGet(-plate.bytes());
            }
        }
    }

    public synchronized void clear() {
        if (dirt != null) {
            dirt.clear();
        }
        plates.clear();
        building.clear();
        failures.clear();
        bytes.set(0L);
    }

    public int size() {
        return plates.size();
    }

    public long bytes() {
        return Math.max(0L, bytes.get());
    }

    public long buildsCompleted() {
        return builds.get();
    }

    private boolean canSchedule(ViewPlateKey key, Function<ViewPlate<B>, ViewPlateBuilder.Job<B, W>> jobFactory, long now) {
        if (jobFactory == null || building.containsKey(key)) {
            return false;
        }
        Backoff backoff = failures.get(key);
        return backoff == null || backoff.untilNanos() - now <= 0L;
    }

    private void schedule(ViewPlateKey key, ViewPlate<B> previous,
                          Function<ViewPlate<B>, ViewPlateBuilder.Job<B, W>> jobFactory, boolean urgent, long now) {
        PendingBuild<B, W> pending;
        synchronized (this) {
            if (!canSchedule(key, jobFactory, now)) {
                pending = null;
            } else {
                pending = new PendingBuild<B, W>(urgent);
                building.put(key, pending);
            }
        }
        if (pending == null) {
            if (urgent) {
                promote(key);
            }
            return;
        }
        try {
            ViewPlateBuilder.Job<B, W> job = jobFactory.apply(previous);
            if (job == null) {
                retire(key, pending);
                return;
            }
            boolean promote;
            synchronized (this) {
                if (building.get(key) != pending) {
                    return;
                }
                pending.job = job;
                promote = pending.urgent;
            }
            if (promote) {
                job.markUrgent();
            }
            if (building.get(key) == pending) {
                scheduler.accept(job);
            }
        } catch (RuntimeException | Error failure) {
            retire(key, pending);
            throw failure;
        }
    }

    private synchronized void retire(ViewPlateKey key, PendingBuild<B, W> pending) {
        building.remove(key, pending);
    }

    private void promote(ViewPlateKey key) {
        PendingBuild<B, W> pending = building.get(key);
        if (pending != null) {
            pending.urgent = true;
            ViewPlateBuilder.Job<B, W> job = pending.job;
            if (job != null) {
                job.markUrgent();
            }
        }
    }

    private void unindex(ViewPlate<B> plate) {
        if (dirt != null) {
            dirt.remove(plate);
        }
    }

    private static boolean isTarget(ViewPlateKey key, UUID portalId, long targetIdentity) {
        return key.targetIdentity() == targetIdentity && key.portalId().equals(portalId);
    }

    private static final class PendingBuild<B, W> {
        private volatile ViewPlateBuilder.Job<B, W> job;
        private volatile boolean urgent;

        private PendingBuild(boolean urgent) {
            this.urgent = urgent;
        }
    }

    private record Backoff(long untilNanos, int failures) {
        static Backoff after(Backoff previous, long nowNanos) {
            int count = previous == null ? 1 : Math.min(previous.failures() + 1, MAX_BACKOFF_DOUBLINGS + 1);
            long delay = Math.min(MAX_FAILURE_BACKOFF_NANOS, FAILURE_BACKOFF_NANOS << (count - 1));
            return new Backoff(nowNanos + delay, count);
        }
    }
}
