package art.arcane.optics.stream;

import art.arcane.optics.aperture.ApertureCoating;
import art.arcane.optics.render.ViewStyle;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.math.BlockBox;
import art.arcane.optics.shape.FitMode;
import art.arcane.optics.shape.ShapeDescriptor;
import art.arcane.optics.shape.Shapes;

final class ViewStreamCodecRoundTripTest {
    private static final int STYLE_BYTES = 18;
    private static final int COATING_TAIL = 12 + STYLE_BYTES;
    private static final int SHAPE_LENGTH_OFFSET = 29;

    @Test
    void sharedSectionPayloadMatchesIndependentEncodingAcrossViewers() throws ViewStreamProtocolException {
        var codec = ViewStreamFixtures.CODEC;
        int[] cells = new int[4096];
        for (int i = 0; i < cells.length; i++) cells[i] = i % 127 + 200;
        byte[] sky = new byte[2048];
        new java.util.Random(23).nextBytes(sky);
        Brick terrain = BrickCodec.pack(0, cells).withLight(new byte[2048], sky);
        Brick entities = terrain.withBlockEntities(new Brick.BlockEntityCell[]{new Brick.BlockEntityCell(34, new byte[]{1, 2, 3})});
        SectionBiomes biome = new SectionBiomes(List.of("minecraft:ocean", "minecraft:plains"), new byte[SectionBiomes.INDEX_BYTES]);
        for (var brick : List.of(Brick.empty(0), Brick.single(0, 5), terrain, entities)) {
            byte[] body = BrickCodec.body(brick);
            for (var biomes : List.of(SectionBiomes.NONE, biome)) {
                for (int key : new int[]{1, 127, 128, 65537}) {
                    var section = new ViewStreamMessage.MeshSection(key, 4, -524288, -31, 803, key, 130, brick, biomes);
                    byte[] shared = codec.encodeMeshBody(section, body);
                    assertArrayEquals(codec.encodeBody(section), shared);
                    for (boolean deflate : List.of(true, false)) {
                        assertArrayEquals(codec.encodeS2C(section, key, 0, deflate), codec.encodeS2C(section, shared, key, 0, deflate));
                    }
                }
            }
        }
    }

    @Test
    void malformedEntityEventsThrowProtocolErrors() throws ViewStreamProtocolException {
        byte[] swing = ViewStreamFixtures.CODEC.encodeS2C(new ViewStreamMessage.EntityEvent(7, 3, new UUID(12, 34), false, 3, 0), 0, 0);
        for (int animation : new int[]{0, 2, 3, 4, 5}) {
            ViewStreamMessage.EntityEvent valid = new ViewStreamMessage.EntityEvent(7, 3, new UUID(12, 34), false, animation, 179.5F);
            byte[] encoded = ViewStreamFixtures.CODEC.encodeS2C(valid, 0, 0);
            assertEquals(valid, ViewStreamFixtures.CODEC.decodeS2C(encoded, ViewStreamCapability.ALL).message());
        }
        for (int animation : new int[]{1, 6, 255}) {
            byte[] invalid = swing.clone();
            invalid[invalid.length - 5] = (byte) animation;
            assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(invalid, ViewStreamCapability.ALL));
        }
        for (int flag : new int[]{2, 255}) {
            byte[] invalid = swing.clone();
            invalid[invalid.length - 6] = (byte) flag;
            assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(invalid, ViewStreamCapability.ALL));
        }
        for (boolean hurt : new boolean[]{false, true}) {
            for (float yaw : new float[]{Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
                byte[] invalid = swing.clone();
                invalid[invalid.length - 6] = (byte) (hurt ? 1 : 0);
                ByteBuffer.wrap(invalid).order(ByteOrder.LITTLE_ENDIAN).putFloat(invalid.length - 4, yaw);
                assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(invalid, ViewStreamCapability.ALL));
            }
        }
    }

    @Test
    void malformedMeshControlsThrowProtocolErrors() throws ViewStreamProtocolException {
        ViewStreamMessage.MeshBegin begin = new ViewStreamMessage.MeshBegin(7, 1,
            new BlockBox(0, 0, 0, 16, 16, 16), 1, 0);
        byte[] badBudget = ViewStreamFixtures.CODEC.encodeS2C(begin, 0, 0);
        badBudget[badBudget.length - 2] = 0;
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(badBudget, ViewStreamCapability.ALL));
        ViewStreamMessage.MeshBegin carried = new ViewStreamMessage.MeshBegin(7, 5, new BlockBox(0, 0, 0, 16, 16, 16), 1, 4);
        assertEquals(carried, ViewStreamFixtures.CODEC.decodeS2C(ViewStreamFixtures.CODEC.encodeS2C(carried, 0, 0), ViewStreamCapability.ALL).message());
        byte[] carriedForward = ViewStreamFixtures.CODEC.encodeS2C(carried, 0, 0);
        carriedForward[carriedForward.length - 1] = 5;
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(carriedForward, ViewStreamCapability.ALL));
        ViewStreamMessage.MeshSection section = new ViewStreamMessage.MeshSection(7, 1, 0, 0, 0, 1, 0, Brick.empty(0), SectionBiomes.NONE);
        byte[] badIndex = ViewStreamFixtures.CODEC.encodeS2C(section, 0, 0);
        badIndex[badIndex.length - 6] = 1;
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(badIndex, ViewStreamCapability.ALL));
    }

    @Test
    void biomeHaloUsesUnsignedShortPaletteAndIndicesAndRejectsOutOfRangeValues() throws ViewStreamProtocolException {
        ViewStreamMessage.MeshSection section = new ViewStreamMessage.MeshSection(7, 12, -32, 4, -10, 1, 3,
            Brick.empty(0), ViewStreamFixtures.biomeHalo());
        byte[] encoded = ViewStreamFixtures.CODEC.encodeS2C(section, 15, 0);
        ViewStreamMessage.MeshSection decoded = (ViewStreamMessage.MeshSection)
            ViewStreamFixtures.CODEC.decodeS2C(encoded, ViewStreamCapability.ALL).message();
        assertEquals(512, decoded.biomes().palette().size());
        assertEquals("test:biome_256", decoded.biomes().biome(256));
        assertEquals("test:biome_511", decoded.biomes().biome(511));
        assertEquals(255, Byte.toUnsignedInt(encoded[encoded.length - 2]));
        assertEquals(1, Byte.toUnsignedInt(encoded[encoded.length - 1]));
        byte[] invalidIndex = encoded.clone();
        invalidIndex[invalidIndex.length - 1] = 2;
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(invalidIndex, ViewStreamCapability.ALL));
        byte[] truncated = Arrays.copyOf(encoded, encoded.length - 1);
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(truncated, ViewStreamCapability.ALL));
        ViewStreamMessage.MeshSection empty = new ViewStreamMessage.MeshSection(7, 1, 0, 0, 0, 1, 0, Brick.empty(0), SectionBiomes.NONE);
        byte[] invalidPalette = ViewStreamFixtures.CODEC.encodeS2C(empty, 0, 0);
        invalidPalette[invalidPalette.length - 2] = 1;
        invalidPalette[invalidPalette.length - 1] = 2;
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(invalidPalette, ViewStreamCapability.ALL));
    }

    @Test
    void everyMessageTypeHasAFixtureAndRoundTrips() throws ViewStreamProtocolException {
        List<ViewStreamFixtures.Vector> vectors = ViewStreamFixtures.vectors();
        List<ViewStreamMessageType> covered = new ArrayList<ViewStreamMessageType>();
        for (ViewStreamFixtures.Vector vector : vectors) {
            ViewStreamMessage decoded;
            if (vector.clientbound()) {
                byte[] frame = ViewStreamFixtures.CODEC.encodeS2C(vector.message(), vector.seq(), vector.flags());
                ViewStreamCodec.S2CFrame result = ViewStreamFixtures.CODEC.decodeS2C(frame, vector.caps());
                assertEquals(vector.seq(), result.seq(), vector.name());
                assertEquals(vector.flags(), result.flags(), vector.name());
                decoded = result.message();
            } else {
                decoded = ViewStreamFixtures.CODEC.decodeC2S(ViewStreamFixtures.CODEC.encodeC2S(vector.message()));
            }
            assertEquals(vector.message(), decoded, vector.name());
            ViewStreamMessageType type = ((ViewStreamMessage.Projection) decoded).type();
            assertEquals(((ViewStreamMessage.Projection) vector.message()).type(), type, vector.name());
            if (!covered.contains(type)) {
                covered.add(type);
            }
        }
        for (ViewStreamMessageType type : ViewStreamMessageType.values()) {
            assertTrue(covered.contains(type), type + " has no round-trip fixture");
        }
    }

    @Test
    void deflatedFramesRoundTripAndCarryTheFlag() throws ViewStreamProtocolException {
        ViewStreamMessage.PlateBricks bricks = ViewStreamFixtures.plateBricks();
        byte[] plain = ViewStreamFixtures.CODEC.encodeS2C(bricks, 6, ViewStreamLimits.FLAG_LAST, false);
        byte[] deflated = ViewStreamFixtures.CODEC.encodeS2C(bricks, 6, ViewStreamLimits.FLAG_LAST, true);
        assertTrue(deflated.length < plain.length);
        ViewStreamCodec.S2CFrame frame = ViewStreamFixtures.CODEC.decodeS2C(deflated, ViewStreamCapability.ALL);
        assertTrue((frame.flags() & ViewStreamLimits.FLAG_DEFLATED) != 0);
        assertTrue(frame.last());
        assertEquals(bricks, frame.message());
    }

    @Test
    void smallFramesAreNeverDeflated() throws ViewStreamProtocolException {
        byte[] frame = ViewStreamFixtures.CODEC.encodeS2C(new ViewStreamMessage.PlateEnd(1, 1), 1, ViewStreamLimits.FLAG_LAST, true);
        assertEquals(ViewStreamLimits.FLAG_LAST, frame[5]);
    }

    @Test
    void directionsAreEnforced() {
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.encodeC2S(ViewStreamFixtures.offer()));
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.encodeS2C(ViewStreamFixtures.hello(), 0, 0));
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeC2S(ViewStreamFixtures.CODEC.encodeS2C(ViewStreamFixtures.offer(), 0, 0)));
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(ViewStreamFixtures.CODEC.encodeC2S(ViewStreamFixtures.hello()),
            ViewStreamCapability.ALL));
    }

    @Test
    void trailingBytesAndUnknownFlagsAreRejected() throws ViewStreamProtocolException {
        byte[] frame = ViewStreamFixtures.CODEC.encodeS2C(new ViewStreamMessage.PortalDrop(3), 4, 0);
        byte[] longer = new byte[frame.length + 1];
        System.arraycopy(frame, 0, longer, 0, frame.length);
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(longer, ViewStreamCapability.ALL));
        byte[] badFlags = frame.clone();
        badFlags[5] = (byte) 0x80;
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(badFlags, ViewStreamCapability.ALL));
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.encodeS2C(new ViewStreamMessage.PortalDrop(3), 4,
            ViewStreamLimits.FLAG_DEFLATED));
    }

    @Test
    void plateBeginHashManifestFollowsTheNegotiatedCapability() throws ViewStreamProtocolException {
        ViewStreamMessage.PlateBegin withHashes = ViewStreamFixtures.plateBegin(true);
        byte[] frame = ViewStreamFixtures.CODEC.encodeS2C(withHashes, 5, 0);
        assertEquals(withHashes, ViewStreamFixtures.CODEC.decodeS2C(frame, ViewStreamCapability.ALL).message());
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(frame, ViewStreamCapability.NONE));
        ViewStreamMessage.PlateBegin plain = ViewStreamFixtures.plateBegin(false);
        byte[] plainFrame = ViewStreamFixtures.CODEC.encodeS2C(plain, 5, 0);
        assertEquals(plain, ViewStreamFixtures.CODEC.decodeS2C(plainFrame, ViewStreamCapability.NONE).message());
        assertEquals(plain, ViewStreamFixtures.CODEC.decodeS2C(plainFrame, ViewStreamCapability.ALL).message());
        byte[] truncatedManifest = Arrays.copyOf(frame, frame.length - 1);
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(truncatedManifest, ViewStreamCapability.ALL));
        assertFalse(plain.hasHashes());
        assertNotEquals(frame.length, plainFrame.length);
    }

    @Test
    void stringsAreCappedAtTwoHundredFiftySixBytes() {
        String tooLong = "x".repeat(ViewStreamLimits.MAX_STRING_BYTES + 1);
        ViewStreamMessage.Hello hello = new ViewStreamMessage.Hello(1, 1, 0L, ViewStreamLimits.DEFAULT_MAX_FRAME_BYTES, 0L, tooLong);
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.encodeC2S(hello));
    }

    @Test
    void coatingRoundTripsAsTwelveBytesBeforeTheStyle() throws ViewStreamProtocolException {
        ApertureDescriptor geometry = ViewStreamFixtures.geometry(List.of());
        ApertureCoating coating = new ApertureCoating(0.35F, 0.8F, 0x3366CC);
        ViewStreamMessage.Portal portal = new ViewStreamMessage.Portal(7, 2, geometry, coating, ViewStyle.NONE);
        byte[] coated = ViewStreamFixtures.CODEC.encodeS2C(portal, 3, 0, false);
        byte[] plain = ViewStreamFixtures.CODEC.encodeS2C(new ViewStreamMessage.Portal(7, 2, geometry, ApertureCoating.NONE, ViewStyle.NONE), 3, 0, false);
        assertEquals(plain.length, coated.length);
        ViewStreamMessage decoded = ViewStreamFixtures.CODEC.decodeS2C(coated, ViewStreamCapability.ALL).message();
        assertEquals(portal, decoded);
        assertEquals(coating, ((ViewStreamMessage.Portal) decoded).coating());
        ByteBuffer tail = ByteBuffer.wrap(coated, coated.length - COATING_TAIL, 12).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(0.35F, tail.getFloat());
        assertEquals(0.8F, tail.getFloat());
        assertEquals(0x3366CC, tail.getInt());
        assertEquals(ApertureCoating.NONE, ((ViewStreamMessage.Portal) ViewStreamFixtures.CODEC.decodeS2C(plain, ViewStreamCapability.ALL).message()).coating());
    }

    @Test
    void styleRoundTripsAsEighteenTrailingBytes() throws ViewStreamProtocolException {
        ApertureDescriptor geometry = ViewStreamFixtures.geometry(List.of());
        ViewStyle style = new ViewStyle(64, 3, ViewStyle.Filter.SMOOTH, 0.25F, 12.5F, true, 1.5F);
        ViewStreamMessage.Portal portal = new ViewStreamMessage.Portal(7, 2, geometry, ApertureCoating.NONE, style);
        byte[] styled = ViewStreamFixtures.CODEC.encodeS2C(portal, 3, 0, false);
        byte[] plain = ViewStreamFixtures.CODEC.encodeS2C(new ViewStreamMessage.Portal(7, 2, geometry, ApertureCoating.NONE, ViewStyle.NONE), 3, 0, false);
        assertEquals(plain.length, styled.length);
        ViewStreamMessage decoded = ViewStreamFixtures.CODEC.decodeS2C(styled, ViewStreamCapability.ALL).message();
        assertEquals(portal, decoded);
        assertEquals(style, ((ViewStreamMessage.Portal) decoded).style());
        ByteBuffer tail = ByteBuffer.wrap(styled, styled.length - STYLE_BYTES, STYLE_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(64, Short.toUnsignedInt(tail.getShort()));
        assertEquals(3, Short.toUnsignedInt(tail.getShort()));
        assertEquals(1, tail.get());
        assertEquals(0.25F, tail.getFloat());
        assertEquals(12.5F, tail.getFloat());
        assertEquals(1, tail.get());
        assertEquals(1.5F, tail.getFloat());
        assertEquals(ViewStyle.NONE, ((ViewStreamMessage.Portal) ViewStreamFixtures.CODEC.decodeS2C(plain, ViewStreamCapability.ALL).message()).style());
    }

    @Test
    void randomStylesRoundTrip() throws ViewStreamProtocolException {
        java.util.Random random = new java.util.Random(0x57E1EL);
        ApertureDescriptor geometry = ViewStreamFixtures.geometry(List.of());
        for (int sample = 0; sample < 300; sample++) {
            ViewStyle style = new ViewStyle(random.nextInt(ViewStyle.MAX_GRID + 1), random.nextInt(ViewStyle.MAX_GRID + 1),
                ViewStyle.Filter.values()[random.nextInt(2)], random.nextFloat(), random.nextBoolean() ? 0.0F : random.nextFloat() * 300.0F,
                random.nextBoolean(), random.nextFloat() * 40.0F);
            ViewStreamMessage.Portal portal = new ViewStreamMessage.Portal(7, 2, geometry, ApertureCoating.NONE, style);
            assertEquals(portal, ViewStreamFixtures.CODEC.decodeS2C(ViewStreamFixtures.CODEC.encodeS2C(portal, 3, 0), ViewStreamCapability.ALL).message());
        }
    }

    @Test
    void malformedCoatingsAreProtocolErrors() throws ViewStreamProtocolException {
        byte[] valid = ViewStreamFixtures.CODEC.encodeS2C(ViewStreamFixtures.portal(), 3, 0, false);
        int tail = valid.length - COATING_TAIL;
        List<byte[]> invalid = new ArrayList<>();
        invalid.add(withFloat(valid, tail, Float.NaN));
        invalid.add(withFloat(valid, tail, 1.5F));
        invalid.add(withFloat(valid, tail, -0.25F));
        invalid.add(withFloat(valid, tail + 4, Float.POSITIVE_INFINITY));
        invalid.add(withFloat(valid, tail + 4, 2.0F));
        byte[] wideRgb = valid.clone();
        ByteBuffer.wrap(wideRgb, tail + 8, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(0x01000000);
        invalid.add(wideRgb);
        for (byte[] payload : invalid) {
            assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(payload, ViewStreamCapability.ALL));
        }
    }

    @Test
    void malformedStylesAreProtocolErrors() throws ViewStreamProtocolException {
        byte[] valid = ViewStreamFixtures.CODEC.encodeS2C(ViewStreamFixtures.portal(), 3, 0, false);
        int tail = valid.length - STYLE_BYTES;
        List<byte[]> invalid = new ArrayList<>();
        invalid.add(withShort(valid, tail, ViewStyle.MAX_GRID + 1));
        invalid.add(withShort(valid, tail + 2, 0xFFFF));
        invalid.add(withByte(valid, tail + 4, 2));
        invalid.add(withFloat(valid, tail + 5, 0.0F));
        invalid.add(withFloat(valid, tail + 5, 1.25F));
        invalid.add(withFloat(valid, tail + 5, Float.NaN));
        invalid.add(withFloat(valid, tail + 9, -1.0F));
        invalid.add(withFloat(valid, tail + 9, ViewStyle.MIN_HZ / 2.0F));
        invalid.add(withFloat(valid, tail + 9, ViewStyle.MAX_HZ + 1.0F));
        invalid.add(withFloat(valid, tail + 9, Float.POSITIVE_INFINITY));
        invalid.add(withByte(valid, tail + 13, 2));
        invalid.add(withFloat(valid, tail + 14, -0.5F));
        invalid.add(withFloat(valid, tail + 14, ViewStyle.MAX_TRAIL_HALF_LIFE + 1.0F));
        invalid.add(withFloat(valid, tail + 14, Float.NaN));
        invalid.add(Arrays.copyOf(valid, valid.length - 1));
        for (byte[] payload : invalid) {
            assertThrows(ViewStreamProtocolException.class, () -> ViewStreamFixtures.CODEC.decodeS2C(payload, ViewStreamCapability.ALL));
        }
        assertEquals(ViewStreamFixtures.portal(), ViewStreamFixtures.CODEC.decodeS2C(valid, ViewStreamCapability.ALL).message());
    }

    private static byte[] withShort(byte[] payload, int offset, int value) {
        byte[] copy = payload.clone();
        ByteBuffer.wrap(copy, offset, 2).order(ByteOrder.LITTLE_ENDIAN).putShort((short) value);
        return copy;
    }

    private static byte[] withByte(byte[] payload, int offset, int value) {
        byte[] copy = payload.clone();
        copy[offset] = (byte) value;
        return copy;
    }

    private static byte[] withFloat(byte[] payload, int offset, float value) {
        byte[] copy = payload.clone();
        ByteBuffer.wrap(copy, offset, 4).order(ByteOrder.LITTLE_ENDIAN).putFloat(value);
        return copy;
    }

    @Test
    void apertureShapesRoundTripAndFullShapesCostOneByte() throws ViewStreamProtocolException {
        ApertureDescriptor base = ViewStreamFixtures.geometry(List.of());
        List<ShapeDescriptor> shapes = List.of(ShapeDescriptor.FULL, ShapeDescriptor.parse("flower(petals=7,depth=0.7)@rotate(15)"),
            ShapeDescriptor.parse("polygon(points=0:1;-1:-1;1:-1)@fit(stretch)"), ShapeDescriptor.parse("(circle-ring)&star@fit(cover)"));
        for (ShapeDescriptor shape : shapes) {
            ApertureDescriptor geometry = base.withShape(shape);
            ViewStreamMessage.Portal portal = new ViewStreamMessage.Portal(7, 2, geometry, ApertureCoating.NONE, ViewStyle.NONE);
            ViewStreamMessage decoded = ViewStreamFixtures.CODEC.decodeS2C(ViewStreamFixtures.CODEC.encodeS2C(portal, 3, 0),
                ViewStreamCapability.ALL).message();
            assertEquals(portal, decoded, shape.format());
            assertEquals(shape, ((ViewStreamMessage.Portal) decoded).geometry().shape());
        }
        ViewStreamWriter full = new ViewStreamWriter();
        ViewStreamCodec.writeGeometry(full, base.withShape(ShapeDescriptor.FULL), 0);
        ViewStreamWriter circle = new ViewStreamWriter();
        ViewStreamCodec.writeGeometry(circle, base.withShape(ShapeDescriptor.of(Shapes.circle(1.0D), FitMode.CONTAIN)), 0);
        assertEquals(full.size() + 10, circle.size());
        assertEquals(0, full.toByteArray()[SHAPE_LENGTH_OFFSET]);
        assertEquals(10, circle.toByteArray()[SHAPE_LENGTH_OFFSET]);
    }

    @Test
    void oversizedOrMalformedShapesAreProtocolErrors() throws ViewStreamProtocolException {
        ViewStreamWriter writer = new ViewStreamWriter();
        ViewStreamCodec.writeGeometry(writer, ViewStreamFixtures.geometry(List.of()), 0);
        byte[] geometry = writer.toByteArray();
        ViewStreamWriter oversized = new ViewStreamWriter();
        oversized.bytes(geometry, 0, SHAPE_LENGTH_OFFSET);
        oversized.varint(ViewStreamLimits.MAX_SHAPE_BYTES + 1);
        oversized.bytes(new byte[ViewStreamLimits.MAX_SHAPE_BYTES + 1]);
        oversized.bytes(geometry, SHAPE_LENGTH_OFFSET + 11, geometry.length - SHAPE_LENGTH_OFFSET - 11);
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamCodec.readGeometry(new ViewStreamReader(oversized.toByteArray()), 0));
        byte[] unknownKind = geometry.clone();
        unknownKind[SHAPE_LENGTH_OFFSET + 2] = 16;
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamCodec.readGeometry(new ViewStreamReader(unknownKind), 0));
        byte[] negativeRadius = geometry.clone();
        negativeRadius[SHAPE_LENGTH_OFFSET + 6] = (byte) 0xBF;
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamCodec.readGeometry(new ViewStreamReader(negativeRadius), 0));
        byte[] truncated = Arrays.copyOf(geometry, SHAPE_LENGTH_OFFSET + 5);
        assertThrows(ViewStreamProtocolException.class, () -> ViewStreamCodec.readGeometry(new ViewStreamReader(truncated), 0));
        assertEquals(ViewStreamFixtures.geometry(List.of()), ViewStreamCodec.readGeometry(new ViewStreamReader(geometry), 0));
    }

    @Test
    void envelopeLayoutIsLittleEndian() throws ViewStreamProtocolException {
        byte[] frame = ViewStreamFixtures.CODEC.encodeS2C(new ViewStreamMessage.PortalDrop(300), 0x01020304, ViewStreamLimits.FLAG_LAST);
        assertArrayEquals(new byte[] {6, 4, 3, 2, 1, 2, (byte) 0xAC, 0x02}, frame);
        byte[] ack = ViewStreamFixtures.CODEC.encodeC2S(new ViewStreamMessage.Ack(1, 2, 3));
        assertArrayEquals(new byte[] {34, 1, 0, 0, 0, 2, 0, 0, 0, 3, 0, 0, 0}, ack);
    }
}
