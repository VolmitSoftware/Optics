package art.arcane.optics.stream;

import art.arcane.optics.aperture.ApertureCoating;
import art.arcane.optics.render.ViewStyle;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.client.MeshPlan;
import art.arcane.optics.math.BlockBox;
import art.arcane.optics.math.Face;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.shape.ShapeDescriptor;
import org.junit.jupiter.api.Test;

final class ContentReachTest {
    private static final Vec3d EYE = new Vec3d(11, 67, 15);

    @Test
    void reachIsTheDeepestPlanTheContentHolds() {
        for (Face direction : Face.values()) {
            for (boolean front : new boolean[] {false, true}) {
                ApertureDescriptor geometry = geometry(direction, front, 160);
                String context = direction + " front=" + front;
                BlockBox full = MeshPlan.bounds(geometry);
                assertEquals(160, MeshPlan.reach(geometry, null), context);
                assertEquals(160, MeshPlan.reach(geometry, full), context);
                assertEquals(160, MeshPlan.reach(geometry, BlockBox.spanning(full.minX() - 40, full.minY() - 40, full.minZ() - 40,
                    full.maxX() + 40, full.maxY() + 40, full.maxZ() + 40)), context);
                for (int depth : new int[] {0, 1, 17, 64, 159}) {
                    assertEquals(depth, MeshPlan.reach(geometry, MeshPlan.bounds(geometry.withDepth(depth))), context + " depth=" + depth);
                }
            }
        }
    }

    @Test
    void theShortestSideOfTheContentLimitsTheReach() {
        ApertureDescriptor geometry = geometry(Face.S, false, 160);
        BlockBox full = MeshPlan.bounds(geometry);
        assertEquals(130, MeshPlan.reach(geometry, BlockBox.spanning(full.minX() + 30, full.minY(), full.minZ(),
            full.maxX(), full.maxY(), full.maxZ())));
        assertEquals(100, MeshPlan.reach(geometry, BlockBox.spanning(full.minX(), full.minY(), full.minZ(),
            full.maxX(), full.maxY() - 60, full.maxZ())));
    }

    @Test
    void contentThatMissesTheApertureOrItsFarSideReachesNothing() {
        ApertureDescriptor geometry = geometry(Face.S, false, 160);
        BlockBox full = MeshPlan.bounds(geometry);
        assertEquals(0, MeshPlan.reach(geometry, BlockBox.EMPTY));
        assertEquals(0, MeshPlan.reach(geometry, MeshPlan.bounds(geometry(Face.S, true, 160))));
        assertEquals(0, MeshPlan.reach(geometry, BlockBox.spanning(full.minX(), full.minY(), full.minZ() + 1,
            full.maxX(), full.maxY(), full.maxZ() + 1)));
        assertEquals(159, MeshPlan.reach(geometry, BlockBox.spanning(full.minX(), full.minY(), full.minZ() - 1,
            full.maxX(), full.maxY(), full.maxZ() - 1)));
    }

    @Test
    void sectionsPastTheReachAreNeitherPlannedNorCaptured() {
        FakeEndpoints access = new FakeEndpoints(new ArrayList<String>());
        ViewStreamSlot<String> slot = slot(access.add(new SessionPortal("reach", 0)), 256);
        BlockBox reached = MeshPlan.bounds(slot.geometry().withDepth(48));
        access.contentBounds = reached;
        MeshStream<String> stream = new MeshStream<String>();
        List<ViewStreamMessage> controls = drive(stream, slot, access, 1, 40);
        ViewStreamMessage.MeshBegin begin = assertInstanceOf(ViewStreamMessage.MeshBegin.class, controls.getFirst());
        assertEquals(MeshPlan.bounds(slot.geometry()), begin.bounds());
        assertEquals(List.of(begin, new ViewStreamMessage.ContentReach(slot.key, begin.generation(), 48)), controls);
        assertFalse(access.meshRequests.isEmpty());
        for (BlockBox clip : access.meshRequests) {
            assertTrue(intersects(clip, reached), clip.toString());
        }
        access.contentBounds = null;
        access.meshRequests.clear();
        assertEquals(List.of(new ViewStreamMessage.ContentReach(slot.key, begin.generation(), 256)), drive(stream, slot, access, 41, 120));
        assertTrue(access.meshRequests.stream().anyMatch(clip -> !intersects(clip, reached)));
    }

    @Test
    void reachAndVerticalExtentBothLimitThePlan() {
        FakeEndpoints access = new FakeEndpoints(new ArrayList<String>());
        ViewStreamSlot<String> slot = slot(access.add(new SessionPortal("both", 0)), 256);
        BlockBox full = MeshPlan.bounds(slot.geometry());
        BlockBox cut = MeshPlan.bounds(slot.geometry().withDepth(48));
        access.extent = new MeshPlan.Extent(1, full.minY(), cut.maxY() - 40);
        access.contentBounds = cut;
        List<ViewStreamMessage> controls = drive(new MeshStream<String>(), slot, access, 1, 40);
        ViewStreamMessage.MeshBegin begin = assertInstanceOf(ViewStreamMessage.MeshBegin.class, controls.getFirst());
        assertEquals(access.extent.clamp(full), begin.bounds());
        assertEquals(MeshPlan.capacity(begin.bounds()), begin.maxResidentSections());
        assertEquals(List.of(begin, new ViewStreamMessage.ContentReach(slot.key, begin.generation(), 48)), controls);
        BlockBox planned = MeshPlan.reached(slot.geometry(), begin.bounds(), 48);
        assertEquals(BlockBox.spanning(cut.minX(), cut.minY(), cut.minZ(), cut.maxX(), cut.maxY() - 41, cut.maxZ()), planned);
        assertFalse(access.meshRequests.isEmpty());
        for (BlockBox clip : access.meshRequests) {
            assertTrue(intersects(clip, planned), clip.toString());
        }
    }

    @Test
    void aReachOutsideTheVerticalExtentPlansNothing() {
        FakeEndpoints access = new FakeEndpoints(new ArrayList<String>());
        ViewStreamSlot<String> slot = slot(access.add(new SessionPortal("apart", 0)), 256);
        BlockBox full = MeshPlan.bounds(slot.geometry());
        BlockBox cut = MeshPlan.bounds(slot.geometry().withDepth(48));
        access.extent = new MeshPlan.Extent(1, cut.maxY() + 20, full.maxY() + 1);
        access.contentBounds = cut;
        List<ViewStreamMessage> controls = drive(new MeshStream<String>(), slot, access, 1, 40);
        ViewStreamMessage.MeshBegin begin = assertInstanceOf(ViewStreamMessage.MeshBegin.class, controls.getFirst());
        assertEquals(access.extent.clamp(full), begin.bounds());
        assertTrue(MeshPlan.reached(slot.geometry(), begin.bounds(), 48).isEmpty());
        assertEquals(List.of(begin, new ViewStreamMessage.ContentReach(slot.key, begin.generation(), 48)), controls);
        assertTrue(access.meshRequests.isEmpty(), access.meshRequests.toString());
    }

    @Test
    void fullyServedPlansAnnounceNoReach() {
        FakeEndpoints access = new FakeEndpoints(new ArrayList<String>());
        ViewStreamSlot<String> slot = slot(access.add(new SessionPortal("full", 0)), 256);
        MeshStream<String> stream = new MeshStream<String>();
        List<ViewStreamMessage> controls = drive(stream, slot, access, 1, 20);
        assertEquals(1, controls.size());
        assertInstanceOf(ViewStreamMessage.MeshBegin.class, controls.getFirst());
    }

    @Test
    void onlySessionsThatNegotiatedTheReachReceiveIt() throws ViewStreamProtocolException {
        for (boolean negotiated : new boolean[] {true, false}) {
            SessionHarness harness = new SessionHarness(SessionHarness.options(false, 0));
            harness.access.meshDistance = 512;
            SessionPortal portal = harness.access.add(new SessionPortal("mesh", 0));
            harness.handshake(negotiated ? SessionHarness.NATIVE_CAPS : SessionHarness.NATIVE_CAPS & ~ViewStreamCapability.CONTENT_REACH.mask());
            harness.access.contentBounds = MeshPlan.bounds(portal.geometry(new SessionPalette()).withDepth(64));
            for (int tick = 0; tick < 4; tick++) {
                harness.tick();
            }
            assertTrue(harness.sent(ViewStreamMessageType.MESH_SECTION) > 0);
            assertEquals(negotiated ? 1 : 0, harness.sent(ViewStreamMessageType.CONTENT_REACH));
            if (negotiated) {
                ViewStreamMessage.MeshBegin begin = (ViewStreamMessage.MeshBegin) harness.last(ViewStreamMessageType.MESH_BEGIN);
                assertEquals(new ViewStreamMessage.ContentReach(begin.portalKey(), begin.generation(), 64),
                    harness.last(ViewStreamMessageType.CONTENT_REACH));
            }
            assertTrue(harness.warnings.isEmpty(), harness.warnings.toString());
        }
    }

    @Test
    void malformedReachIsAProtocolError() throws ViewStreamProtocolException {
        byte[] valid = ViewStreamFixtures.CODEC.encodeS2C(new ViewStreamMessage.ContentReach(7, 3, 96), 1, 0);
        assertEquals(new ViewStreamMessage.ContentReach(7, 3, 96), ViewStreamFixtures.CODEC.decodeS2C(valid, ViewStreamCapability.ALL).message());
        byte[] zeroGeneration = valid.clone();
        zeroGeneration[ViewStreamLimits.S2C_HEADER_BYTES + 1] = 0;
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(zeroGeneration, ViewStreamCapability.ALL));
        assertThrows(IllegalArgumentException.class, () -> new ViewStreamMessage.ContentReach(7, 3, -1));
    }

    private static ApertureDescriptor geometry(Face direction, boolean front, int depth) {
        return new ApertureDescriptor(-17, 63, -33, direction.ordinal(), front, 0, false, 9, 5, new long[] {(1L << 45) - 1},
            ShapeDescriptor.FULL, 0, 0.75F, 1, depth, 0, 0, 0, 0, 0, 0, 0, 0.0D, 0, 1, List.of());
    }

    private static ViewStreamSlot<String> slot(SessionPortal portal, int depth) {
        ViewStreamSlot<String> slot = new ViewStreamSlot<String>(portal.id, 1, false);
        slot.geometrySnapshot = new ViewStreamSlot.GeometrySnapshot(portal.geometry(new SessionPalette()).withDepth(depth), ApertureCoating.NONE, ViewStyle.NONE,
            ViewStreamEndpoints.GeometryMetadata.NONE);
        slot.sentSnapshot = slot.geometrySnapshot;
        slot.announced = true;
        slot.laneAttached = true;
        return slot;
    }

    private static List<ViewStreamMessage> drive(MeshStream<String> stream, ViewStreamSlot<String> slot, FakeEndpoints access,
                                                 int firstTick, int lastTick) {
        List<ViewStreamMessage> controls = new ArrayList<ViewStreamMessage>();
        for (int tick = firstTick; tick <= lastTick; tick++) {
            long now = tick * SessionHarness.TICK_NANOS;
            stream.beginTick();
            stream.refresh(slot, access, "observer", tick, now, false, EYE);
            ViewStreamMessage control;
            while ((control = stream.pollControl(key -> true)) != null) {
                controls.add(control);
            }
            MeshStream.Ready<String> section;
            while ((section = stream.poll(now)) != null) {
                stream.acknowledge(new ViewStreamMessage.MeshAck(section.slot().key, section.generation(), section.coordinate().x(),
                    section.coordinate().y(), section.coordinate().z(), section.revision()));
            }
        }
        return controls;
    }

    private static boolean intersects(BlockBox a, BlockBox b) {
        return a.minX() <= b.maxX() && b.minX() <= a.maxX() && a.minY() <= b.maxY() && b.minY() <= a.maxY()
            && a.minZ() <= b.maxZ() && b.minZ() <= a.maxZ();
    }
}
