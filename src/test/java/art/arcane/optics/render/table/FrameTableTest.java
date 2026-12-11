package art.arcane.optics.render.table;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.FloatBuffer;

import org.junit.jupiter.api.Test;

/** The layout of the one texture that holds a merged frame's tables, and the reads that find them. */
final class FrameTableTest {
    @Test
    void tablesFollowTheHeaderInOrder() {
        FrameTable.Layout layout = FrameTable.layout(3 * ProjectionTable.ROW_TEXELS, 3 * ProjectionCameraTable.ROW_TEXELS, 40, 24,
            3 * ProjectionCullTable.ROW_TEXELS, 80);
        assertEquals(FrameTable.HEADER_TEXELS, layout.projections());
        assertEquals(FrameTable.HEADER_TEXELS + 3 * ProjectionTable.ROW_TEXELS, layout.cameras());
        assertEquals(layout.cameras() + 3 * ProjectionCameraTable.ROW_TEXELS, layout.draws());
        assertEquals(layout.draws() + 40, layout.lightmaps());
        assertEquals(layout.lightmaps() + 24, layout.culls());
        assertEquals(FrameTable.WIDTH, layout.bounds());
        assertEquals(layout.bounds() + 80, layout.texels());
        assertEquals(2, layout.rows());
        assertThrows(IllegalArgumentException.class, () -> FrameTable.layout(-1, 0, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> FrameTable.layout(0, 0, 0, 0, 0, -1));
    }

    @Test
    void boundsStartOnTheirOwnRow() {
        for (int draws : new int[] {0, 1, 1000, 5000, 70000}) {
            FrameTable.Layout layout = FrameTable.layout(7 * ProjectionTable.ROW_TEXELS, 7 * ProjectionCameraTable.ROW_TEXELS, draws, 42,
                7 * ProjectionCullTable.ROW_TEXELS, draws * ProjectionDrawTable.BOUNDS_TEXELS_PER_DRAW);
            assertEquals(0, FrameTable.x(layout.bounds()));
            assertTrue(layout.bounds() >= layout.culls() + 7 * ProjectionCullTable.ROW_TEXELS);
            assertTrue(layout.bounds() - (layout.culls() + 7 * ProjectionCullTable.ROW_TEXELS) < FrameTable.WIDTH);
        }
    }

    @Test
    void headerHoldsEachTableStartAsAnExactInteger() {
        FrameTable.Layout layout = FrameTable.layout(5000, 70000, 123456, 6, 600, 246912);
        FloatBuffer out = FloatBuffer.allocate(FrameTable.HEADER_TEXELS * ProjectionTable.FLOATS_PER_TEXEL);
        layout.writeHeader(out);
        assertEquals(layout.projections(), ProjectionTablePacker.integer(out.get(0)));
        assertEquals(layout.cameras(), ProjectionTablePacker.integer(out.get(1)));
        assertEquals(layout.draws(), ProjectionTablePacker.integer(out.get(2)));
        assertEquals(layout.lightmaps(), ProjectionTablePacker.integer(out.get(3)));
        assertEquals(layout.culls(), ProjectionTablePacker.integer(out.get(4)));
        assertEquals(layout.bounds(), ProjectionTablePacker.integer(out.get(5)));
        assertThrows(java.nio.BufferOverflowException.class, () -> layout.writeHeader(FloatBuffer.allocate(4)));
    }

    @Test
    void texelCoordinatesWrapAtTheWidth() {
        assertEquals(1 << FrameTable.WIDTH_SHIFT, FrameTable.WIDTH);
        for (int texel : new int[] {0, 1, FrameTable.WIDTH - 1, FrameTable.WIDTH, 5 * FrameTable.WIDTH + 17}) {
            assertEquals(texel, FrameTable.y(texel) * FrameTable.WIDTH + FrameTable.x(texel));
            assertTrue(FrameTable.x(texel) < FrameTable.WIDTH);
        }
    }

    @Test
    void readingGlslMatchesTheTexelBufferAccessors() {
        String buffer = ProjectionTable.glsl("Table");
        String reading = ProjectionTable.glslReading("frameProjectionTexel");
        assertEquals(buffer.substring("uniform samplerBuffer Table;\n".length()).replace("texelFetch(Table, ", "frameProjectionTexel("), reading);
        assertEquals(ProjectionCameraTable.glsl("Cameras").substring("uniform samplerBuffer Cameras;\n".length())
            .replace("texelFetch(Cameras, ", "frameCameraTexel("), ProjectionCameraTable.glslReading("frameCameraTexel"));
        assertEquals(ProjectionDrawTable.glsl("Draws").substring("uniform samplerBuffer Draws;\n".length())
            .replace("texelFetch(Draws, ", "frameDrawTexel("), ProjectionDrawTable.glslReading("frameDrawTexel"));
        String frame = FrameTable.glsl("FrameTable");
        assertTrue(frame.contains("uniform sampler2D FrameTable;"));
        assertTrue(frame.contains("vec4 frameLightmapTexel(int texel)"));
        assertTrue(frame.contains("vec4 frameCullTexel(int texel)"));
        assertTrue(frame.contains("vec4 frameBoundsTexel(int texel)"));
    }
}
