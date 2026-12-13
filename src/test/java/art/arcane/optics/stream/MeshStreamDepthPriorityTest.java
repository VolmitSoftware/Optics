package art.arcane.optics.stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import art.arcane.optics.aperture.ApertureCoating;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.render.ViewStyle;

final class MeshStreamDepthPriorityTest {
    private static final int TICKS = 40;

    @Test
    void nestedViewsFillingTheCaptureCapacityDoNotStarveTheRootView() {
        int[] delivered = capture(16);
        int nested = 0;
        int busiestNested = 0;
        for (int index = 1; index < delivered.length; index++) {
            nested += delivered[index];
            busiestNested = Math.max(busiestNested, delivered[index]);
        }
        assertTrue(delivered[0] >= nested / 2, "the root view must take at least a third of the captures: " + delivered[0] + " root, "
            + nested + " nested");
        assertTrue(busiestNested > 0 && delivered[0] > busiestNested, "the root view must capture more than any view seen through it: "
            + delivered[0] + " root, " + busiestNested + " busiest nested");
    }

    /** Sections delivered to the root (index 0) and to each nested view in {@link #TICKS} ticks, while captures take several ticks. */
    private static int[] capture(int nestedViews) {
        FakeEndpoints access = new FakeEndpoints(new ArrayList<String>());
        access.meshQueued = true;
        access.captureTicks = 6;
        SessionPortal rootPortal = access.add(new SessionPortal("root", 0));
        ViewStreamSlot<String> root = slot(new ViewStreamSlot<String>(rootPortal.id, 1, false), rootPortal);
        List<ViewStreamSlot<String>> nested = new ArrayList<ViewStreamSlot<String>>();
        for (int index = 0; index < nestedViews; index++) {
            SessionPortal childPortal = new SessionPortal("nested-" + index, (index + 1) * 32);
            nested.add(slot(new ViewStreamSlot<String>(rootPortal.id, index + 2, false, childPortal.id, 1), childPortal));
        }
        MeshStream<String> stream = new MeshStream<String>();
        Vec3d eye = new Vec3d(11, 67, 15);
        int[] delivered = new int[nestedViews + 1];
        for (int tick = 1; tick <= TICKS; tick++) {
            access.tick = tick;
            stream.beginTick();
            // a session refreshes a view's nested views before the view itself
            for (ViewStreamSlot<String> child : nested) {
                stream.refresh(child, access, "observer", tick, tick * SessionHarness.TICK_NANOS, true, eye);
            }
            stream.refresh(root, access, "observer", tick, tick * SessionHarness.TICK_NANOS, true, eye);
            while (stream.pollControl(key -> true) != null) {
            }
            MeshStream.Ready<String> section;
            while ((section = stream.poll(tick * SessionHarness.TICK_NANOS)) != null) {
                delivered[section.slot().key - 1]++;
                stream.acknowledge(new ViewStreamMessage.MeshAck(section.slot().key, section.generation(), section.coordinate().x(),
                    section.coordinate().y(), section.coordinate().z(), section.revision()));
            }
        }
        return delivered;
    }

    private static ViewStreamSlot<String> slot(ViewStreamSlot<String> slot, SessionPortal portal) {
        slot.geometrySnapshot = new ViewStreamSlot.GeometrySnapshot(portal.geometry(new SessionPalette()).withDepth(512), ApertureCoating.NONE,
            ViewStyle.NONE, ViewStreamEndpoints.GeometryMetadata.NONE);
        slot.sentSnapshot = slot.geometrySnapshot;
        slot.announced = true;
        slot.laneAttached = true;
        return slot;
    }
}
