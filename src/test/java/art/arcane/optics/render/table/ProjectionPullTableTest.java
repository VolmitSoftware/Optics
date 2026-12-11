package art.arcane.optics.render.table;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.BufferOverflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

/** Locating the sub-draw and mesh vertex of each vertex of a pulled draw. */
final class ProjectionPullTableTest {
    @Test
    void everyVertexOfARunFindsItsSubDrawAndLocalIndex() {
        Random random = new Random(7L);
        for (int trial = 0; trial < 200; trial++) {
            int first = random.nextInt(5);
            int count = 1 + random.nextInt(40);
            int[] counts = new int[first + count];
            int[] starts = new int[first + count];
            int total = 0;
            for (int draw = first; draw < first + count; draw++) {
                counts[draw] = random.nextInt(4) == 0 ? 0 : 6 * (1 + random.nextInt(20));
                starts[draw] = total;
                total += counts[draw];
            }
            for (int vertex = 0; vertex < total; vertex++) {
                int draw = ProjectionPullTable.locate(starts, first, count, vertex);
                assertTrue(draw >= first && draw < first + count);
                assertTrue(starts[draw] <= vertex && vertex < starts[draw] + counts[draw], "vertex " + vertex + " in draw " + draw);
            }
        }
    }

    @Test
    void quadVerticesFollowTheSharedQuadPattern() {
        List<Integer> expected = new ArrayList<>();
        for (int quad = 0; quad < 3; quad++) {
            int vertex = quad * 4;
            expected.addAll(List.of(vertex, vertex + 1, vertex + 2, vertex + 2, vertex + 3, vertex));
        }
        List<Integer> pulled = new ArrayList<>();
        for (int local = 0; local < expected.size(); local++) {
            pulled.add(ProjectionPullTable.quadVertex(local));
        }
        assertEquals(expected, pulled);
    }

    @Test
    void entriesAreFourLittleEndianIntegersPerSubDraw() {
        ByteBuffer out = ByteBuffer.allocate((int) ProjectionPullTable.bytes(2)).order(ByteOrder.LITTLE_ENDIAN);
        ProjectionPullTable.write(out, 1, 36, 1024, 600, 9);
        assertEquals(36, out.getInt(16));
        assertEquals(1024, out.getInt(20));
        assertEquals(600, out.getInt(24));
        assertEquals(9, out.getInt(28));
        assertThrows(BufferOverflowException.class, () -> ProjectionPullTable.write(out, 2, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> ProjectionPullTable.write(out, 0, -1, 0, 0, 0));
    }

    @Test
    void glslDeclaresTheTablesAndMirrorsTheLookup() {
        String glsl = ProjectionPullTable.glsl("Pulls", "ShortIndices", "IntIndices");
        assertTrue(glsl.contains("uniform usamplerBuffer Pulls;"));
        assertTrue(glsl.contains("uniform usamplerBuffer ShortIndices;"));
        assertTrue(glsl.contains("uniform usamplerBuffer IntIndices;"));
        assertTrue(glsl.contains("int pulledVertex(ivec4 run, int vertex, out int instance)"));
    }
}
