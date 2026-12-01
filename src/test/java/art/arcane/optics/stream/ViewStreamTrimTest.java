package art.arcane.optics.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

import art.arcane.optics.client.MeshPlan;
import art.arcane.optics.math.BlockBox;

final class ViewStreamTrimTest {
    private static final BrickLightSource OPEN_SKY = (sectionX, sectionY, sectionZ, block, sky) -> {
        Arrays.fill(block, (byte) 0);
        Arrays.fill(sky, (byte) 0xFF);
        return true;
    };
    private static final BrickLightSource GRADIENT = (sectionX, sectionY, sectionZ, block, sky) -> {
        for (int cell = 0; cell < ViewStreamLimits.BRICK_CELLS; cell++) {
            BrickLightSource.setNibble(sky, cell, ViewStreamLimits.brickCellY(cell));
            BrickLightSource.setNibble(block, cell, (cell * 7) & 15);
        }
        return true;
    };

    @Test
    void emptySectionsArriveInBatchesWithoutAcknowledgements() throws ViewStreamProtocolException {
        SessionHarness harness = meshHarness(SessionHarness.NATIVE_CAPS);
        for (int tick = 0; tick < 8; tick++) {
            harness.tick();
        }
        int empty = 0;
        for (ViewStreamMessage message : harness.client.received) {
            if (message instanceof ViewStreamMessage.MeshEmpty batch) {
                for (ViewStreamMessage.EmptySection section : batch.sections()) {
                    assertEquals(0, section.blockLight());
                    assertEquals(15, section.skyLight());
                    empty++;
                }
            }
        }
        assertEquals(0, harness.sent(ViewStreamMessageType.MESH_SECTION));
        assertTrue(empty > MeshStream.MAX_IN_FLIGHT, "empty sections must not wait for acknowledgements, got " + empty);
        assertEquals(ViewStreamSessionState.CLIENT_VIEW, harness.session.state());
        assertTrue(harness.warnings.isEmpty(), harness.warnings.toString());
    }

    @Test
    void peersWithoutTheEmptyCapabilityStillReceiveFullSections() throws ViewStreamProtocolException {
        SessionHarness harness = meshHarness(SessionHarness.NATIVE_CAPS & ~ViewStreamCapability.MESH_EMPTY.mask());
        for (int tick = 0; tick < 8; tick++) {
            harness.tick();
        }
        assertEquals(0, harness.sent(ViewStreamMessageType.MESH_EMPTY));
        assertEquals(MeshStream.MAX_IN_FLIGHT, harness.sent(ViewStreamMessageType.MESH_SECTION));
        assertTrue(harness.warnings.isEmpty(), harness.warnings.toString());
    }

    @Test
    void unevenlyLitAirStillTravelsAsFullSections() throws ViewStreamProtocolException {
        SessionHarness harness = meshHarness(SessionHarness.NATIVE_CAPS);
        harness.access.light = (sectionX, sectionY, sectionZ, block, sky) -> {
            Arrays.fill(sky, (byte) 0xFF);
            BrickLightSource.setNibble(block, 100, 9);
            return true;
        };
        for (int tick = 0; tick < 8; tick++) {
            harness.tick();
        }
        assertEquals(0, harness.sent(ViewStreamMessageType.MESH_EMPTY));
        assertEquals(MeshStream.MAX_IN_FLIGHT, harness.sent(ViewStreamMessageType.MESH_SECTION));
    }

    @Test
    void extentClampsTheAnnouncedBoundsAndEveryPlannedSection() throws ViewStreamProtocolException {
        SessionHarness harness = meshHarness(SessionHarness.NATIVE_CAPS);
        harness.access.extent = new MeshPlan.Extent(1, 0, 64);
        for (int tick = 0; tick < 8; tick++) {
            harness.tick();
        }
        ViewStreamMessage.MeshBegin begin = (ViewStreamMessage.MeshBegin) harness.last(ViewStreamMessageType.MESH_BEGIN);
        BlockBox bounds = begin.bounds();
        assertEquals(0, bounds.minY());
        assertEquals(64, bounds.sizeY());
        assertEquals(MeshPlan.capacity(bounds), begin.maxResidentSections());
        int sections = 0;
        for (ViewStreamMessage message : harness.client.received) {
            if (message instanceof ViewStreamMessage.MeshEmpty batch) {
                for (ViewStreamMessage.EmptySection section : batch.sections()) {
                    assertTrue(section.y() >= 0 && section.y() < 4, section.toString());
                    sections++;
                }
            }
        }
        assertTrue(sections > 0);
        for (BlockBox requested : harness.access.meshRequests) {
            assertTrue(requested.minY() >= 0 && requested.minY() < 64, requested.toString());
        }
    }

    @Test
    void unknownExtentKeepsTheGenerationAndAChangedExtentReplacesIt() throws ViewStreamProtocolException {
        SessionHarness harness = meshHarness(SessionHarness.NATIVE_CAPS);
        harness.access.extent = new MeshPlan.Extent(1, -64, 320);
        harness.tick();
        harness.tick();
        int begins = harness.sent(ViewStreamMessageType.MESH_BEGIN);
        harness.access.extent = MeshPlan.Extent.NONE;
        harness.tick();
        harness.tick();
        assertEquals(begins, harness.sent(ViewStreamMessageType.MESH_BEGIN));
        harness.access.extent = new MeshPlan.Extent(1, 0, 256);
        harness.tick();
        assertEquals(begins + 1, harness.sent(ViewStreamMessageType.MESH_BEGIN));
        ViewStreamMessage.MeshBegin begin = (ViewStreamMessage.MeshBegin) harness.last(ViewStreamMessageType.MESH_BEGIN);
        assertEquals(0, begin.bounds().minY());
    }

    @Test
    void compressedLinksNeverNegotiateStreamDeflate() throws ViewStreamProtocolException {
        SessionHarness harness = new SessionHarness(SessionHarness.options(false, 0));
        harness.linkUncompressed = false;
        harness.access.meshDistance = 64;
        harness.access.light = GRADIENT;
        harness.access.add(new SessionPortal("compressed", 0));
        harness.handshake(SessionHarness.NATIVE_CAPS | ViewStreamCapability.LINK_UNCOMPRESSED.mask());
        assertFalse(ViewStreamCapability.LINK_UNCOMPRESSED.in(harness.client.offer.serverCaps()));
        assertFalse(ViewStreamCapability.LINK_UNCOMPRESSED.in(harness.session.caps()));
        for (int tick = 0; tick < 4; tick++) {
            harness.tick();
        }
        assertTrue(harness.sent(ViewStreamMessageType.MESH_SECTION) > 0);
        assertEquals(0, harness.deflatedFrames);
    }

    @Test
    void uncompressedLinksDeflateOnlyWhenBothSidesAgree() throws ViewStreamProtocolException {
        SessionHarness agreed = new SessionHarness(SessionHarness.options(false, 0));
        agreed.access.meshDistance = 64;
        agreed.access.light = GRADIENT;
        agreed.access.add(new SessionPortal("uncompressed", 0));
        agreed.handshake(SessionHarness.NATIVE_CAPS | ViewStreamCapability.LINK_UNCOMPRESSED.mask());
        assertTrue(ViewStreamCapability.LINK_UNCOMPRESSED.in(agreed.session.caps()));
        for (int tick = 0; tick < 4; tick++) {
            agreed.tick();
        }
        assertTrue(agreed.deflatedFrames > 0);
        SessionHarness declined = new SessionHarness(SessionHarness.options(false, 0));
        declined.access.meshDistance = 64;
        declined.access.light = GRADIENT;
        declined.access.add(new SessionPortal("client-compressed", 0));
        declined.handshake(SessionHarness.NATIVE_CAPS);
        assertTrue(ViewStreamCapability.LINK_UNCOMPRESSED.in(declined.client.offer.serverCaps()));
        assertFalse(ViewStreamCapability.LINK_UNCOMPRESSED.in(declined.session.caps()));
        for (int tick = 0; tick < 4; tick++) {
            declined.tick();
        }
        assertEquals(0, declined.deflatedFrames);
    }

    private static SessionHarness meshHarness(long clientCaps) throws ViewStreamProtocolException {
        SessionHarness harness = new SessionHarness(SessionHarness.options(false, 0));
        harness.access.meshDistance = 512;
        harness.access.light = OPEN_SKY;
        harness.access.add(new SessionPortal("trim", 0));
        harness.handshake(clientCaps);
        return harness;
    }
}
