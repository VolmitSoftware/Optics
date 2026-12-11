package art.arcane.optics.render.table;

/**
 * The GPU projection table: one row per projection, {@link #ROW_TEXELS} RGBA32F texels per row, every field at the
 * offset {@link ProjectionTexel} gives it. A shader reads row {@code r}, field {@code f} with
 * {@code texelFetch(table, r * ROW_TEXELS + f)}; {@link #glsl(String)} emits those reads.
 */
public final class ProjectionTable {
    public static final int FLOATS_PER_TEXEL = 4;
    public static final int ROW_TEXELS = rowTexels();
    public static final int ROW_FLOATS = ROW_TEXELS * FLOATS_PER_TEXEL;
    /**
     * The largest magnitude an integer field may have. Every integer in {@code [-2^24, 2^24]} is exactly representable
     * as a float, so it survives the RGBA32F texel and the shader's float to int conversion unchanged.
     */
    public static final int MAX_EXACT_INTEGER = 1 << 24;
    /** The parent row of a projection seen directly from the root camera. */
    public static final int NO_PARENT = -1;

    private ProjectionTable() {
    }

    /** The floats a table of {@code rows} rows needs. */
    public static int floats(int rows) {
        if (rows < 0) {
            throw new IllegalArgumentException("Row count must not be negative: " + rows);
        }
        return Math.multiplyExact(rows, ROW_FLOATS);
    }

    /** The bytes a table of {@code rows} rows needs. */
    public static long bytes(int rows) {
        return (long) floats(rows) * Float.BYTES;
    }

    /** The rows that fit in {@code floats} floats. */
    public static int rows(int floats) {
        return Math.max(0, floats) / ROW_FLOATS;
    }

    /**
     * GLSL that declares the table sampler and reads every field of a row: a define for the row size and for each
     * field's texel offset, {@code projectionTexel(row, offset)}, and one accessor per field.
     */
    public static String glsl(String sampler) {
        return "uniform samplerBuffer " + sampler + ";\n" + reading("texelFetch(" + sampler + ", ", ")");
    }

    /**
     * The accessors of {@link #glsl} reading texels through {@code fetch}, a GLSL function {@code vec4 fetch(int texel)}
     * declared elsewhere; for tables that do not live in a texel buffer of their own.
     */
    public static String glslReading(String fetch) {
        return reading(fetch + "(", ")");
    }

    private static String reading(String fetchOpen, String fetchClose) {
        StringBuilder out = new StringBuilder(4096);
        out.append("#define PROJECTION_ROW_TEXELS ").append(ROW_TEXELS).append('\n');
        out.append("#define PROJECTION_NO_PARENT ").append(NO_PARENT).append('\n');
        for (ProjectionTexel texel : ProjectionTexel.values()) {
            out.append("#define ").append(texel.define()).append(' ').append(texel.offset()).append('\n');
        }
        out.append("vec4 projectionTexel(int row, int offset) { return ").append(fetchOpen)
            .append("row * PROJECTION_ROW_TEXELS + offset").append(fetchClose).append("; }\n");
        for (ProjectionTexel texel : ProjectionTexel.values()) {
            String define = texel.define();
            switch (texel.shape()) {
                case VECTOR -> out.append("vec4 ").append(texel.accessor()).append("(int row) { return projectionTexel(row, ")
                    .append(define).append("); }\n");
                case AFFINE -> out.append("mat4 ").append(texel.accessor()).append("(int row) { return transpose(mat4(projectionTexel(row, ")
                    .append(define).append("), projectionTexel(row, ").append(define).append(" + 1), projectionTexel(row, ")
                    .append(define).append(" + 2), vec4(0.0, 0.0, 0.0, 1.0))); }\n");
                case MATRIX -> out.append("mat4 ").append(texel.accessor()).append("(int row) { return mat4(projectionTexel(row, ")
                    .append(define).append("), projectionTexel(row, ").append(define).append(" + 1), projectionTexel(row, ")
                    .append(define).append(" + 2), projectionTexel(row, ").append(define).append(" + 3)); }\n");
                case INTEGERS -> out.append("ivec4 ").append(texel.accessor()).append("(int row) { return ivec4(projectionTexel(row, ")
                    .append(define).append(")); }\n");
            }
        }
        out.append("int projectionParent(int row) { return projectionLinks(row).x; }\n");
        out.append("int projectionDepth(int row) { return projectionLinks(row).y; }\n");
        out.append("int projectionLightmapSlot(int row) { return projectionLinks(row).z; }\n");
        out.append("int projectionId(int row) { return projectionLinks(row).w; }\n");
        return out.toString();
    }

    private static int rowTexels() {
        int texels = 0;
        for (ProjectionTexel texel : ProjectionTexel.values()) {
            if (texel.offset() != texels) {
                throw new IllegalStateException("Projection texel " + texel + " is not contiguous at " + texels);
            }
            texels += texel.texels();
        }
        return texels;
    }
}
