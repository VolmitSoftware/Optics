package art.arcane.optics.render.table;

import java.nio.BufferOverflowException;
import java.nio.FloatBuffer;

/**
 * Frustum planes per projection-table row, so the vertex stage can drop a sub-draw whose bounds lie outside the row's
 * view: six RGBA32F texels per row, each a plane {@code (nx, ny, nz, w)} in the row's camera-relative space. The planes
 * are those of a combined projection and view matrix, extracted and normalized as a frustum intersection test extracts
 * them (left, right, bottom, top, near, far), so a box is outside when the corner farthest along some plane's normal
 * lies behind that plane. The test keeps a box within a relative {@link #MARGIN} of a plane, which covers rounding
 * between the CPU and the device: it may keep a box the CPU would drop, never the reverse.
 */
public final class ProjectionCullTable {
    public static final int PLANES = 6;
    public static final int ROW_TEXELS = PLANES;
    public static final int ROW_FLOATS = ROW_TEXELS * ProjectionTable.FLOATS_PER_TEXEL;
    /** Relative slack of the plane test, as a fraction of the magnitudes summed in it. */
    public static final float MARGIN = 1.0f / 4096.0f;

    private ProjectionCullTable() {
    }

    public static long bytes(int rows) {
        if (rows < 0) {
            throw new IllegalArgumentException("Row count must not be negative: " + rows);
        }
        return (long) rows * ROW_FLOATS * Float.BYTES;
    }

    /**
     * The six planes of {@code matrix}, a column-major 4x4 matrix (element {@code [column * 4 + row]}) taking
     * camera-relative positions to clip space, written to {@code planes} as 24 floats.
     */
    public static void planes(float[] matrix, float[] planes) {
        if (matrix.length != 16 || planes.length != ROW_FLOATS) {
            throw new IllegalArgumentException("A cull matrix has 16 floats and its planes " + ROW_FLOATS);
        }
        for (int axis = 0; axis < 3; axis++) {
            plane(matrix, axis, 1.0f, planes, axis * 8);
            plane(matrix, axis, -1.0f, planes, axis * 8 + 4);
        }
    }

    private static void plane(float[] matrix, int axis, float sign, float[] planes, int at) {
        float x = matrix[3] + sign * matrix[axis];
        float y = matrix[7] + sign * matrix[4 + axis];
        float z = matrix[11] + sign * matrix[8 + axis];
        float w = matrix[15] + sign * matrix[12 + axis];
        float scale = 1.0f / (float) Math.sqrt(x * x + y * y + z * z);
        planes[at] = x * scale;
        planes[at + 1] = y * scale;
        planes[at + 2] = z * scale;
        planes[at + 3] = w * scale;
    }

    /** Planes that keep every box, for a row whose sub-draws are culled elsewhere. */
    public static void keepAll(float[] planes) {
        if (planes.length != ROW_FLOATS) {
            throw new IllegalArgumentException("A row has " + ROW_FLOATS + " plane floats");
        }
        for (int plane = 0; plane < PLANES; plane++) {
            planes[plane * 4] = 0.0f;
            planes[plane * 4 + 1] = 0.0f;
            planes[plane * 4 + 2] = 0.0f;
            planes[plane * 4 + 3] = 1.0f;
        }
    }

    /** Writes a row's planes at absolute float index {@code row * ROW_FLOATS}. */
    public static void write(FloatBuffer out, int row, float[] planes) {
        int at = Math.multiplyExact(row, ROW_FLOATS);
        if (at + ROW_FLOATS > out.limit()) {
            throw new BufferOverflowException();
        }
        out.put(at, planes);
    }

    /** Whether the device keeps the box {@code [min, max]}, evaluated as {@link #glslReading} evaluates it. */
    public static boolean keeps(float[] planes, float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        for (int plane = 0; plane < PLANES; plane++) {
            int at = plane * 4;
            float x = planes[at] * (planes[at] >= 0.0f ? maxX : minX);
            float y = planes[at + 1] * (planes[at + 1] >= 0.0f ? maxY : minY);
            float z = planes[at + 2] * (planes[at + 2] >= 0.0f ? maxZ : minZ);
            float w = planes[at + 3];
            if (x + y + z + w < -MARGIN * (Math.abs(x) + Math.abs(y) + Math.abs(z) + Math.abs(w))) {
                return false;
            }
        }
        return true;
    }

    /**
     * GLSL reading a row's planes through {@code fetch}, a function {@code vec4 fetch(int texel)}:
     * {@code projectionCullKeeps(row, min, max)} answers as {@link #keeps} does.
     */
    public static String glslReading(String fetch) {
        return "bool projectionCullKeeps(int row, vec3 lo, vec3 hi) {\n"
            + "    for (int plane = 0; plane < " + PLANES + "; plane++) {\n"
            + "        vec4 p = " + fetch + "(row * " + ROW_TEXELS + " + plane);\n"
            + "        vec3 t = p.xyz * mix(lo, hi, step(0.0, p.xyz));\n"
            + "        if (t.x + t.y + t.z + p.w < -" + MARGIN + " * (abs(t.x) + abs(t.y) + abs(t.z) + abs(p.w))) return false;\n"
            + "    }\n"
            + "    return true;\n"
            + "}\n";
    }
}
