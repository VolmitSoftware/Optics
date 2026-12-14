package art.arcane.optics.stream;

import art.arcane.optics.client.MeshPlan;
import art.arcane.optics.math.BlockBox;
import art.arcane.optics.plate.PlateCell;
import art.arcane.optics.plate.PlateGrid;
import art.arcane.optics.plate.ViewPlate;
import art.arcane.optics.plate.ViewPlateCache;
import art.arcane.optics.plate.ViewPlateKey;
import art.arcane.optics.scan.Sample;
import art.arcane.optics.view.WorldChangeTracker;
import com.sun.management.ThreadMXBean;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

/** One shared portal and plate cache, independent client palettes, acknowledgements and frame windows. */
public final class MeshCrowdBench implements AutoCloseable {
    private static final ThreadMXBean CPU = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final UUID WORLD = new UUID(9, 1);
    private static final String STONE = "minecraft:stone";
    private static final String ORE = "minecraft:diamond_ore";
    private final FakeEndpoints access = new FakeEndpoints(new ArrayList<>());
    private final SessionPortal portal = access.add(new SessionPortal("shared", 0));
    private final AtomicLong clock = new AtomicLong(1_000_000_000_000L);
    private final Map<String, Peer> peers = new HashMap<>();
    private final ViewStreamSessionRegistry<String, String> registry;
    private BlockBox target;
    private String marker = STONE;
    private long tick;
    private Peer stalled;
    private int packets;
    private long bytes;
    private long elapsed;
    private long allocated;
    private long cpu;

    MeshCrowdBench(int viewers, int depth) throws ViewStreamProtocolException {
        access.meshDistance = depth;
        access.meshChanges = new WorldChangeTracker();
        access.plateFactory = this::terrain;
        access.plateCache = new ViewPlateCache<>(access.meshChanges, job -> access.plateCache.publish(job, job.result()), clock::get);
        var transport = new ViewStreamTransport<String>() {
            public void send(String name, byte[] payload) {
                peers.get(name).frames.add(payload);
                packets++;
                bytes += payload.length;
            }
            public void flush(String name) { }
            public boolean linkUncompressed(String name) { return false; }
        };
        var platform = new ViewStreamPlatform<String, String>(transport, access, null, null, null, Runnable::run,
            Function.identity(), SessionHarness.DATA_VERSION, SessionHarness.NATIVE_CAPS, clock::get,
            (message, error) -> { throw new AssertionError(message, error); }, List.of(), null);
        registry = new ViewStreamSessionRegistry<>(platform, SessionHarness.defaults());
        for (int i = 0; i < viewers; i++) {
            String name = "observer" + i;
            var peer = new Peer(registry.open(new UUID(2, i), name, 0L));
            peers.put(name, peer);
            peer.connect();
        }
        reset();
    }

    private ViewPlate<String> terrain(ViewPlateKey key, BlockBox box) {
        if (target == null) target = box;
        var writer = new PlateGrid.Writer<String>(box);
        var states = List.of(STONE, "minecraft:gravel", "minecraft:granite", "minecraft:andesite").stream()
            .map(s -> new PlateCell<>(Sample.Kind.BLOCK, s, s, null)).toList();
        for (int y = box.minY(); y <= box.maxY(); y++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                for (int x = box.minX(); x <= box.maxX(); x++) {
                    writer.put(x, y, z, states.get((x * 31 + z * 17 + y / 3) & 3));
                }
            }
        }
        if (box.equals(target)) {
            writer.put(box.minX(), box.minY(), box.minZ(), new PlateCell<>(Sample.Kind.BLOCK, marker, marker, null));
        }
        var grid = writer.finish();
        return new ViewPlate<>(key, grid, 0L, 0L, WORLD, access.meshChanges.currentVersion(),
            box.minX() >> 4, box.minZ() >> 4, box.maxX() >> 4, box.maxZ() >> 4, ViewPlate.estimateBytes(grid), null, box);
    }

    private final class Peer {
        private final List<byte[]> frames = new ArrayList<>();
        private final ClientModel client = new ClientModel(registry.codec());
        private final ViewStreamSession<String, String> session;
        private String observed;
        private int sections;

        Peer(ViewStreamSession<String, String> session) {
            this.session = session;
        }

        void connect() throws ViewStreamProtocolException {
            session.brand("fabric");
            session.offer(ViewStreamPhase.CONFIGURATION);
            client.receive(frames);
            var hello = client.hello(SessionHarness.DATA_VERSION, SessionHarness.NATIVE_CAPS, "fabric", 0L);
            if (session.receive(hello, 0, hello.length) != ViewStreamInbound.HELLO_ACCEPTED) throw new AssertionError();
            client.receive(frames);
            client.autoAck = true;
        }

        void acknowledge() throws ViewStreamProtocolException {
            while (!frames.isEmpty()) {
                client.receive(frames);
                for (var message : client.received) {
                    if (message instanceof ViewStreamMessage.MeshSection section) {
                        sections++;
                        if (target.minX() >> 4 == section.sectionX() && target.minY() >> 4 == section.sectionY()
                            && target.minZ() >> 4 == section.sectionZ()) {
                            observed = client.palette.get(section.brick().paletteIdAt(0));
                        }
                        client.outbound.add(registry.codec().encodeC2S(new ViewStreamMessage.MeshAck(section.portalKey(),
                            section.generation(), section.sectionX(), section.sectionY(), section.sectionZ(), section.revision())));
                    }
                }
                client.received.clear();
                for (byte[] response : client.outbound) {
                    var result = session.receive(response, 0, response.length);
                    if (result != ViewStreamInbound.HANDLED) throw new AssertionError(result);
                }
                client.outbound.clear();
            }
            if (session.state() != ViewStreamSessionState.CLIENT_VIEW || session.stats().c2sDropped() != 0) {
                throw new AssertionError(session.stats());
            }
        }
    }

    private void reset() {
        elapsed = allocated = cpu = bytes = packets = 0;
    }

    void step() throws ViewStreamProtocolException {
        clock.addAndGet(SessionHarness.TICK_NANOS);
        access.tick = ++tick;
        long c = CPU.getCurrentThreadCpuTime();
        long a = CPU.getCurrentThreadAllocatedBytes();
        long t = System.nanoTime();
        for (var peer : peers.values()) peer.session.tick(tick);
        elapsed += System.nanoTime() - t;
        allocated += CPU.getCurrentThreadAllocatedBytes() - a;
        cpu += CPU.getCurrentThreadCpuTime() - c;
        for (var peer : peers.values()) if (peer != stalled) peer.acknowledge();
        access.events.clear();
        access.meshRequests.clear();
    }

    void holdFirst(boolean hold) {
        stalled = hold ? peers.get("observer0") : null;
    }

    boolean current(int index) {
        return marker.equals(peers.get("observer" + index).observed);
    }

    long encodes() {
        return registry.encodes();
    }

    int edit() throws ViewStreamProtocolException {
        return edit(marker.equals(STONE) ? ORE : STONE);
    }

    int edit(String replacement) throws ViewStreamProtocolException {
        marker = replacement;
        access.meshChanges.markChanged(WORLD, target.minX(), target.minY(), target.minZ());
        // Publish the replacement once, before timing session fan-out.
        access.meshSection("observer0", portal.id, target, access.meshDistance);
        for (int latency = 1; latency <= 40; latency++) {
            step();
            if (peers.values().stream().allMatch(p -> p == stalled || marker.equals(p.observed))) return latency;
        }
        throw new AssertionError("Edit missed by " + peers.values().stream().filter(p -> !marker.equals(p.observed)).count());
    }

    private void measure(int rounds, boolean changes) throws ViewStreamProtocolException {
        long[] wall = new long[rounds];
        long[] time = new long[rounds];
        long[] allocation = new long[rounds];
        long traffic = 0;
        int frames = 0;
        int maxTicks = 0;
        long encodes = registry.encodes();
        for (int i = 0; i < rounds; i++) {
            reset();
            if (changes) maxTicks = Math.max(maxTicks, edit());
            else step();
            wall[i] = elapsed;
            time[i] = cpu;
            allocation[i] = allocated;
            traffic += bytes;
            frames += packets;
        }
        Arrays.sort(wall);
        Arrays.sort(time);
        Arrays.sort(allocation);
        System.out.printf("MESH viewers=%d depth=%d edits=%d rounds=%d packets=%d bytes=%d encodes=%d max_ticks=%d median_ns=%d p95_ns=%d cpu_ns=%d alloc=%d%n",
            peers.size(), access.meshDistance, changes ? 1 : 0, rounds, frames, traffic, registry.encodes() - encodes, maxTicks,
            wall[rounds / 2], wall[(int) Math.ceil(rounds * 0.95) - 1], time[rounds / 2], allocation[rounds / 2]);
    }

    int load() throws ViewStreamProtocolException {
        int sections = MeshPlan.visible(portal.geometry(new SessionPalette()).withDepth(access.meshDistance), access.eye).size();
        int limit = 40 + sections / (MeshStream.MAX_PENDING_CAPTURES / 2);
        for (int i = 0; i < limit && peers.values().stream().anyMatch(p -> p.sections < sections); i++) step();
        if (sections == 0 || peers.values().stream().anyMatch(p -> p.sections != sections || !STONE.equals(p.observed))) {
            throw new AssertionError("Initial coverage " + peers.get("observer0").sections + " of " + sections);
        }
        return sections;
    }

    private void run(int rounds) throws ViewStreamProtocolException {
        int sections = load();
        System.out.printf("WARM viewers=%d sections=%d frames=%d bytes=%d encodes=%d%n", peers.size(), sections, packets, bytes, registry.encodes());
        for (int i = 0; i < 8; i++) edit();
        measure(rounds, false);
        measure(rounds, true);
    }

    @Override
    public void close() {
        registry.shutdown();
        if (access.openLeases != 0) throw new AssertionError("Outstanding leases " + access.openLeases);
        access.plateCache.clear();
    }

    public static void main(String[] args) throws ViewStreamProtocolException {
        if (args.length == 0) args = new String[]{"128", "64", "51"};
        try (var crowd = new MeshCrowdBench(Integer.parseInt(args[0]), Integer.parseInt(args[1]))) {
            crowd.run(Integer.parseInt(args[2]));
        }
    }
}
