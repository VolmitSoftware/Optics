package art.arcane.optics.stream;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Iterator;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntPredicate;

import art.arcane.optics.math.Vec3d;
import art.arcane.optics.view.WorldChangeTracker;
import art.arcane.optics.entity.EntitySnapshot;
import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.plate.PlateLease;
import art.arcane.optics.plate.ViewPlate;
import art.arcane.optics.plate.ViewPlateKey;
import art.arcane.optics.math.BlockBox;
import art.arcane.optics.client.MeshPlan;
import art.arcane.optics.client.MeshFrustum;
import art.arcane.optics.frame.OpticTransform;

final class MeshStream<B> {
    static final int SCOPES_PER_TICK = 8;
    static final int SECTION_CHECKS_PER_TICK = 32;
    static final int MAX_PENDING_CAPTURES = 16;
    static final int MAX_IN_FLIGHT = 32;
    static final int SECTION_RESERVATION_BYTES = 64 * 1024;
    static final long TIMEOUT_NANOS = 60_000_000_000L;
    private final HashMap<Integer, State<B>> states = new HashMap<Integer, State<B>>();
    private final ArrayDeque<Ready<B>> ready = new ArrayDeque<Ready<B>>();
    private final ArrayDeque<ViewStreamMessage> control = new ArrayDeque<ViewStreamMessage>();
    private final ArrayList<Integer> schedule = new ArrayList<Integer>();
    private final HashSet<Integer> captureTurns = new HashSet<Integer>();
    private int nextScope;
    private int generation;
    private int pending;
    private int inFlight;
    private int checksThisTick;

    synchronized void beginTick() {
        checksThisTick = 0;
        captureTurns.clear();
        for (int i = 0; i < Math.min(SCOPES_PER_TICK, schedule.size()); i++) {
            if (nextScope >= schedule.size()) {
                nextScope = 0;
            }
            captureTurns.add(schedule.get(nextScope++));
        }
        for (int i = 0; i < schedule.size(); i++) {
            State<B> state = states.get(schedule.get(i));
            if (state != null && state.waiting) {
                captureTurns.add(schedule.get(i));
            }
        }
    }

    synchronized <O> boolean refresh(ViewStreamSlot<B> slot, ViewStreamEndpoints<O, B> portals, O player,
                                     long tick, long now, boolean destinationLight, Vec3d eye) {
        State<B> state = states.get(slot.key);
        if (eye == null) {
            if (state != null) {
                state.waiting = false;
            }
            return false;
        }
        ApertureDescriptor geometry = slot.geometry();
        MeshPlan.Extent extent = slot.nestedChild() ? portals.nestedMeshExtent(player, slot.portalId, slot.childId)
            : portals.meshExtent(player, slot.portalId);
        if (state != null && extent.equals(MeshPlan.Extent.NONE)) {
            extent = state.extent;
        }
        if (state == null || !state.geometry.sameSurface(geometry) || !state.extent.equals(extent)) {
            State<B> previous = state;
            boolean carried = previous != null && previous.begun && previous.extent.equals(extent)
                && previous.geometry.sameSurfaceExceptDepth(geometry);
            state = new State<B>(slot, ++generation, geometry, extent);
            if (carried) {
                carry(previous, state);
            }
            remove(slot.key, state);
            states.put(slot.key, state);
            schedule.add(slot.key);
            if (captureTurns.size() < SCOPES_PER_TICK) {
                captureTurns.add(slot.key);
            }
            control.add(new ViewStreamMessage.MeshBegin(slot.key, state.generation, state.bounds, Math.toIntExact(state.sections.cells()),
                carried ? previous.generation : 0));
        }
        int reach = MeshPlan.reach(state.geometry, slot.nestedChild()
            ? portals.nestedContentBounds(player, slot.portalId, slot.childId) : portals.contentBounds(player, slot.portalId));
        boolean reached = reach != state.reach;
        if (reached) {
            state.reach = reach;
            control.add(new ViewStreamMessage.ContentReach(slot.key, state.generation, reach));
        }
        var pose = slot.affine == null ? null : slot.affine.message();
        if (reached || MeshFrustum.changed(state.eye, eye, state.pose, pose, tick - state.plannedTick)
            || pose != null && !Objects.equals(state.destinationToMesh, slot.destinationToMesh)) {
            state.pose = pose;
            state.destinationToMesh = slot.destinationToMesh;
            replan(state, eye, tick);
        }
        state.localAllowed = portals.localMeshWorld(player, slot.contextId);
        if (!state.localAllowed) {
            if (!state.localSections.isEmpty()) {
                state.initialCursor = 0;
            }
            state.localSections.clear();
            if (!state.localEntities.isEmpty()) {
                state.slot.needFullEntities = true;
            }
            state.localEntities.clear();
        }
        for (Entry<B> entry : state.awaiting) {
            if (now - entry.started >= TIMEOUT_NANOS) {
                throw new IllegalStateException("mesh ACK timeout, generation " + state.generation + ", section " + entry.coordinate);
            }
        }
        boolean changed = !control.isEmpty();
        if (!captureTurns.contains(slot.key) || pending == 0 && inFlight >= MAX_IN_FLIGHT) {
            return changed;
        }
        int waitingDepth = waitingDepth();
        boolean yielding = state.slot.depth > waitingDepth;
        int scopes = Math.max(1, yielding ? captureTurns.size() : admittingTurns(waitingDepth));
        int quota = Math.min(Math.max(1, SECTION_CHECKS_PER_TICK / scopes), SECTION_CHECKS_PER_TICK - checksThisTick);
        if (quota <= 0) {
            return changed;
        }
        WorldChangeTracker changes = portals.meshChanges(player);
        ArrayList<Entry<B>> captures = new ArrayList<Entry<B>>(quota);
        int admissions = Math.max(1, MAX_PENDING_CAPTURES / Math.max(slot.announced ? 1 : 2, scopes));
        boolean canStart = !yielding && pending < MAX_PENDING_CAPTURES && pending + inFlight < MAX_IN_FLIGHT;
        int polls = Math.min(state.capturing.size(), canStart ? Math.max(1, quota / 2) : quota);
        for (int i = 0; i < polls; i++) {
            if (state.captureCursor >= state.capturing.size()) {
                state.captureCursor = 0;
            }
            captures.add(state.capturing.get(state.captureCursor++));
        }
        boolean started = false;
        // A capture turn can admit many sections. Inspect a clean resident at most once in
        // the background sweep, and give nearby edits a chance on the first refresh each turn.
        state.dirtyRemaining = state.residents.size();
        state.priorityRemaining = Math.min(16, state.order.size());
        while (!yielding && admissions > 0 && captures.size() < quota && pending + inFlight < MAX_IN_FLIGHT && pending < MAX_PENDING_CAPTURES
            && !state.order.isEmpty()) {
            boolean refresh = ++state.captureSequence % 4 == 0;
            Entry<B> entry = refresh ? refreshEntry(state, tick, changes) : initialEntry(state);
            if (entry == null) {
                entry = refresh ? initialEntry(state) : refreshEntry(state, tick, changes);
            }
            if (entry == null) {
                break;
            }
            entry.pending = true;
            entry.started = now;
            state.capturing.add(entry);
            pending++;
            captures.add(entry);
            admissions--;
            started = true;
        }
        state.waiting = !started && (pending >= MAX_PENDING_CAPTURES || pending + inFlight >= MAX_IN_FLIGHT) && initialRemaining(state);
        for (Entry<B> entry : captures) {
            MeshPlan.Coordinate coordinate = entry.coordinate;
            MeshPlan.Section section = new MeshPlan.Section(coordinate.x(), coordinate.y(), coordinate.z(), 0);
            checksThisTick++;
            ViewPlate<B> plate = slot.nestedChild()
                ? portals.nestedMeshSection(player, slot.portalId, slot.childId, section.clip(), geometry.depthBlocks())
                : portals.meshSection(player, slot.portalId, section.clip(), geometry.depthBlocks());
            if (plate == null || plate.dirty()) {
                boolean queued = slot.nestedChild()
                    ? portals.nestedMeshSectionQueued(player, slot.portalId, slot.childId, section.clip())
                    : portals.meshSectionQueued(player, slot.portalId, section.clip());
                if (queued) {
                    entry.started = now;
                }
                if (now - entry.started >= TIMEOUT_NANOS) {
                    throw new IllegalStateException("mesh capture timeout, generation " + state.generation + ", section " + coordinate);
                }
                continue;
            }
            state.capturing.remove(entry);
            entry.checkedTick = tick;
            hold(entry, plate, portals, player);
            if (entry.previous.get() == plate) {
                entry.pending = false;
                pending--;
                continue;
            }
            entry.queued = true;
            entry.revision = ++state.revision;
            entry.previous = new WeakReference<ViewPlate<B>>(plate);
            entry.watch = plate.changeWatch();
            BrickLightSource light = destinationLight ? portals.lightBaseline(player, slot.nestedChild() ? slot.childId : slot.portalId, plate) : BrickLightSource.NONE;
            ready.add(new Ready<B>(slot, state.generation, coordinate, entry.revision, plate, light == null ? BrickLightSource.NONE : light,
                portals.meshBiomes(player, slot.nestedChild() ? slot.childId : slot.portalId, plate)));
            changed = true;
        }
        return changed;
    }

    synchronized ViewStreamMessage pollControl(IntPredicate announced) {
        Iterator<ViewStreamMessage> messages = control.iterator();
        while (messages.hasNext()) {
            ViewStreamMessage next = messages.next();
            if (!announced.test(portalKey(next))) {
                continue;
            }
            messages.remove();
            if (next instanceof ViewStreamMessage.MeshBegin begin) {
                State<B> state = states.get(begin.portalKey());
                if (state != null && state.generation == begin.generation()) {
                    state.begun = true;
                }
            }
            return next;
        }
        return null;
    }

    synchronized Ready<B> poll(long now) {
        if (inFlight >= MAX_IN_FLIGHT) {
            return null;
        }
        for (int waiting = ready.size(); waiting > 0; waiting--) {
            Ready<B> next = ready.remove();
            State<B> state = states.get(next.slot.key);
            Entry<B> entry = state == null ? null : state.entries.get(next.coordinate);
            if (state == null || state.generation != next.generation || entry == null || entry.revision != next.revision) {
                continue;
            }
            if (!state.begun || !next.slot.announced || next.slot.sentGeometry() != next.slot.geometry()) {
                ready.add(next);
                continue;
            }
            entry.pending = false;
            entry.queued = false;
            entry.awaiting = true;
            entry.reusing = false;
            state.awaiting.add(entry);
            entry.started = now;
            pending--;
            inFlight++;
            return next;
        }
        return null;
    }

    synchronized boolean staleRefusal(int portalKey, int generation) {
        State<B> state = states.get(portalKey);
        return state != null && state.generation != generation;
    }

    synchronized boolean acknowledge(ViewStreamMessage.MeshAck ack) {
        State<B> state = states.get(ack.portalKey());
        if (state == null || state.generation != ack.generation()) {
            return false;
        }
        Entry<B> entry = state.entries.get(new MeshPlan.Coordinate(ack.sectionX(), ack.sectionY(), ack.sectionZ()));
        if (entry == null || !entry.awaiting || entry.revision != ack.revision()) {
            return false;
        }
        entry.awaiting = false;
        state.awaiting.remove(entry);
        inFlight--;
        return true;
    }

    synchronized boolean unchanged(Ready<B> next, long contentHash, int backingState) {
        State<B> state = states.get(next.slot.key);
        Entry<B> entry = state == null ? null : state.entries.get(next.coordinate);
        if (entry == null || state.generation != next.generation || entry.revision != next.revision || !entry.awaiting) {
            return true;
        }
        if (entry.hasHash && entry.contentHash == contentHash && entry.backingState == backingState) {
            entry.awaiting = false;
            state.awaiting.remove(entry);
            inFlight--;
            return true;
        }
        entry.hasHash = true;
        entry.contentHash = contentHash;
        entry.backingState = backingState;
        return false;
    }

    synchronized boolean delivered(Ready<B> next) {
        if (!current(next)) {
            return false;
        }
        State<B> state = states.get(next.slot.key);
        Entry<B> entry = state.entries.get(next.coordinate);
        entry.awaiting = false;
        state.awaiting.remove(entry);
        inFlight--;
        return true;
    }

    synchronized boolean local(ViewStreamMessage.MeshLocal message) {
        State<B> state = states.get(message.portalKey());
        if (state == null || state.generation != message.generation() || !state.localAllowed
            || message.sequence() <= state.localSequence) {
            return false;
        }
        for (ViewStreamMessage.MeshCoordinate section : message.sections()) {
            if (!state.sections.contains(section.x(), section.y(), section.z())) {
                return false;
            }
        }
        // The section grid is exactly the advertised capacity. In-bounds coordinates
        // cannot exceed it. Only entities need a separate limit on their union.
        if (message.available() && state.localEntities.size() + message.entities().size() > 4096) {
            Set<UUID> added = new HashSet<>(message.entities());
            added.removeAll(state.localEntities);
            if (state.localEntities.size() + added.size() > 4096) {
                return false;
            }
        }
        state.localSequence = message.sequence();
        for (ViewStreamMessage.MeshCoordinate section : message.sections()) {
            MeshPlan.Coordinate coordinate = new MeshPlan.Coordinate(section.x(), section.y(), section.z());
            if (message.available()) {
                state.localSections.add(coordinate);
            } else {
                state.localSections.remove(coordinate);
            }
            Entry<B> entry = state.entries.remove(coordinate);
            if (entry != null) {
                state.capturing.remove(entry);
                state.awaiting.remove(entry);
                state.residents.remove(entry);
                release(entry);
            }
        }
        if (message.available()) {
            if (state.localEntities.addAll(message.entities())) {
                state.slot.needFullEntities = true;
            }
        } else {
            if (state.localEntities.removeAll(message.entities())) {
                state.slot.needFullEntities = true;
            }
        }
        if (!message.sections().isEmpty()) {
            if (message.available()) {
                ready.removeIf(item -> item.slot.key == message.portalKey() && state.localSections.contains(item.coordinate));
            } else {
                // A released section may have already been skipped by the initial scan.
                state.initialCursor = 0;
            }
            state.captureCursor = 0;
        }
        return true;
    }

    synchronized ViewStreamMessage.EntityFrame localEntities(ViewStreamMessage.EntityFrame frame) {
        State<B> state = states.get(frame.portalKey());
        if (state == null || state.localEntities.isEmpty()) {
            return frame;
        }
        List<EntitySnapshot> entities = new ArrayList<>(frame.entities().size());
        List<UUID> present = new ArrayList<>(frame.presentIds().size());
        for (EntitySnapshot entity : frame.entities()) {
            if (!state.localEntities.contains(entity.id())) {
                entities.add(entity);
            }
        }
        for (UUID id : frame.presentIds()) {
            if (!state.localEntities.contains(id)) {
                present.add(id);
            }
        }
        return entities.size() == frame.entities().size() && present.size() == frame.presentIds().size() ? frame
            : new ViewStreamMessage.EntityFrame(frame.portalKey(), frame.entitySeq(), entities, present, frame.presence());
    }

    synchronized boolean localEntity(int portalKey, UUID entity) {
        State<B> state = states.get(portalKey);
        return state != null && state.localEntities.contains(entity);
    }

    synchronized boolean cached(ViewStreamMessage.MeshCached message) {
        State<B> state = states.get(message.portalKey());
        if (state == null || state.generation != message.generation() || message.sequence() <= state.cacheSequence) {
            return false;
        }
        for (ViewStreamMessage.MeshClaim claim : message.claims()) {
            if (!state.sections.contains(claim.x(), claim.y(), claim.z())) {
                return false;
            }
        }
        state.cacheSequence = message.sequence();
        for (ViewStreamMessage.MeshClaim claim : message.claims()) {
            MeshPlan.Coordinate coordinate = new MeshPlan.Coordinate(claim.x(), claim.y(), claim.z());
            if (message.available()) {
                state.cached.put(coordinate, claim.hash());
            } else {
                state.cached.remove(coordinate, claim.hash());
                Entry<B> entry = state.entries.get(coordinate);
                if (entry != null && entry.awaiting && entry.reusing && entry.reuseHash == claim.hash()) {
                    state.entries.remove(coordinate);
                    state.awaiting.remove(entry);
                    state.residents.remove(entry);
                    release(entry);
                    state.initialCursor = 0;
                }
            }
        }
        return true;
    }

    // Palette resolution can walk all 4096 cells. Do it outside the stream lock and only
    // for a claimed section. Recheck the claim and revision in reuse after hashing.
    synchronized boolean hasCacheClaim(Ready<B> next) {
        State<B> state = states.get(next.slot.key);
        return state != null && state.generation == next.generation && state.cached.containsKey(next.coordinate)
            && current(next);
    }

    synchronized boolean reuse(Ready<B> next, long hash) {
        State<B> state = states.get(next.slot.key);
        Long claimed = state == null ? null : state.cached.get(next.coordinate);
        if (state == null || state.generation != next.generation || claimed == null || claimed.longValue() != hash || !current(next)) {
            return false;
        }
        Entry<B> entry = state.entries.get(next.coordinate);
        entry.reusing = true;
        entry.reuseHash = hash;
        return true;
    }

    synchronized boolean current(Ready<B> next) {
        State<B> state = states.get(next.slot.key);
        Entry<B> entry = state == null ? null : state.entries.get(next.coordinate);
        return state != null && state.generation == next.generation && entry != null && entry.revision == next.revision
            && entry.awaiting && !next.slot.failed && next.slot.laneAttached;
    }

    synchronized void remove(int portalKey) {
        remove(portalKey, null);
    }

    /** Drops the view's state and releases its entries, except those {@code successor} carried on. */
    private void remove(int portalKey, State<B> successor) {
        State<B> state = states.remove(portalKey);
        schedule.remove(Integer.valueOf(portalKey));
        captureTurns.remove(portalKey);
        if (state != null) {
            for (Entry<B> entry : state.entries.values()) {
                if (successor == null || successor.entries.get(entry.coordinate) != entry) {
                    release(entry);
                }
            }
        }
        ready.removeIf(item -> item.slot.key == portalKey);
        control.removeIf(message -> portalKey(message) == portalKey);
    }

    synchronized void clear() {
        for (State<B> state : states.values()) {
            for (Entry<B> entry : state.entries.values()) {
                entry.lease.close();
            }
        }
        states.clear();
        schedule.clear();
        captureTurns.clear();
        nextScope = 0;
        ready.clear();
        control.clear();
        pending = 0;
        inFlight = 0;
    }

    /**
     * Continues a view whose depth changed: the settled sections inside the new bounds keep their entries and revisions,
     * so the client keeps drawing them and none is sent again unless its content changes. Sections still being captured
     * or sent are left out and start again in the new generation, and the client claims its local sections again.
     */
    private static <B> void carry(State<B> from, State<B> to) {
        to.revision = from.revision;
        for (Entry<B> entry : from.residents) {
            MeshPlan.Coordinate coordinate = entry.coordinate;
            if (entry.pending || entry.queued || entry.awaiting
                || !to.sections.contains(coordinate.x(), coordinate.y(), coordinate.z())) {
                continue;
            }
            to.entries.put(coordinate, entry);
            to.residents.add(entry);
        }
    }

    private void replan(State<B> state, Vec3d eye, long tick) {
        state.eye = eye;
        state.plannedTick = tick;
        BlockBox planned = MeshPlan.reached(state.geometry, state.bounds, state.reach);
        state.order = MeshFrustum.visible(state.geometry, planned, eye, state.pose, state.destinationToMesh);
        state.wanted.clear();
        for (MeshPlan.Section section : state.order) {
            state.wanted.set(state.sections.index(section.x(), section.y(), section.z()));
        }
        state.initialCursor = 0;
    }

    private Entry<B> initialEntry(State<B> state) {
        if (!initialRemaining(state)) {
            return null;
        }
        MeshPlan.Coordinate coordinate = state.order.get(state.initialCursor++).coordinate();
        Entry<B> entry = new Entry<B>(coordinate);
        state.entries.put(coordinate, entry);
        state.residents.add(entry);
        return entry;
    }

    /** Moves the initial cursor past sections already captured or held by the client; true when one is left to start. */
    private static <B> boolean initialRemaining(State<B> state) {
        while (state.initialCursor < state.order.size()) {
            MeshPlan.Coordinate coordinate = state.order.get(state.initialCursor).coordinate();
            if (!state.localSections.contains(coordinate) && !state.entries.containsKey(coordinate)) {
                return true;
            }
            state.initialCursor++;
        }
        return false;
    }

    /** The views with a capture turn this tick that may start captures, among which the capture budget is shared. */
    private int admittingTurns(int waitingDepth) {
        int admitting = 0;
        for (int i = 0; i < schedule.size(); i++) {
            State<B> other = captureTurns.contains(schedule.get(i)) ? states.get(schedule.get(i)) : null;
            if (other != null && other.slot.depth <= waitingDepth) {
                admitting++;
            }
        }
        return admitting;
    }

    /**
     * The nesting depth of the shallowest view waiting for capture capacity, or {@link Integer#MAX_VALUE}. Deeper views
     * start no captures until it starts one: the session refreshes nested views before the view they are seen through,
     * so they would otherwise take every capture that view's content frees.
     */
    private int waitingDepth() {
        int depth = Integer.MAX_VALUE;
        for (int i = 0; i < schedule.size(); i++) {
            State<B> other = states.get(schedule.get(i));
            if (other != null && other.waiting) {
                depth = Math.min(depth, other.slot.depth);
            }
        }
        return depth;
    }

    private Entry<B> refreshEntry(State<B> state, long tick, WorldChangeTracker changes) {
        if (changes != null) {
            if (state.priorityTurn && state.priorityRemaining > 0) {
                int count = Math.min(16, state.order.size());
                while (state.priorityRemaining > 0) {
                    state.priorityRemaining--;
                    if (state.priorityCursor >= count) {
                        state.priorityCursor = 0;
                    }
                    Entry<B> entry = state.entries.get(state.order.get(state.priorityCursor++).coordinate());
                    if (dirty(entry, changes) && !state.localSections.contains(entry.coordinate)) {
                        state.priorityTurn = false;
                        return entry;
                    }
                }
            }
            state.priorityTurn = true;
            for (int visited = 0; visited < 64 && state.dirtyRemaining > 0; visited++) {
                state.dirtyRemaining--;
                if (state.dirtyLimit == 0 || state.dirtyCursor >= state.dirtyLimit || state.dirtyCursor >= state.residents.size()) {
                    state.dirtyCursor = 0;
                    state.dirtyLimit = state.residents.size();
                }
                Entry<B> entry = state.residents.get(state.dirtyCursor++);
                if (dirty(entry, changes) && state.wants(entry.coordinate) && !state.localSections.contains(entry.coordinate)) {
                    return entry;
                }
            }
        }
        for (int visited = 0; visited < Math.min(64, state.residents.size()); visited++) {
            if (state.cursor >= state.residents.size()) {
                state.cursor = 0;
            }
            Entry<B> entry = state.residents.get(state.cursor++);
            if (tick - entry.checkedTick >= 20 && !entry.awaiting && !entry.queued && !entry.pending
                && state.wants(entry.coordinate) && !state.localSections.contains(entry.coordinate)) {
                return entry;
            }
        }
        return null;
    }

    private boolean dirty(Entry<B> entry, WorldChangeTracker changes) {
        if (entry == null || entry.awaiting || entry.queued || entry.pending) {
            return false;
        }
        return entry.watch != null && entry.watch.dirty(changes);
    }

    /** Leases the plate's key for the entry, so the cache keeps the section's plate while the view holds the section. */
    private static <O, B> void hold(Entry<B> entry, ViewPlate<B> plate, ViewStreamEndpoints<O, B> portals, O player) {
        if (plate.key().equals(entry.leased)) {
            return;
        }
        PlateLease next = portals.holdMeshSection(player, plate);
        entry.lease.close();
        entry.lease = next;
        entry.leased = plate.key();
    }

    private void release(Entry<B> entry) {
        entry.lease.close();
        entry.lease = PlateLease.NONE;
        entry.leased = null;
        if (entry.pending) {
            pending--;
        }
        if (entry.awaiting) {
            inFlight--;
        }
    }

    private static int portalKey(ViewStreamMessage message) {
        return switch (message) {
            case ViewStreamMessage.MeshBegin begin -> begin.portalKey();
            case ViewStreamMessage.MeshDrop drop -> drop.portalKey();
            case ViewStreamMessage.ContentReach reach -> reach.portalKey();
            default -> -1;
        };
    }

    record Ready<B>(ViewStreamSlot<B> slot, int generation, MeshPlan.Coordinate coordinate, int revision, ViewPlate<B> plate, BrickLightSource light, SectionBiomes biomes) {
    }

    private static final class State<B> {
        private final ViewStreamSlot<B> slot;
        private final int generation;
        private final ApertureDescriptor geometry;
        private final MeshPlan.Extent extent;
        private final BlockBox bounds;
        private final BlockBox sections;
        private final ArrayList<Entry<B>> capturing = new ArrayList<Entry<B>>(MAX_PENDING_CAPTURES);
        private final HashMap<MeshPlan.Coordinate, Entry<B>> entries = new HashMap<MeshPlan.Coordinate, Entry<B>>();
        private final ArrayList<Entry<B>> residents = new ArrayList<Entry<B>>();
        private final BitSet wanted = new BitSet();
        private final HashSet<Entry<B>> awaiting = new HashSet<Entry<B>>();
        private final Set<MeshPlan.Coordinate> localSections = new HashSet<>();
        private final Set<UUID> localEntities = new HashSet<>();
        private final HashMap<MeshPlan.Coordinate, Long> cached = new HashMap<>();
        private int localSequence;
        private int cacheSequence;
        private boolean localAllowed;
        private List<MeshPlan.Section> order = new ArrayList<MeshPlan.Section>();
        private Vec3d eye;
        private ViewStreamMessage.PortalAffine pose;
        private OpticTransform destinationToMesh;
        private long plannedTick;
        private int cursor;
        private int dirtyCursor;
        private int dirtyLimit;
        private int priorityCursor;
        private int priorityRemaining;
        private boolean priorityTurn = true;
        private int dirtyRemaining;
        private int initialCursor;
        private int captureCursor;
        private int captureSequence;
        private int revision;
        private int reach;
        private boolean begun;
        /** The view's last capture turn could start none of its remaining sections because the capture capacity was full. */
        private boolean waiting;

        private boolean wants(MeshPlan.Coordinate section) {
            return wanted.get(sections.index(section.x(), section.y(), section.z()));
        }

        private State(ViewStreamSlot<B> slot, int generation, ApertureDescriptor geometry, MeshPlan.Extent extent) {
            this.slot = slot;
            this.generation = generation;
            this.geometry = geometry;
            this.extent = extent;
            this.bounds = MeshPlan.bounds(geometry, extent);
            this.sections = bounds.sectionBounds();
            this.reach = geometry.depthBlocks();
        }
    }

    private static final class Entry<B> {
        private final MeshPlan.Coordinate coordinate;
        private WeakReference<ViewPlate<B>> previous = new WeakReference<ViewPlate<B>>(null);
        private PlateLease lease = PlateLease.NONE;
        private ViewPlateKey leased;
        private ViewPlate.ChangeWatch watch;
        private int revision;
        private long checkedTick;
        private long started;
        private boolean pending;
        private boolean queued;
        private boolean awaiting;
        private boolean reusing;
        private long reuseHash;
        private boolean hasHash;
        private long contentHash;
        private int backingState;

        private Entry(MeshPlan.Coordinate coordinate) {
            this.coordinate = coordinate;
        }
    }
}
