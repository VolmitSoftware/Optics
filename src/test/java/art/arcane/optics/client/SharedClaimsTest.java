package art.arcane.optics.client;

import art.arcane.optics.claim.SharedClaims;
import art.arcane.optics.math.CellKeys;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.volume.FrustumFit;
import art.arcane.optics.volume.LodPolicy;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class SharedClaimsTest {
    @Test
    void coordinateCollisionsAndTransformedStatesCannotChangeExistingClaims() {
        var pool = new SharedClaims<String, String>("world");
        assertFalse(pool.belongsTo(new String("world")));
        long origin = CellKeys.pack(-32, -64, -16);
        var first = pool.sample("north", origin);
        first.setGlobalId(42);
        assertSame(first, pool.sample(new String("north"), origin));
        assertNotSame(first.withHeld(true), pool.sample("north", origin));
        assertFalse(first.isHeld());
        assertNotSame(first.withFullBright(true), pool.sample("north", origin));
        assertFalse(first.isFullBright());
        assertNotEquals(42, pool.sample("south", origin).getGlobalId());
        for (long collision : new long[]{CellKeys.pack(32, -64, -16), CellKeys.pack(-32, 0, -16),
            CellKeys.pack(-32, -64, 48)}) {
            assertEquals(collision, pool.sample("north", collision).getLightRemoteKey());
            assertEquals(origin, pool.sample("north", origin).getLightRemoteKey());
        }
        assertEquals(42, first.getGlobalId());
        assertEquals("north", first.getData());
    }

    @Test
    void observersShareOnlyMatchingValuesAndPreserveIndependentVisibility() {
        for (var scene : List.of(ClientSweepScene.floorHatch(14, 8), ClientSweepScene.archedDoor(14, 8),
            ClientSweepScene.rtpWall(14, 8))) {
            var destination = scene.new Destination();
            var pool = new SharedClaims<String, ClientSweepScene.SceneView>(destination.destView());
            var fit = new FrustumFit(new FrustumFit.Options(0, ClientSweepScene.NEAR_PLANE_PADDING,
                ClientSweepScene.CULLING_RATIO, ClientSweepScene.APERTURE_PADDING));
            var origin = scene.localOrigin;
            var normal = scene.localFrame.getNormal();
            var right = scene.localFrame.getRight();
            var previous = scene.scanner(false, pool);
            for (int offset = -1; offset <= 1; offset++) {
                var eye = new Vec3d(origin.x() + 3 * normal.x() + offset * right.x(),
                    origin.y() + 3 * normal.y() + offset * right.y(),
                    origin.z() + 3 * normal.z() + offset * right.z());
                var scan = scene.scanner(false, pool);
                var volume = fit.fit(scene.aperture, scene.localFrame, eye, scene.depth, scene.lateral);
                scan.run(destination, null, eye, volume, scene.depth, true, false, true,
                    ClientSweepScene.OPEN_SCAN, scene.plate(true, ClientSweepScene.OPEN_SCAN), false, LodPolicy.NONE);
                scan.commit();
                var expected = scene.serverClaims(eye, ClientSweepScene.OPEN_SCAN, false);
                assertEquals(expected.keySet(), scan.claims().keySet());
                int common = 0;
                for (long key : expected.keySet()) {
                    var claim = scan.claims().get(key);
                    assertTrue(expected.get(key).sameBlock(claim));
                    assertTrue(expected.get(key).sameLightSource(claim));
                    if (previous.claims().containsKey(key)) {
                        assertSame(previous.claims().get(key), claim);
                        common++;
                    }
                }
                if (offset > -1) assertTrue(common > 0);
                previous.clear();
                assertEquals(expected.size(), scan.claims().size());
                previous = scan;
            }
        }
    }
}
