package art.arcane.optics.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import art.arcane.optics.aperture.ApertureCoating;
import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.client.MeshPlan;
import art.arcane.optics.math.BlockBox;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.render.ViewStyle;
import org.junit.jupiter.api.Test;

/** A view whose depth changes, as when the viewer changes render distance, keeps its sections instead of starting over. */
final class MeshDepthCarryTest {
    private static final Vec3d EYE = new Vec3d(11, 67, 15);
    private static final int TICKS = 600;

    @Test
    void aDepthChangeCarriesTheHeldSectionsAndStreamsOnlyTheOnesNewlyInReach() {
        FakeEndpoints access = new FakeEndpoints(new ArrayList<String>());
        SessionPortal portal = access.add(new SessionPortal("depth", 0));
        ViewStreamSlot<String> slot = slot(portal, 96);
        MeshStream<String> stream = new MeshStream<String>();

        Drive deep = drive(stream, slot, access, 1);
        ViewStreamMessage.MeshBegin first = assertInstanceOf(ViewStreamMessage.MeshBegin.class, deep.controls.getFirst());
        assertEquals(0, first.carriedFrom());
        assertFalse(deep.sent.isEmpty());

        depth(slot, portal, 48);
        Drive shallow = drive(stream, slot, access, 1 + TICKS);
        ViewStreamMessage.MeshBegin shrunk = assertInstanceOf(ViewStreamMessage.MeshBegin.class, shallow.controls.getFirst());
        assertEquals(first.generation(), shrunk.carriedFrom());
        assertEquals(MeshPlan.bounds(slot.geometry()), shrunk.bounds());
        assertTrue(shallow.sent.isEmpty(), "a shrinking depth sends nothing again: " + shallow.sent);

        depth(slot, portal, 96);
        Drive regrown = drive(stream, slot, access, 1 + 2 * TICKS);
        ViewStreamMessage.MeshBegin grown = assertInstanceOf(ViewStreamMessage.MeshBegin.class, regrown.controls.getFirst());
        assertEquals(shrunk.generation(), grown.carriedFrom());
        assertFalse(regrown.sent.isEmpty(), "sections newly in reach are streamed");
        BlockBox kept = shrunk.bounds();
        for (MeshPlan.Coordinate coordinate : regrown.sent) {
            assertFalse(inside(kept, coordinate), "a section held through the change was sent again: " + coordinate);
        }
        Set<MeshPlan.Coordinate> released = new HashSet<>(deep.sent);
        released.removeIf(coordinate -> inside(kept, coordinate));
        assertEquals(released, regrown.sent, "the sections released beyond the shallower depth come back, and only they");
    }

    @Test
    void aSurfaceChangeStillStartsAFreshGeneration() {
        FakeEndpoints access = new FakeEndpoints(new ArrayList<String>());
        SessionPortal portal = access.add(new SessionPortal("moved", 0));
        ViewStreamSlot<String> slot = slot(portal, 64);
        MeshStream<String> stream = new MeshStream<String>();
        drive(stream, slot, access, 1);
        ApertureDescriptor g = slot.geometry();
        snapshot(slot, new ApertureDescriptor(g.originX() + 1, g.originY(), g.originZ(), g.facing(), g.frontSide(), g.quarterTurns(),
            g.mirror(), g.apertureWidth(), g.apertureHeight(), g.apertureMask(), g.shape(), g.nearPlanePadding(), g.aperturePadding(),
            g.frustumCullingRatio(), 32, g.recursionDepth(), g.blackoutPolicy(), g.blackoutState(), g.maskAirPolicy(), g.lightingPolicy(),
            g.fidelityFlags(), g.kind(), g.planeOffset(), g.parentPortalKey(), g.targetIdentity(), g.nested()));
        Drive moved = drive(stream, slot, access, 1 + TICKS);
        assertEquals(0, assertInstanceOf(ViewStreamMessage.MeshBegin.class, moved.controls.getFirst()).carriedFrom());
    }

    private static void depth(ViewStreamSlot<String> slot, SessionPortal portal, int depth) {
        snapshot(slot, portal.geometry(new SessionPalette()).withDepth(depth));
    }

    private static ViewStreamSlot<String> slot(SessionPortal portal, int depth) {
        ViewStreamSlot<String> slot = new ViewStreamSlot<String>(portal.id, 1, false);
        depth(slot, portal, depth);
        slot.announced = true;
        slot.laneAttached = true;
        return slot;
    }

    private static void snapshot(ViewStreamSlot<String> slot, ApertureDescriptor geometry) {
        slot.geometrySnapshot = new ViewStreamSlot.GeometrySnapshot(geometry, ApertureCoating.NONE, ViewStyle.NONE,
            ViewStreamEndpoints.GeometryMetadata.NONE);
        slot.sentSnapshot = slot.geometrySnapshot;
    }

    private record Drive(List<ViewStreamMessage> controls, Set<MeshPlan.Coordinate> sent) {
    }

    private static Drive drive(MeshStream<String> stream, ViewStreamSlot<String> slot, FakeEndpoints access, int firstTick) {
        List<ViewStreamMessage> controls = new ArrayList<ViewStreamMessage>();
        Set<MeshPlan.Coordinate> sent = new HashSet<>();
        for (int tick = firstTick; tick < firstTick + TICKS; tick++) {
            long now = tick * SessionHarness.TICK_NANOS;
            stream.beginTick();
            stream.refresh(slot, access, "observer", tick, now, false, EYE);
            ViewStreamMessage control;
            while ((control = stream.pollControl(key -> true)) != null) {
                controls.add(control);
            }
            MeshStream.Ready<String> section;
            while ((section = stream.poll(now)) != null) {
                sent.add(section.coordinate());
                stream.acknowledge(new ViewStreamMessage.MeshAck(section.slot().key, section.generation(), section.coordinate().x(),
                    section.coordinate().y(), section.coordinate().z(), section.revision()));
            }
        }
        return new Drive(controls, sent);
    }

    private static boolean inside(BlockBox bounds, MeshPlan.Coordinate coordinate) {
        long x = (long) coordinate.x() * 16;
        long y = (long) coordinate.y() * 16;
        long z = (long) coordinate.z() * 16;
        return x + 16 > bounds.minX() && x < (long) bounds.minX() + bounds.sizeX()
            && y + 16 > bounds.minY() && y < (long) bounds.minY() + bounds.sizeY()
            && z + 16 > bounds.minZ() && z < (long) bounds.minZ() + bounds.sizeZ();
    }
}
