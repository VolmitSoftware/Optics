package art.arcane.optics.render.table;

import java.nio.BufferOverflowException;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;

/**
 * The sub-draws of a frame's merged draws: one RGBA32F texel per sub-draw holding the projection-table row it draws
 * for and the offset that places its mesh relative to that row's content camera. A merged draw issues its sub-draws
 * with {@code firstInstance} set to the sub-draw index, so a vertex reads its entry at {@code gl_InstanceIndex}. The
 * same mesh drawn by two projections is two sub-draws, so the row is never baked into the mesh. The matching indirect
 * commands, five 32-bit integers each, are written by {@link #command}. A separate bounds table gives each sub-draw
 * the box its mesh occupies, relative to the same offset, in two texels: minimum then maximum corner.
 */
public final class ProjectionDrawTable {
    public static final int TEXELS_PER_DRAW = 1;
    public static final int FLOATS_PER_DRAW = TEXELS_PER_DRAW * ProjectionTable.FLOATS_PER_TEXEL;
    public static final int BOUNDS_TEXELS_PER_DRAW = 2;
    public static final int BOUNDS_FLOATS_PER_DRAW = BOUNDS_TEXELS_PER_DRAW * ProjectionTable.FLOATS_PER_TEXEL;
    /** Bytes of one indexed indirect command: index count, instance count, first index, vertex offset, first instance. */
    public static final int COMMAND_BYTES = 20;

    private ProjectionDrawTable() {
    }

    public static long bytes(int draws) {
        if (draws < 0) {
            throw new IllegalArgumentException("Draw count must not be negative: " + draws);
        }
        return (long) draws * FLOATS_PER_DRAW * Float.BYTES;
    }

    public static long commandBytes(int draws) {
        if (draws < 0) {
            throw new IllegalArgumentException("Draw count must not be negative: " + draws);
        }
        return (long) draws * COMMAND_BYTES;
    }

    /** Writes sub-draw {@code draw}'s entry at absolute float index {@code draw * FLOATS_PER_DRAW}. */
    public static void write(FloatBuffer out, int draw, int row, float offsetX, float offsetY, float offsetZ) {
        int at = Math.multiplyExact(draw, FLOATS_PER_DRAW);
        if (at + FLOATS_PER_DRAW > out.limit()) {
            throw new BufferOverflowException();
        }
        out.put(at, ProjectionTablePacker.integer(row));
        out.put(at + 1, offsetX);
        out.put(at + 2, offsetY);
        out.put(at + 3, offsetZ);
    }

    /** Writes sub-draw {@code draw}'s mesh-relative bounds at absolute float index {@code draw * BOUNDS_FLOATS_PER_DRAW}. */
    public static void writeBounds(FloatBuffer out, int draw, float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        int at = Math.multiplyExact(draw, BOUNDS_FLOATS_PER_DRAW);
        if (at + BOUNDS_FLOATS_PER_DRAW > out.limit()) {
            throw new BufferOverflowException();
        }
        if (!(minX <= maxX && minY <= maxY && minZ <= maxZ)) {
            throw new IllegalArgumentException("Bounds minimum must not exceed the maximum");
        }
        out.put(at, minX).put(at + 1, minY).put(at + 2, minZ).put(at + 3, 0.0f);
        out.put(at + 4, maxX).put(at + 5, maxY).put(at + 6, maxZ).put(at + 7, 0.0f);
    }

    public static int row(FloatBuffer table, int draw) {
        return ProjectionTablePacker.integer(table.get(Math.multiplyExact(draw, FLOATS_PER_DRAW)));
    }

    /** Writes indirect command {@code index} at absolute byte {@code index * COMMAND_BYTES}, little-endian as the device reads it. */
    public static void command(ByteBuffer out, int index, int indexCount, int firstIndex, int vertexOffset, int firstInstance) {
        if (indexCount < 0 || firstIndex < 0 || firstInstance < 0) {
            throw new IllegalArgumentException("Indirect command counts must not be negative");
        }
        int at = Math.multiplyExact(index, COMMAND_BYTES);
        if (at + COMMAND_BYTES > out.limit()) {
            throw new BufferOverflowException();
        }
        out.putInt(at, indexCount);
        out.putInt(at + 4, 1);
        out.putInt(at + 8, firstIndex);
        out.putInt(at + 12, vertexOffset);
        out.putInt(at + 16, firstInstance);
    }

    /** GLSL that declares the draw sampler and reads a sub-draw's row and mesh offset. */
    public static String glsl(String sampler) {
        return "uniform samplerBuffer " + sampler + ";\n" + reading("texelFetch(" + sampler + ", ", ")");
    }

    /** The accessors of {@link #glsl} reading texels through {@code fetch}, a GLSL function {@code vec4 fetch(int texel)}. */
    public static String glslReading(String fetch) {
        return reading(fetch + "(", ")");
    }

    /** GLSL reading a sub-draw's mesh-relative bounds through {@code fetch}, a function {@code vec4 fetch(int texel)}. */
    public static String glslBoundsReading(String fetch) {
        return "vec3 projectionDrawBoundsMin(int draw) { return " + fetch + "(draw * " + BOUNDS_TEXELS_PER_DRAW + ").xyz; }\n"
            + "vec3 projectionDrawBoundsMax(int draw) { return " + fetch + "(draw * " + BOUNDS_TEXELS_PER_DRAW + " + 1).xyz; }\n";
    }

    private static String reading(String fetchOpen, String fetchClose) {
        return "int projectionDrawRow(int draw) { return int(" + fetchOpen + "draw" + fetchClose + ".x); }\n"
            + "vec3 projectionDrawOffset(int draw) { return " + fetchOpen + "draw" + fetchClose + ".yzw; }\n";
    }
}
