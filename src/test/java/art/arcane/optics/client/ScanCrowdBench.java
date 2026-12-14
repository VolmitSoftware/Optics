package art.arcane.optics.client;

import art.arcane.optics.claim.SharedClaims;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.plate.ViewPlate;
import art.arcane.optics.scan.CellScan;
import art.arcane.optics.scan.ScanMode;
import art.arcane.optics.volume.FrustumFit;
import art.arcane.optics.volume.LodPolicy;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;

/** Fits and scans the vanilla projection independently for moving eyes on one destination plate. */
public final class ScanCrowdBench {
    private static final ThreadMXBean CPU = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private final ClientSweepScene scene;
    private final ScanMode mode;
    private final ViewPlate<String> plate;
    private final Viewer[] viewers;
    private final SharedClaims<String, ClientSweepScene.SceneView> shared;

    private ScanCrowdBench(ClientSweepScene scene, ScanMode mode, int count, boolean shareClaims) {
        this.scene = scene;
        this.mode = mode;
        plate = scene.plate(true, mode);
        shared = shareClaims ? new SharedClaims<>(scene.new Destination().destView()) : null;
        viewers = new Viewer[count];
        for (int i = 0; i < count; i++) viewers[i] = new Viewer(i);
    }

    private final class Viewer {
        final CellScan<String, String, Object, ClientSweepScene.ScanPortal, ClientSweepScene.SceneView> scan = scene.scanner(false, shared);
        final FrustumFit fit = new FrustumFit(new FrustumFit.Options(0, ClientSweepScene.NEAR_PLANE_PADDING,
            ClientSweepScene.CULLING_RATIO, ClientSweepScene.APERTURE_PADDING));
        final ClientSweepScene.Destination destination = scene.new Destination();
        final int index;

        Viewer(int index) { this.index = index; }

        int pass(int frame, boolean resample) {
            var origin = scene.localOrigin;
            double x = origin.x() + 3.0 + (index % 8) * .25;
            double z = origin.z() + ((index / 8) % 16 - 8) * .22 + Math.sin(frame * .31 + index) * .65;
            var eye = new Vec3d(x, origin.y() + (index / 128) * .45, z);
            var frustum = fit.fit(scene.aperture, scene.localFrame, eye, scene.depth, scene.lateral);
            scan.run(destination, null, eye, frustum, scene.depth, resample, false, true, mode, plate, false, LodPolicy.NONE);
            var delta = scan.claimDelta();
            int updates = delta.changedKeys().size() + delta.removedKeys().size();
            scan.commit();
            return updates;
        }
    }

    private void run(int rounds, boolean resample) {
        long[] times = new long[rounds];
        long[] cpu = new long[rounds];
        long[] allocations = new long[rounds];
        long claims = 0, updates = 0, hits = 0;
        for (int pass = -6; pass < rounds; pass++) {
            long bytes = CPU.getCurrentThreadAllocatedBytes();
            long startCpu = CPU.getCurrentThreadCpuTime();
            long start = System.nanoTime();
            for (var viewer : viewers) {
                int changes = viewer.pass(pass, resample);
                if (pass >= 0) {
                    claims += viewer.scan.claims().size();
                    updates += changes;
                    hits += viewer.scan.plateHits();
                }
            }
            if (pass >= 0) {
                times[pass] = System.nanoTime() - start;
                cpu[pass] = CPU.getCurrentThreadCpuTime() - startCpu;
                allocations[pass] = CPU.getCurrentThreadAllocatedBytes() - bytes;
            }
        }
        Arrays.sort(times);
        Arrays.sort(cpu);
        Arrays.sort(allocations);
        System.out.printf("SCAN viewers=%d depth=%d culled=%b resample=%b claims=%d updates=%d hits=%d cpu_ns=%d median_ns=%d p95_ns=%d alloc=%d shared=%b%n",
            viewers.length, scene.depth, mode.observerOcclusion(), resample, claims, updates, hits, cpu[rounds / 2],
            times[rounds / 2], times[(int) Math.ceil(rounds * .95) - 1], allocations[rounds / 2], shared != null);
    }

    public static void main(String[] args) {
        if (args.length == 0) args = new String[]{"128", "12", "25"};
        int count = Integer.parseInt(args[0]);
        int depth = Integer.parseInt(args[1]);
        int rounds = Integer.parseInt(args[2]);
        boolean shareClaims = args.length > 3 && args[3].equals("shared");
        for (var mode : new ScanMode[]{ClientSweepScene.OPEN_SCAN, ClientSweepScene.CULLED_SCAN}) {
            var crowd = new ScanCrowdBench(ClientSweepScene.rtpWall(depth, 6), mode, count, shareClaims);
            crowd.run(rounds, false);
            crowd.run(rounds, true);
        }
    }
}
