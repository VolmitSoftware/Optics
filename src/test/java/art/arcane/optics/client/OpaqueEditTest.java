package art.arcane.optics.client;

import art.arcane.optics.math.CellKeys;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.volume.FrustumFit;
import art.arcane.optics.volume.LodPolicy;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class OpaqueEditTest {
    @Test
    void onlyCommittedOpaqueSubstitutionsMaySkipTheScan() {
        for (var template : List.of(ClientSweepScene.floorHatch(9, 5), ClientSweepScene.rtpWall(9, 5))) {
            for (int side : new int[]{-1, 1}) {
                var blocks = new HashMap<Long, String>();
                var scene = new ClientSweepScene(template.aperture, template.localFrame, template.remoteFrame,
                    template.remoteOrigin, template.depth, template.lateral,
                    (x, y, z) -> blocks.getOrDefault(CellKeys.pack(x, y, z), ClientSweepScene.STONE));
                var scan = scene.scanner(false);
                var destination = scene.new Destination();
                var fit = new FrustumFit(new FrustumFit.Options(0, ClientSweepScene.NEAR_PLANE_PADDING,
                    ClientSweepScene.CULLING_RATIO, ClientSweepScene.APERTURE_PADDING));
                var n = scene.localFrame.getNormal();
                var p = scene.localOrigin;
                var eye = new Vec3d(p.x() + side * 3 * n.x(), p.y() + side * 3 * n.y(), p.z() + side * 3 * n.z());
                var volume = fit.fit(scene.aperture, scene.localFrame, eye, scene.depth, scene.lateral);
                scan.run(destination, null, eye, volume, scene.depth, true, false, true,
                    ClientSweepScene.OPEN_SCAN, null, false, LodPolicy.NONE);
                scan.commit();
                var keys = scan.claims().keySet().iterator();
                long first = keys.nextLong();
                long second = keys.nextLong();
                long a = scan.claims().get(first).getLightRemoteKey();
                long b = scan.claims().get(second).getLightRemoteKey();
                var edits = LongOpenHashSet.of(a, b);
                blocks.put(a, ClientSweepScene.ORE);
                blocks.put(b, ClientSweepScene.AIR);
                assertNull(scan.patchOpaque(destination, edits, (x, y) -> true));
                assertEquals(ClientSweepScene.STONE, scan.claims().get(first).getData());
                blocks.put(b, ClientSweepScene.GRASS);
                assertNull(scan.patchOpaque(destination, edits, (x, y) -> false));
                var delta = scan.patchOpaque(destination, edits, (x, y) -> true);
                assertNotNull(delta);
                assertEquals(LongOpenHashSet.of(first, second), delta.changedKeys());
                assertTrue(delta.removedKeys().isEmpty());
                assertEquals(ClientSweepScene.ORE, scan.claims().get(first).getData());
                assertEquals(ClientSweepScene.GRASS, scan.claims().get(second).getData());
                assertTrue(scan.patchOpaque(destination, edits, (x, y) -> true).changedKeys().isEmpty());
                var full = scene.scanner(false);
                full.run(destination, null, eye, volume, scene.depth, true, false, true,
                    ClientSweepScene.OPEN_SCAN, null, false, LodPolicy.NONE);
                assertEquals(full.claims().keySet(), scan.claims().keySet());
                for (long key : full.claims().keySet()) {
                    assertEquals(full.claims().get(key).getData(), scan.claims().get(key).getData());
                    assertEquals(full.claims().get(key).getLightRemoteKey(), scan.claims().get(key).getLightRemoteKey());
                }
            }
        }
    }
}
