package art.arcane.optics.client;

import art.arcane.optics.math.CellKeys;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.scan.ScanMode;
import art.arcane.optics.volume.FrustumFit;
import art.arcane.optics.volume.LodPolicy;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class VisibilityEditTest {
    @Test
    void isolatedSolidsCastAndReleaseTheSameShadowAsFreshScans() {
        for (var template : List.of(ClientSweepScene.floorHatch(18, 9), ClientSweepScene.rtpWall(18, 9),
            ClientSweepScene.archedDoor(18, 9))) {
            for (var mode : List.of(ClientSweepScene.OPEN_SCAN, ClientSweepScene.CULLED_SCAN)) {
                for (int side : new int[]{1, -1}) check(template, mode, side, 0, 0);
            }
        }
    }

    @Test
    void obliqueEditsMatchFreshScansFromBothSidesOfEachOpening() {
        var random = new java.util.Random(297);
        for (var scene : List.of(ClientSweepScene.floorHatch(18, 9), ClientSweepScene.rtpWall(18, 9),
            ClientSweepScene.archedDoor(18, 9))) {
            for (int i = 0; i < 12; i++) {
                check(scene, ClientSweepScene.CULLED_SCAN, i % 2 == 0 ? 1 : -1,
                    random.nextDouble(-1.2, 1.2), random.nextDouble(-1.2, 1.2));
            }
        }
    }

    private void check(ClientSweepScene template, ScanMode mode, int side, double horizontal, double vertical) {
        var blocks = new HashMap<Long, String>();
        var scene = new ClientSweepScene(template.aperture, template.localFrame, template.remoteFrame,
            template.remoteOrigin, template.depth, template.lateral, (x, y, z) -> ClientSweepScene.STONE,
            (x, y, z) -> blocks.getOrDefault(CellKeys.pack(x, y, z), ClientSweepScene.AIR));
        var dest = scene.new Destination();
        var scan = scene.scanner(false);
        var fit = new FrustumFit(new FrustumFit.Options(0, ClientSweepScene.NEAR_PLANE_PADDING,
            ClientSweepScene.CULLING_RATIO, ClientSweepScene.APERTURE_PADDING));
        var n = scene.localFrame.getNormal();
        var p = scene.localOrigin;
        var right = scene.localFrame.getRight();
        var up = scene.localFrame.getUp();
        var eye = new Vec3d(p.x() + side * 3 * n.x() + horizontal * right.x() + vertical * up.x(),
            p.y() + side * 3 * n.y() + horizontal * right.y() + vertical * up.y(),
            p.z() + side * 3 * n.z() + horizontal * right.z() + vertical * up.z());
        var volume = fit.fit(scene.aperture, scene.localFrame, eye, scene.depth, scene.lateral);
        scan.run(dest, null, eye, volume, scene.depth, true, false, true, mode, null, false, LodPolicy.NONE);
        scan.commit();
        int initial = scan.claims().size();
        var edits = new LongOpenHashSet();
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                long key = CellKeys.pack((int) Math.floor(p.x()) - side * 4 * n.x() + x * right.x() + y * up.x(),
                    (int) Math.floor(p.y()) - side * 4 * n.y() + x * right.y() + y * up.y(),
                    (int) Math.floor(p.z()) - side * 4 * n.z() + x * right.z() + y * up.z());
                if (scan.claims().containsKey(key)) edits.add(scan.claims().get(key).getLightRemoteKey());
            }
        }
        assertFalse(edits.isEmpty());
        // A player returning after an edit first scans a view that already
        // contains the obstruction. Removing it should restore the full shadow.
        var returning = scene.scanner(false);
        int hidden = 0;
        for (String state : List.of(ClientSweepScene.STONE, ClientSweepScene.ORE, ClientSweepScene.AIR)) {
            for (long key : edits) blocks.put(key, state);
            if (state.equals(ClientSweepScene.STONE)) {
                assertNull(scan.patchOpaque(dest, edits, (a, b) -> true));
                assertNull(scan.patchVisible(dest, edits, (a, b) -> false, true));
                if (mode.buriedCellCulling()) {
                    long edge = edits.longStream().max().orElseThrow();
                    long neighbour = CellKeys.pack(CellKeys.unpackX(edge) + 1, CellKeys.unpackY(edge), CellKeys.unpackZ(edge));
                    while (edits.contains(neighbour)) neighbour = CellKeys.pack(CellKeys.unpackX(neighbour) + 1,
                        CellKeys.unpackY(neighbour), CellKeys.unpackZ(neighbour));
                    blocks.put(neighbour, ClientSweepScene.STONE);
                    assertNull(scan.patchVisible(dest, edits, (a, b) -> true, true));
                    blocks.remove(neighbour);
                }
                assertEquals(initial, scan.claims().size());
            } else if (mode.observerOcclusion() && state.equals(ClientSweepScene.AIR)) {
                long key = edits.iterator().nextLong();
                blocks.put(key, ClientSweepScene.STONE);
                assertNull(scan.patchVisible(dest, edits, (a, b) -> true, true));
                assertEquals(initial - hidden, scan.claims().size());
                var partial = new LongOpenHashSet(edits);
                partial.remove(key);
                assertNull(returning.patchVisible(dest, partial, (a, b) -> true, true));
                assertEquals(initial - hidden, returning.claims().size());
                blocks.remove(key);
            }
            var delta = scan.patchVisible(dest, edits, (a, b) -> true, true);
            assertNotNull(delta);
            var expected = scene.serverClaims(eye, mode, false);
            if (state.equals(ClientSweepScene.STONE)) {
                returning.run(dest, null, eye, volume, scene.depth, true, true, true, mode, null, false, LodPolicy.NONE);
                returning.commit();
            } else {
                var update = returning.patchVisible(dest, edits, (a, b) -> true, true);
                assertNotNull(update, "the isolated obstruction was present at first sight");
                assertEquals(delta.changedKeys(), update.changedKeys());
                assertEquals(delta.removedKeys(), update.removedKeys());
            }
            assertEquals(expected.keySet(), returning.claims().keySet());
            for (long key : expected.keySet()) {
                assertTrue(expected.get(key).sameBlock(returning.claims().get(key)));
                assertTrue(expected.get(key).sameLightSource(returning.claims().get(key)));
            }
            assertEquals(expected.size(), scan.claims().size());
            assertEquals(expected.keySet(), scan.claims().keySet());
            for (long key : expected.keySet()) {
                var claim = scan.claims().get(key);
                assertTrue(expected.get(key).sameBlock(claim));
                assertTrue(expected.get(key).sameLightSource(claim));
            }
            if (state.equals(ClientSweepScene.STONE)) {
                hidden = initial - expected.size();
                assertEquals(mode.observerOcclusion(), hidden > 0);
                assertEquals(hidden, delta.removedKeys().size());
            } else if (state.equals(ClientSweepScene.AIR)) {
                assertEquals(initial, scan.claims().size());
                assertEquals(edits.size() + hidden, delta.changedKeys().size());
            }
        }
    }
}
