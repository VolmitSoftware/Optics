package art.arcane.optics.render.table;

import java.nio.BufferOverflowException;
import java.nio.FloatBuffer;
import java.util.List;
import java.util.Objects;

/**
 * The cameras of the projections one frame draws in place: per projection-table row, the matrices its content and its
 * aperture are drawn with and which sky layer holds its sky. A shader reads row {@code r} with
 * {@code texelFetch(cameras, r * ROW_TEXELS + offset)}; {@link #glsl(String)} emits those reads. Rows line up with the
 * projection table's rows.
 */
public final class ProjectionCameraTable {
    /** The content projection: the clip space the projection's own target was drawn in, columns 0..3. */
    public static final int PROJECTION = 0;
    /** The content view rotation, columns 0..3. */
    public static final int VIEW = 4;
    /** The projection the aperture is drawn with into its parent's target, columns 0..3. */
    public static final int APERTURE_PROJECTION = 8;
    /** The model view of the aperture mesh, columns 0..3. */
    public static final int APERTURE_VIEW = 12;
    /**
     * The sky layer that holds the projection's sky (0 is its own target, drawn in place), unused, and whether it has a sky
     * (1 or 0); exact integers.
     */
    public static final int SKY = 16;
    public static final int ROW_TEXELS = 17;
    public static final int ROW_FLOATS = ROW_TEXELS * ProjectionTable.FLOATS_PER_TEXEL;

    private ProjectionCameraTable() {
    }

    /** The floats a table of {@code rows} rows needs. */
    public static int floats(int rows) {
        if (rows < 0) {
            throw new IllegalArgumentException("Row count must not be negative: " + rows);
        }
        return Math.multiplyExact(rows, ROW_FLOATS);
    }

    public static long bytes(int rows) {
        return (long) floats(rows) * Float.BYTES;
    }

    /** Packs {@code cameras} as rows 0.. at the buffer's position and advances the position past them. */
    public static void pack(List<ProjectionCamera> cameras, FloatBuffer out) {
        int needed = floats(cameras.size());
        if (out.remaining() < needed) {
            throw new BufferOverflowException();
        }
        int start = out.position();
        for (int row = 0; row < cameras.size(); row++) {
            write(cameras.get(row), out, start + row * ROW_FLOATS);
        }
        out.position(start + needed);
    }

    /** Writes one row at absolute float index {@code base}, leaving the position alone. */
    public static void write(ProjectionCamera camera, FloatBuffer out, int base) {
        matrix(out, base, PROJECTION, camera.projection());
        matrix(out, base, VIEW, camera.view());
        matrix(out, base, APERTURE_PROJECTION, camera.apertureProjection());
        matrix(out, base, APERTURE_VIEW, camera.apertureView());
        int sky = base + SKY * ProjectionTable.FLOATS_PER_TEXEL;
        out.put(sky, ProjectionTablePacker.integer(camera.skyLayer()));
        out.put(sky + 1, 0.0f);
        out.put(sky + 2, camera.sky() ? 1.0f : 0.0f);
        out.put(sky + 3, 0.0f);
    }

    /** Reads row {@code row} of a table that starts at float 0 of {@code table}. */
    public static ProjectionCamera decode(FloatBuffer table, int row) {
        int base = Math.multiplyExact(row, ROW_FLOATS);
        int sky = base + SKY * ProjectionTable.FLOATS_PER_TEXEL;
        return new ProjectionCamera(matrix(table, base, PROJECTION), matrix(table, base, VIEW), matrix(table, base, APERTURE_PROJECTION),
            matrix(table, base, APERTURE_VIEW), ProjectionTablePacker.integer(table.get(sky)),
            table.get(sky + 2) != 0.0f);
    }

    /** GLSL that declares the camera sampler and reads every field of a row. */
    public static String glsl(String sampler) {
        return "uniform samplerBuffer " + sampler + ";\n" + reading("texelFetch(" + sampler + ", ", ")");
    }

    /** The accessors of {@link #glsl} reading texels through {@code fetch}, a GLSL function {@code vec4 fetch(int texel)}. */
    public static String glslReading(String fetch) {
        return reading(fetch + "(", ")");
    }

    private static String reading(String fetchOpen, String fetchClose) {
        StringBuilder out = new StringBuilder(1024);
        out.append("#define PROJECTION_CAMERA_ROW_TEXELS ").append(ROW_TEXELS).append('\n');
        out.append("vec4 projectionCameraTexel(int row, int offset) { return ").append(fetchOpen)
            .append("row * PROJECTION_CAMERA_ROW_TEXELS + offset").append(fetchClose).append("; }\n");
        out.append("mat4 projectionCameraMatrix(int row, int offset) { return mat4(projectionCameraTexel(row, offset), ")
            .append("projectionCameraTexel(row, offset + 1), projectionCameraTexel(row, offset + 2), projectionCameraTexel(row, offset + 3)); }\n");
        out.append("mat4 projectionContentProjection(int row) { return projectionCameraMatrix(row, ").append(PROJECTION).append("); }\n");
        out.append("mat4 projectionContentView(int row) { return projectionCameraMatrix(row, ").append(VIEW).append("); }\n");
        out.append("mat4 projectionApertureProjection(int row) { return projectionCameraMatrix(row, ").append(APERTURE_PROJECTION).append("); }\n");
        out.append("mat4 projectionApertureView(int row) { return projectionCameraMatrix(row, ").append(APERTURE_VIEW).append("); }\n");
        out.append("ivec4 projectionSky(int row) { return ivec4(projectionCameraTexel(row, ").append(SKY).append(")); }\n");
        return out.toString();
    }

    private static void matrix(FloatBuffer out, int base, int offset, ProjectionMatrix matrix) {
        int at = base + offset * ProjectionTable.FLOATS_PER_TEXEL;
        for (int column = 0; column < 4; column++) {
            for (int row = 0; row < 4; row++) {
                out.put(at + column * 4 + row, matrix.get(column, row));
            }
        }
    }

    private static ProjectionMatrix matrix(FloatBuffer table, int base, int offset) {
        float[] values = new float[ProjectionMatrix.FLOATS];
        int at = base + offset * ProjectionTable.FLOATS_PER_TEXEL;
        for (int index = 0; index < ProjectionMatrix.FLOATS; index++) {
            values[index] = table.get(at + index);
        }
        return ProjectionMatrix.of(values);
    }

    /**
     * One projection's cameras.
     *
     * @param projection         the projection its content draws with, its target's clip space
     * @param view               its content camera's view rotation; content positions are relative to that camera
     * @param apertureProjection the projection its aperture draws with into the parent's target
     * @param apertureView       the model view its aperture mesh draws with
     * @param skyLayer           the sky layer its sky was drawn into; 0 is its own target
     * @param sky                whether it has a sky
     */
    public record ProjectionCamera(ProjectionMatrix projection, ProjectionMatrix view, ProjectionMatrix apertureProjection,
                                   ProjectionMatrix apertureView, int skyLayer, boolean sky) {
        public ProjectionCamera {
            Objects.requireNonNull(projection, "projection");
            Objects.requireNonNull(view, "view");
            Objects.requireNonNull(apertureProjection, "apertureProjection");
            Objects.requireNonNull(apertureView, "apertureView");
            if (skyLayer < 0) {
                throw new IllegalArgumentException("Sky layer must not be negative: " + skyLayer);
            }
            ProjectionRow.exact("sky layer", skyLayer);
        }
    }
}
