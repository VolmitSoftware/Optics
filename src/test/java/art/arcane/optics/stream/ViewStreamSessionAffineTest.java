package art.arcane.optics.stream;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import art.arcane.optics.client.MeshFrustum;
import art.arcane.optics.client.MeshPlan;
import art.arcane.optics.frame.OpticTransform;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.portal.PortalPose;
import art.arcane.optics.shape.ShapeDescriptor;
import art.arcane.optics.stream.ViewStreamMessage.Portal;
import art.arcane.optics.stream.ViewStreamMessage.PortalAffine;
import art.arcane.optics.transform.Affine;
import art.arcane.optics.transform.Quaternion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ViewStreamSessionAffineTest {
    private final SessionPortal root = new SessionPortal("root", 0);
    private final SessionPortal child = new SessionPortal("child", 8);
    private final UUID branch = ViewStreamSlot.contextId(root.id, child.id);
    private final Scene scene = new Scene();

    private SessionHarness session(int window, long capabilities) throws ViewStreamProtocolException {
        var harness = new SessionHarness(SessionHarness.options(false, window));
        harness.access.meshDistance = 64;
        harness.access.add(root);
        root.recursionDepth = 1;
        harness.access.nested.put(root.id, List.of(child));
        harness.scene = scene;
        harness.handshake(capabilities);
        return harness;
    }

    @Test
    void anEffectOnlyOpeningReceivesItsPoseWithoutClaimingTerrain() throws ViewStreamProtocolException {
        var harness = session(0, SessionHarness.NATIVE_CAPS);
        harness.access.interest.clear();
        harness.access.effect(root);
        harness.tick();
        var initial = geometryAndPoses(harness);
        assertEquals(2, initial.size());
        assertPair(initial, 0, 1, 0);
        assertTrue(harness.access.meshRequests.isEmpty());
        scene.animateRoot = true;
        harness.tick();
        var moved = geometryAndPoses(harness);
        assertEquals(1, moved.size());
        var pose = assertInstanceOf(PortalAffine.class, moved.getFirst());
        assertEquals(((Portal) initial.getFirst()).portalKey(), pose.portalKey());
        assertEquals(2, pose.apertureToSource().translation().y());
        assertTrue(harness.access.meshRequests.isEmpty());
        assertTrue(harness.warnings.isEmpty(), harness.warnings.toString());
    }

    @Test
    void eachGeometryPublicationResendsItsOwnPoseEvenWhenThePoseDidNotChange() throws ViewStreamProtocolException {
        var harness = session(0, SessionHarness.NATIVE_CAPS);
        harness.tick();
        var initial = geometryAndPoses(harness);
        assertPair(initial, 0, 1, 0);
        assertPair(initial, 2, 1, ((Portal) initial.get(0)).portalKey());
        harness.tick();
        assertTrue(geometryAndPoses(harness).isEmpty(), "stationary poses are deduplicated");
        child.frontSide = !child.frontSide;
        child.geometryRevision++;
        harness.tick();
        var updated = geometryAndPoses(harness);
        assertPair(updated, 0, 2, 0);
        assertPair(updated, 2, 2, ((Portal) updated.get(0)).portalKey());
        assertTrue(harness.warnings.isEmpty(), harness.warnings.toString());
    }

    @Test
    void aPausedBranchSendsOnlyTheLatestPoseAfterItsMatchingGeometry() throws ViewStreamProtocolException {
        var harness = session(1, SessionHarness.NATIVE_CAPS);
        harness.tick();
        var first = geometryAndPoses(harness);
        assertEquals(2, first.size());
        assertPair(first, 0, 1, 0);
        int rootKey = ((Portal) first.getFirst()).portalKey();
        scene.animate = true;
        harness.tick();
        harness.tick();
        assertTrue(geometryAndPoses(harness).isEmpty());
        harness.ack();
        var received = geometryAndPoses(harness);
        assertEquals(2, received.size());
        assertPair(received, 0, 1, rootKey);
        assertEquals(3, ((PortalAffine) received.getLast()).sampleRevision());
        child.frontSide = !child.frontSide;
        child.geometryRevision++;
        harness.tick();
        assertTrue(geometryAndPoses(harness).isEmpty(), "no pose may reach the previous geometry");
        harness.ack();
        assertPair(geometryAndPoses(harness), 0, 2, 0);
        harness.ack();
        assertPair(geometryAndPoses(harness), 0, 2, rootKey);
    }

    @Test
    void turningOnlyTheExitStreamsNewTerrainWithoutMovingTheEyeOrRestartingTheStream() throws ViewStreamProtocolException {
        var harness = session(0, SessionHarness.NATIVE_CAPS);
        harness.access.nested.clear();
        harness.c2sSpacingNanos = 0;
        harness.client.autoAck = true;
        var geometry = root.geometry(new SessionPalette()).withDepth(96);
        harness.access.meshDistance = geometry.depthBlocks();
        var center = PortalPose.of(geometry).center();
        var source = new PortalPose(new Vec3d(-120, 70, 1000), Quaternion.IDENTITY, 3, 3);
        harness.access.eye = source.center().subtract(Vec3d.UNIT_Z.multiply(14));
        Vec3d offset = new Vec3d(48, 80, -32);
        scene.grid = OpticTransform.translation(offset.x(), offset.y(), offset.z());
        Set<MeshPlan.Coordinate> received = new HashSet<>();
        int cursor = 0;
        int revision = 0;
        for (int degrees : new int[]{-43, 43}) {
            var exit = new PortalPose(center.subtract(offset), Quaternion.axisAngleDegrees(Vec3d.UNIT_Y, degrees), 3, 3);
            var pose = new PortalAffine(1, ++revision, source.affine(), source.toward(exit, 1), geometry.shape());
            scene.next = pose;
            var expected = MeshFrustum.visible(geometry, MeshPlan.bounds(geometry), harness.access.eye, pose, scene.grid)
                .stream().map(MeshPlan.Section::coordinate).toList();
            assertFalse(received.containsAll(expected));
            for (int tick = 0; tick < 120 && !received.containsAll(expected); tick++) {
                harness.tick();
                while (cursor < harness.client.received.size()) {
                    if (harness.client.received.get(cursor++) instanceof ViewStreamMessage.MeshSection section) {
                        received.add(new MeshPlan.Coordinate(section.sectionX(), section.sectionY(), section.sectionZ()));
                        var ack = new ViewStreamMessage.MeshAck(section.portalKey(), section.generation(), section.sectionX(),
                            section.sectionY(), section.sectionZ(), section.revision());
                        assertEquals(ViewStreamInbound.HANDLED, harness.c2s(ViewStreamFixtures.CODEC.encodeC2S(ack)));
                    }
                }
            }
            assertTrue(received.containsAll(expected));
            assertEquals(1, harness.sent(ViewStreamMessageType.MESH_BEGIN));
            assertTrue(harness.warnings.isEmpty(), harness.warnings.toString());
        }
    }

    @Test
    void unnegotiatedViewsNeverRequestAnAffineSample() throws ViewStreamProtocolException {
        var harness = session(0, SessionHarness.NATIVE_CAPS & ~ViewStreamCapability.AFFINE_PORTALS.mask());
        harness.tick();
        assertEquals(2, harness.client.portals.size());
        assertEquals(0, scene.requests);
        assertEquals(0, harness.sent(ViewStreamMessageType.PORTAL_AFFINE));
    }

    private static List<ViewStreamMessage> geometryAndPoses(SessionHarness harness) {
        var messages = harness.client.received.stream().filter(m -> m instanceof Portal || m instanceof PortalAffine).toList();
        harness.client.received.clear();
        return messages;
    }

    private static void assertPair(List<ViewStreamMessage> messages, int index, int revision, int parent) {
        var geometry = assertInstanceOf(Portal.class, messages.get(index));
        var pose = assertInstanceOf(PortalAffine.class, messages.get(index + 1));
        assertEquals(parent, geometry.geometry().parentPortalKey());
        assertEquals(revision, geometry.geometryRevision());
        assertEquals(geometry.portalKey(), pose.portalKey());
        assertEquals(parent == 0 ? 0 : 8, pose.apertureToSource().translation().x());
    }

    private final class Scene implements ViewStreamScene<String> {
        boolean animate;
        boolean animateRoot;
        int requests;
        OpticTransform grid;
        PortalAffine next;

        @Override
        public ViewStreamMessage.Environment environment(String observer, UUID endpoint, int key, long tick, boolean full) {
            return grid != null && full ? new ViewStreamMessage.Environment(key, ViewStreamFixtures.environment().withTransform(grid)) : null;
        }

        @Override
        public PortalAffine affine(String observer, UUID endpoint, int key, long tick, boolean full) {
            requests++;
            if (grid != null) {
                PortalAffine update = next;
                next = null;
                return update;
            }
            boolean nested = branch.equals(endpoint);
            assertTrue(nested || root.id.equals(endpoint));
            if (!full && !(nested ? animate : animateRoot)) {
                return null;
            }
            return new PortalAffine(key, tick, Affine.translation(nested ? 8 : 0, animate || animateRoot ? tick : 0, 0),
                Affine.IDENTITY, ShapeDescriptor.FULL);
        }

        @Override
        public ViewStreamMessage.Extension effects(String observer, UUID endpoint, int key, long tick, boolean full) {
            return null;
        }

        @Override
        public ViewStreamMessage.Atmosphere atmosphere(String observer, UUID endpoint, int key, long tick, boolean full) {
            return null;
        }
    }
}
