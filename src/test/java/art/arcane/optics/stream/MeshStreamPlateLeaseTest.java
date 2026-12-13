package art.arcane.optics.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import art.arcane.optics.aperture.ApertureCoating;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.plate.ViewPlateCache;
import art.arcane.optics.render.ViewStyle;

/**
 * Stationary streamed views over a shared plate cache: once the views hold their sections, nothing is rebuilt or sent
 * again however long they stay, whatever the plates add up to, and a view that goes away lets its plates go.
 */
final class MeshStreamPlateLeaseTest {
    private static final long TICK_NANOS = SessionHarness.TICK_NANOS;
    private static final int SETTLE_TICKS = 4_000;
    private static final int STEADY_TICKS = 20 * 60 * 10;

    @Test
    void stationaryViewsBuildAndSendNothingOnceSettledAndHoldEverySectionTheyStreamed() {
        for (int views : new int[] {1, 4, 16}) {
            Scene scene = new Scene(views);
            int settled = scene.run(SETTLE_TICKS);
            assertTrue(settled > 0, views + " views stream sections");
            assertEquals(0, scene.run(200), views + " views settled");
            long builds = scene.cache.buildsCompleted();
            int plates = scene.cache.size();

            int sent = scene.run(STEADY_TICKS);

            assertEquals(0, sent, views + " stationary views send nothing over ten minutes");
            assertEquals(builds, scene.cache.buildsCompleted(), views + " stationary views rebuild no plate over ten minutes");
            assertEquals(plates, scene.cache.size(), views + " views keep every plate they hold");
            assertEquals(scene.access.openLeases, scene.cache.size(), "one lease per held section plate");
        }
    }

    @Test
    void aViewThatGoesAwayReleasesItsSectionsAndTheCacheFreesThem() {
        Scene scene = new Scene(2);
        scene.run(SETTLE_TICKS);
        int both = scene.cache.size();
        int leases = scene.access.openLeases;

        scene.stream.remove(scene.slots.get(0).key);
        scene.slots.remove(0);
        scene.run(20 * 10);

        assertTrue(scene.access.openLeases < leases, "the removed view closed its leases");
        assertEquals(scene.access.openLeases, scene.cache.size(), "only the remaining view's plates stay");
        assertTrue(scene.cache.size() < both);

        scene.stream.clear();
        scene.slots.clear();
        scene.run(20 * 10);
        assertEquals(0, scene.access.openLeases, "clearing the stream closes every lease");
        assertEquals(0, scene.cache.size());
    }

    private static final class Scene {
        final AtomicLong clock = new AtomicLong(1_000_000_000_000L);
        final List<ViewPlateCache<String, String>> holder = new ArrayList<>();
        final ViewPlateCache<String, String> cache;
        final FakeEndpoints access = new FakeEndpoints(new ArrayList<String>());
        final MeshStream<String> stream = new MeshStream<String>();
        final List<ViewStreamSlot<String>> slots = new ArrayList<>();
        final Vec3d eye = new Vec3d(11, 67, 15);
        long tick;

        Scene(int views) {
            cache = new ViewPlateCache<String, String>(null, job -> holder.getFirst().publish(job, job.result()), clock::get);
            holder.add(cache);
            access.plateCache = cache;
            for (int key = 1; key <= views; key++) {
                SessionPortal portal = access.add(new SessionPortal("lease-" + key, key * 32));
                ViewStreamSlot<String> slot = new ViewStreamSlot<String>(portal.id, key, false);
                slot.geometrySnapshot = new ViewStreamSlot.GeometrySnapshot(portal.geometry(new SessionPalette()).withDepth(96), ApertureCoating.NONE,
                    ViewStyle.NONE, ViewStreamEndpoints.GeometryMetadata.NONE);
                slot.sentSnapshot = slot.geometrySnapshot;
                slot.announced = true;
                slot.laneAttached = true;
                slots.add(slot);
            }
        }

        /** Runs the ticks and returns how many sections the stream sent in them. */
        int run(int ticks) {
            int sent = 0;
            for (int step = 0; step < ticks; step++) {
                tick++;
                clock.addAndGet(TICK_NANOS);
                stream.beginTick();
                for (ViewStreamSlot<String> slot : slots) {
                    stream.refresh(slot, access, "observer", tick, clock.get(), false, eye);
                }
                while (stream.pollControl(key -> true) != null) {
                }
                MeshStream.Ready<String> section;
                while ((section = stream.poll(clock.get())) != null) {
                    sent++;
                    stream.acknowledge(new ViewStreamMessage.MeshAck(section.slot().key, section.generation(), section.coordinate().x(),
                        section.coordinate().y(), section.coordinate().z(), section.revision()));
                }
                cache.sweep();
            }
            return sent;
        }
    }
}
