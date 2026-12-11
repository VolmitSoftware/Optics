package art.arcane.optics.render.table;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

final class ProjectionTableLayoutTest {
    @Test
    void texelsAreContiguousAndFillTheRow() {
        int next = 0;
        for (ProjectionTexel texel : ProjectionTexel.values()) {
            assertEquals(next, texel.offset(), texel.name());
            assertTrue(texel.texels() >= 1, texel.name());
            next += texel.texels();
        }
        assertEquals(next, ProjectionTable.ROW_TEXELS);
        assertEquals(27, ProjectionTable.ROW_TEXELS);
        assertEquals(108, ProjectionTable.ROW_FLOATS);
    }

    @Test
    void shapesMatchTheTexelsTheyRead() {
        for (ProjectionTexel texel : ProjectionTexel.values()) {
            int expected = switch (texel.shape()) {
                case VECTOR, INTEGERS -> 1;
                case AFFINE -> 3;
                case MATRIX -> 4;
            };
            assertEquals(expected, texel.texels(), texel.name());
        }
    }

    @Test
    void emittedGlslNamesEveryFieldAtItsOffset() {
        String glsl = ProjectionTable.glsl("ProjectionTable");
        assertTrue(glsl.contains("uniform samplerBuffer ProjectionTable;\n"));
        assertTrue(glsl.contains("#define PROJECTION_ROW_TEXELS " + ProjectionTable.ROW_TEXELS + "\n"));
        assertTrue(glsl.contains("#define PROJECTION_NO_PARENT -1\n"));
        assertTrue(glsl.contains("texelFetch(ProjectionTable, row * PROJECTION_ROW_TEXELS + offset)"));
        Set<String> accessors = new HashSet<String>();
        for (ProjectionTexel texel : ProjectionTexel.values()) {
            assertTrue(glsl.contains("#define " + texel.define() + " " + texel.offset() + "\n"), texel.name());
            String type = switch (texel.shape()) {
                case VECTOR -> "vec4 ";
                case AFFINE, MATRIX -> "mat4 ";
                case INTEGERS -> "ivec4 ";
            };
            assertTrue(glsl.contains(type + texel.accessor() + "(int row) {"), texel.accessor());
            for (int index = 1; index < texel.texels(); index++) {
                assertTrue(glsl.contains("projectionTexel(row, " + texel.define() + " + " + index + ")"), texel.name() + " texel " + index);
            }
            assertTrue(accessors.add(texel.accessor()), "duplicate accessor " + texel.accessor());
        }
        for (String links : new String[] {"projectionParent", "projectionDepth", "projectionLightmapSlot", "projectionId"}) {
            assertTrue(glsl.contains("int " + links + "(int row) { return projectionLinks(row)."), links);
        }
    }

    @Test
    void sizesScaleWithRowCountWithoutACap() {
        assertEquals(0, ProjectionTable.floats(0));
        for (int rows : new int[] {1, 4, 16, 64, 4096, 1_000_000}) {
            assertEquals(rows * 108, ProjectionTable.floats(rows));
            assertEquals(rows * 432L, ProjectionTable.bytes(rows));
            assertEquals(rows, ProjectionTable.rows(ProjectionTable.floats(rows)));
        }
        assertThrows(IllegalArgumentException.class, () -> ProjectionTable.floats(-1));
        assertThrows(ArithmeticException.class, () -> ProjectionTable.floats(Integer.MAX_VALUE));
    }
}
