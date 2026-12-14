package art.arcane.optics.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import art.arcane.optics.math.Vec3d;
import art.arcane.optics.volume.FrustumFit;
import art.arcane.optics.volume.LodPolicy;
import java.util.List;
import org.junit.jupiter.api.Test;

final class SharedPlateScanTest {
    @Test
    void sharedTerrainAndLiveSamplingAgreeFromBothSidesAcrossShapeLightAndVisibilityChanges() {
        int hits = 0;
        for (var scene : List.of(ClientSweepScene.rtpWall(9, 5), ClientSweepScene.archedDoor(10, 5), ClientSweepScene.floorHatch(11, 6))) {
            var normal = scene.localFrame.getNormal();
            var right = scene.localFrame.getRight();
            var origin = scene.localOrigin;
            for (var mode : List.of(ClientSweepScene.CULLED_SCAN, ClientSweepScene.OPEN_SCAN)) {
                for (boolean front : List.of(false, true)) {
                    var plate = scene.plate(front, mode);
                    for (boolean blackout : List.of(false, true)) {
                        var cached = scene.scanner(blackout);
                        var live = scene.scanner(blackout);
                        var fit = new FrustumFit(new FrustumFit.Options(0, ClientSweepScene.NEAR_PLANE_PADDING,
                            ClientSweepScene.CULLING_RATIO, ClientSweepScene.APERTURE_PADDING));
                        for (int i = 0; i < 8; i++) {
                            double distance = (front ? 1 : -1) * (0.55 + i * 0.64);
                            double offset = Math.sin(i) * 1.75;
                            var eye = new Vec3d(origin.x() + distance * normal.x() + offset * right.x(),
                                origin.y() + distance * normal.y() + offset * right.y(),
                                origin.z() + distance * normal.z() + offset * right.z());
                            var volume = fit.fit(scene.aperture, scene.localFrame, eye, scene.depth, scene.lateral);
                            boolean resample = (i & 1) == 0;
                            cached.run(scene.new Destination(), null, eye, volume, scene.depth, resample, false, true, mode, plate, false, LodPolicy.NONE);
                            live.run(scene.new Destination(), null, eye, volume, scene.depth, resample, false, true, mode, null, false, LodPolicy.NONE);
                            hits += cached.plateHits();
                            assertEquals(live.claims().size(), cached.claims().size());
                            assertEquals(live.claimDelta().changedKeys(), cached.claimDelta().changedKeys());
                            assertEquals(live.claimDelta().removedKeys(), cached.claimDelta().removedKeys());
                            for (var entry : live.claims().long2ObjectEntrySet()) {
                                var expected = entry.getValue();
                                var actual = cached.claims().get(entry.getLongKey());
                                assertNotNull(actual);
                                assertEquals(expected.getData(), actual.getData());
                                assertEquals(expected.isBlackout(), actual.isBlackout());
                                assertEquals(expected.isMaskAir(), actual.isMaskAir());
                                assertEquals(expected.getLightingPolicy(), actual.getLightingPolicy());
                                assertEquals(expected.getLightRemoteKey(), actual.getLightRemoteKey());
                                assertSame(expected.getLightView(), actual.getLightView());
                            }
                            cached.commit();
                            live.commit();
                        }
                    }
                }
            }
        }
        assertTrue(hits > 1000);
    }
}
