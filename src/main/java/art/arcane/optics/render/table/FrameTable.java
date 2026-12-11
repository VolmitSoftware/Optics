package art.arcane.optics.render.table;

import java.nio.BufferOverflowException;
import java.nio.FloatBuffer;

/**
 * Every per-frame table of a merged frame in one RGBA32F texture, so a draw binds one sampled image instead of a texel
 * buffer per table. Texel {@code i} sits at {@code (i % WIDTH, i / WIDTH)}. Texels 0 and 1 are a header holding the
 * first texel of the projection table, the camera table, the draw table, the lightmap parameters, the cull planes and
 * the draw bounds; each table follows in that order. The bounds start on a texture row of their own, so a frame whose
 * draws keep their bounds leaves those rows as they were. The height grows with what the frame needs.
 */
public final class FrameTable {
    public static final int WIDTH = 1024;
    public static final int WIDTH_SHIFT = 10;
    public static final int HEADER_TEXELS = 2;

    private FrameTable() {
    }

    /** Where each table of a frame starts and how many texels the frame uses. */
    public record Layout(int projections, int cameras, int draws, int lightmaps, int culls, int bounds, int texels) {
        public int rows() {
            return (texels + WIDTH - 1) / WIDTH;
        }

        /** Writes the header texels at float index 0. */
        public void writeHeader(FloatBuffer out) {
            if (out.limit() < HEADER_TEXELS * ProjectionTable.FLOATS_PER_TEXEL) {
                throw new BufferOverflowException();
            }
            out.put(0, ProjectionTablePacker.integer(projections));
            out.put(1, ProjectionTablePacker.integer(cameras));
            out.put(2, ProjectionTablePacker.integer(draws));
            out.put(3, ProjectionTablePacker.integer(lightmaps));
            out.put(4, ProjectionTablePacker.integer(culls));
            out.put(5, ProjectionTablePacker.integer(bounds));
            out.put(6, 0.0f);
            out.put(7, 0.0f);
        }
    }

    /** The layout of a frame with the given texel counts per table. */
    public static Layout layout(int projectionTexels, int cameraTexels, int drawTexels, int lightmapTexels, int cullTexels, int boundsTexels) {
        if (projectionTexels < 0 || cameraTexels < 0 || drawTexels < 0 || lightmapTexels < 0 || cullTexels < 0 || boundsTexels < 0) {
            throw new IllegalArgumentException("Table sizes must not be negative");
        }
        int projections = HEADER_TEXELS;
        int cameras = Math.addExact(projections, projectionTexels);
        int draws = Math.addExact(cameras, cameraTexels);
        int lightmaps = Math.addExact(draws, drawTexels);
        int culls = Math.addExact(lightmaps, lightmapTexels);
        int bounds = Math.multiplyExact((Math.addExact(culls, cullTexels) + WIDTH - 1) / WIDTH, WIDTH);
        int texels = Math.addExact(bounds, boundsTexels);
        return new Layout(projections, cameras, draws, lightmaps, culls, bounds, texels);
    }

    /** The texture coordinate of texel {@code texel}, as the GLSL reads it. */
    public static int x(int texel) {
        return texel & (WIDTH - 1);
    }

    public static int y(int texel) {
        return texel >> WIDTH_SHIFT;
    }

    /**
     * GLSL that declares the frame table sampler and one fetch per table: {@code frameProjectionTexel},
     * {@code frameCameraTexel}, {@code frameDrawTexel}, {@code frameLightmapTexel}, {@code frameCullTexel} and
     * {@code frameBoundsTexel}, each taking a texel index within its table.
     */
    public static String glsl(String sampler) {
        return "uniform sampler2D " + sampler + ";\n"
            + "vec4 frameTexel(int texel) { return texelFetch(" + sampler + ", ivec2(texel & " + (WIDTH - 1) + ", texel >> " + WIDTH_SHIFT
            + "), 0); }\n"
            + "ivec4 frameTableStarts() { return ivec4(frameTexel(0)); }\n"
            + "ivec2 frameTableLateStarts() { return ivec2(frameTexel(1).xy); }\n"
            + "vec4 frameProjectionTexel(int texel) { return frameTexel(frameTableStarts().x + texel); }\n"
            + "vec4 frameCameraTexel(int texel) { return frameTexel(frameTableStarts().y + texel); }\n"
            + "vec4 frameDrawTexel(int texel) { return frameTexel(frameTableStarts().z + texel); }\n"
            + "vec4 frameLightmapTexel(int texel) { return frameTexel(frameTableStarts().w + texel); }\n"
            + "vec4 frameCullTexel(int texel) { return frameTexel(frameTableLateStarts().x + texel); }\n"
            + "vec4 frameBoundsTexel(int texel) { return frameTexel(frameTableLateStarts().y + texel); }\n";
    }
}
