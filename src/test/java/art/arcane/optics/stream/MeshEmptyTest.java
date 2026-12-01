package art.arcane.optics.stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import art.arcane.optics.internal.stream.FrameSplitter;

final class MeshEmptyTest {
    @Test
    void emptySectionsRoundTripAtAFewBytesEach() throws ViewStreamProtocolException {
        List<ViewStreamMessage.EmptySection> sections = new ArrayList<>();
        int fullBytes = 0;
        for (int index = 0; index < 64; index++) {
            ViewStreamMessage.EmptySection section = new ViewStreamMessage.EmptySection(-1200 + index % 4, -4 + index / 16,
                800 + index / 4 % 4, 1000 + index, 0, 15);
            sections.add(section);
            ViewStreamMessage.MeshSection expanded = section.section(7, 12);
            fullBytes += ViewStreamFixtures.CODEC.encodeS2C(expanded, 0, 0).length
                + ViewStreamFixtures.CODEC.encodeC2S(new ViewStreamMessage.MeshAck(7, 12, section.x(), section.y(), section.z(),
                section.revision())).length;
        }
        ViewStreamMessage.MeshEmpty message = new ViewStreamMessage.MeshEmpty(7, 12, sections);
        byte[] frame = ViewStreamFixtures.CODEC.encodeS2C(message, 3, 0);
        assertEquals(message, ViewStreamFixtures.CODEC.decodeS2C(frame, ViewStreamCapability.ALL).message());
        assertTrue(frame.length <= 24 + sections.size() * 7, "empty sections cost " + frame.length + " bytes");
        assertTrue(frame.length * 8 < fullBytes, "batched " + frame.length + " bytes against " + fullBytes);
    }

    @Test
    void malformedEmptySectionsAreProtocolErrors() throws ViewStreamProtocolException {
        ViewStreamMessage.MeshEmpty message = new ViewStreamMessage.MeshEmpty(7, 12,
            List.of(new ViewStreamMessage.EmptySection(4, 5, 6, 9, 1, 2)));
        byte[] frame = ViewStreamFixtures.CODEC.encodeS2C(message, 0, 0);
        byte[] zeroRevision = frame.clone();
        zeroRevision[zeroRevision.length - 2] = 0;
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(zeroRevision, ViewStreamCapability.ALL));
        byte[] noSections = frame.clone();
        noSections[noSections.length - 6] = 0;
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(
            Arrays.copyOf(noSections, noSections.length - 5), ViewStreamCapability.ALL));
        byte[] tooMany = frame.clone();
        tooMany[tooMany.length - 6] = (byte) 0x7F;
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(tooMany, ViewStreamCapability.ALL));
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(
            Arrays.copyOf(frame, frame.length - 1), ViewStreamCapability.ALL));
        byte[] overflow = ViewStreamFixtures.CODEC.encodeS2C(new ViewStreamMessage.MeshEmpty(7, 12,
            List.of(new ViewStreamMessage.EmptySection(Integer.MAX_VALUE, 0, 0, 1, 0, 0))), 0, 0);
        overflow[overflow.length - 5] = 1;
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(overflow, ViewStreamCapability.ALL));
        assertThrows(IllegalArgumentException.class, () -> new ViewStreamMessage.MeshEmpty(7, 12, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new ViewStreamMessage.EmptySection(0, 0, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new ViewStreamMessage.EmptySection(0, 0, 0, 1, 16, 0));
    }

    @Test
    void onlyEmptyUniformlyLitBricksDescribeAsEmptySections() {
        ViewStreamMessage.EmptySection section = new ViewStreamMessage.EmptySection(3, -2, 9, 4, 6, 13);
        ViewStreamMessage.MeshSection expanded = section.section(5, 2);
        assertEquals(section, ViewStreamMessage.EmptySection.from(3, -2, 9, 4, expanded.brick()));
        assertEquals(new ViewStreamMessage.MeshSection(5, 2, 3, -2, 9, 4, ViewStreamLimits.PALETTE_AIR, expanded.brick(), SectionBiomes.NONE),
            expanded);
        assertNull(ViewStreamMessage.EmptySection.from(0, 0, 0, 1, Brick.empty(0)));
        assertNull(ViewStreamMessage.EmptySection.from(0, 0, 0, 1, ViewStreamFixtures.uniformlyLitBrick(0)));
        byte[] block = expanded.brick().blockLight().clone();
        BrickLightSource.setNibble(block, 77, 1);
        assertNull(ViewStreamMessage.EmptySection.from(0, 0, 0, 1, Brick.empty(0).withLight(block, expanded.brick().skyLight())));
        byte[] split = new byte[ViewStreamLimits.LIGHT_NIBBLE_BYTES];
        Arrays.fill(split, (byte) 0x21);
        assertNull(ViewStreamMessage.EmptySection.from(0, 0, 0, 1, Brick.empty(0).withLight(split, split)));
        Brick withEntity = expanded.brick().withBlockEntities(new Brick.BlockEntityCell[] {new Brick.BlockEntityCell(0, new byte[] {1})});
        assertNull(ViewStreamMessage.EmptySection.from(0, 0, 0, 1, withEntity));
    }

    @Test
    void preEncodedBodiesFrameExactlyLikeTheMessage() throws ViewStreamProtocolException {
        ViewStreamMessage.MeshSection section = new ViewStreamMessage.MeshSection(7, 12, -32, 4, -10, 1, 3,
            ViewStreamFixtures.litBrick(0), ViewStreamFixtures.biomeHalo());
        byte[] body = ViewStreamFixtures.CODEC.encodeBody(section);
        for (boolean deflate : new boolean[] {false, true}) {
            assertArrayEquals(ViewStreamFixtures.CODEC.encodeS2C(section, 9, 0, deflate),
                ViewStreamFixtures.CODEC.encodeS2C(section, body, 9, 0, deflate));
            FrameSplitter splitter = new FrameSplitter(ViewStreamLimits.DEFAULT_MAX_FRAME_BYTES, deflate, ViewStreamFixtures.CODEC);
            int[] sequence = {40};
            byte[] direct = splitter.frame(section, body, () -> sequence[0]++);
            byte[] split = splitter.split(List.of(section), () -> 40, false).getFirst();
            assertArrayEquals(split, direct);
        }
        FrameSplitter small = new FrameSplitter(ViewStreamLimits.MIN_MAX_FRAME_BYTES, false, ViewStreamFixtures.CODEC);
        assertThrows(ViewStreamProtocolException.class, () -> small.frame(section, new byte[ViewStreamLimits.MIN_MAX_FRAME_BYTES], () -> 0));
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.encodeS2C(ViewStreamFixtures.hello(), body, 0, 0, false));
    }
}
