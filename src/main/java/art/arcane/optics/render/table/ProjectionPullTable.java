package art.arcane.optics.render.table;

import java.nio.BufferOverflowException;
import java.nio.ByteBuffer;

/**
 * The sub-draws of merged draws on devices without indirect multi-draws. A run of sub-draws becomes one draw of all
 * their indices back to back; each vertex finds its sub-draw by searching the runs' start positions, then reads its
 * mesh vertex from the shared quad pattern or from an index arena and its attributes from the vertex arena. One
 * RGBA32 unsigned texel per sub-draw: its first vertex within the run, its base vertex in the vertex arena, its first
 * index in its index arena and the value an instanced draw would carry as its first instance.
 */
public final class ProjectionPullTable {
    public static final int BYTES_PER_DRAW = 16;
    /** Index source of a run: the shared quad pattern, the short index arena or the int index arena. */
    public static final int QUADS = 0;
    public static final int SHORT_INDICES = 1;
    public static final int INT_INDICES = 2;

    private ProjectionPullTable() {
    }

    public static long bytes(int draws) {
        if (draws < 0) {
            throw new IllegalArgumentException("Draw count must not be negative: " + draws);
        }
        return (long) draws * BYTES_PER_DRAW;
    }

    /** Writes sub-draw {@code draw}'s entry at byte {@code draw * BYTES_PER_DRAW}, little-endian as the device reads it. */
    public static void write(ByteBuffer out, int draw, int start, int baseVertex, int firstIndex, int instance) {
        if (start < 0 || baseVertex < 0 || firstIndex < 0 || instance < 0) {
            throw new IllegalArgumentException("Pull entries must not be negative");
        }
        int at = Math.multiplyExact(draw, BYTES_PER_DRAW);
        if (at + BYTES_PER_DRAW > out.limit()) {
            throw new BufferOverflowException();
        }
        out.putInt(at, start);
        out.putInt(at + 4, baseVertex);
        out.putInt(at + 8, firstIndex);
        out.putInt(at + 12, instance);
    }

    /**
     * The sub-draw of the run {@code first..first+count-1} that vertex {@code vertex} of the run's draw belongs to: the
     * last one starting at or before it, so sub-draws without vertices are passed over.
     */
    public static int locate(int[] starts, int first, int count, int vertex) {
        int low = first;
        int high = first + count - 1;
        while (low < high) {
            int middle = (low + high + 1) >>> 1;
            if (starts[middle] <= vertex) {
                low = middle;
            } else {
                high = middle - 1;
            }
        }
        return low;
    }

    /** The mesh vertex of index {@code local} of a mesh drawn through the shared quad pattern 0, 1, 2, 2, 3, 0. */
    public static int quadVertex(int local) {
        int corner = local % 6;
        return (local / 6) * 4 + (corner < 3 ? corner : (corner - 1) % 4);
    }

    /**
     * GLSL that declares the pull table and the two index arenas and finds a vertex's mesh vertex in the vertex arena.
     * {@code run} is (first sub-draw, sub-draw count, index source, unused); {@code instance} receives the sub-draw's
     * instance value.
     */
    public static String glsl(String pulls, String shortIndices, String intIndices) {
        return "uniform usamplerBuffer " + pulls + ";\n"
            + "uniform usamplerBuffer " + shortIndices + ";\n"
            + "uniform usamplerBuffer " + intIndices + ";\n"
            + "int pulledVertex(ivec4 run, int vertex, out int instance) {\n"
            + "    int low = run.x;\n"
            + "    int high = run.x + run.y - 1;\n"
            + "    while (low < high) {\n"
            + "        int middle = (low + high + 1) >> 1;\n"
            + "        if (int(texelFetch(" + pulls + ", middle).x) <= vertex) low = middle; else high = middle - 1;\n"
            + "    }\n"
            + "    uvec4 entry = texelFetch(" + pulls + ", low);\n"
            + "    int local = vertex - int(entry.x);\n"
            + "    int index;\n"
            + "    if (run.z == " + QUADS + ") {\n"
            + "        int corner = local % 6;\n"
            + "        index = (local / 6) * 4 + (corner < 3 ? corner : (corner - 1) % 4);\n"
            + "    } else if (run.z == " + SHORT_INDICES + ") {\n"
            + "        index = int(texelFetch(" + shortIndices + ", int(entry.z) + local).x);\n"
            + "    } else {\n"
            + "        index = int(texelFetch(" + intIndices + ", int(entry.z) + local).x);\n"
            + "    }\n"
            + "    instance = int(entry.w);\n"
            + "    return int(entry.y) + index;\n"
            + "}\n";
    }
}
