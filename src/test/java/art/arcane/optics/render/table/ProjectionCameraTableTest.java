package art.arcane.optics.render.table;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.BufferOverflowException;
import java.nio.FloatBuffer;
import java.util.List;

import org.junit.jupiter.api.Test;

final class ProjectionCameraTableTest {
    @Test
    void fieldsAreContiguousAndFillTheRow() {
        assertEquals(0, ProjectionCameraTable.PROJECTION);
        assertEquals(ProjectionCameraTable.PROJECTION + 4, ProjectionCameraTable.VIEW);
        assertEquals(ProjectionCameraTable.VIEW + 4, ProjectionCameraTable.APERTURE_PROJECTION);
        assertEquals(ProjectionCameraTable.APERTURE_PROJECTION + 4, ProjectionCameraTable.APERTURE_VIEW);
        assertEquals(ProjectionCameraTable.APERTURE_VIEW + 4, ProjectionCameraTable.SKY);
        assertEquals(ProjectionCameraTable.SKY + 1, ProjectionCameraTable.ROW_TEXELS);
        assertEquals(68, ProjectionCameraTable.ROW_FLOATS);
    }

    @Test
    void packedRowsDecodeToTheSameCameras() {
        List<ProjectionCameraTable.ProjectionCamera> cameras = List.of(camera(1.0f, 0, false), camera(-3.25f, 3, true),
            camera(Float.MIN_VALUE, 1 << 20, true));
        FloatBuffer table = FloatBuffer.allocate(ProjectionCameraTable.floats(cameras.size()));
        ProjectionCameraTable.pack(cameras, table);
        assertEquals(table.capacity(), table.position());
        for (int row = 0; row < cameras.size(); row++) {
            assertEquals(cameras.get(row), ProjectionCameraTable.decode(table, row));
        }
    }

    @Test
    void matricesAreStoredByColumns() {
        FloatBuffer table = FloatBuffer.allocate(ProjectionCameraTable.ROW_FLOATS);
        ProjectionCameraTable.write(camera(0.0f, 0, false), table, 0);
        assertEquals(1.0f, table.get(ProjectionCameraTable.VIEW * 4 + 1 * 4 + 2));
        assertEquals(-1.0f, table.get(ProjectionCameraTable.VIEW * 4 + 2 * 4 + 1));
    }

    @Test
    void packingRefusesATooSmallBuffer() {
        assertThrows(BufferOverflowException.class, () -> ProjectionCameraTable.pack(List.of(camera(0.0f, 0, false)),
            FloatBuffer.allocate(ProjectionCameraTable.ROW_FLOATS - 1)));
    }

    @Test
    void skyLayerMustBeANonNegativeExactInteger() {
        assertThrows(IllegalArgumentException.class, () -> camera(0.0f, (1 << 24) + 1, true));
        assertThrows(IllegalArgumentException.class, () -> camera(0.0f, -1, true));
    }

    @Test
    void glslReadsEveryFieldAtItsOffset() {
        String glsl = ProjectionCameraTable.glsl("ProjectionCameras");
        assertTrue(glsl.contains("uniform samplerBuffer ProjectionCameras;\n"));
        assertTrue(glsl.contains("#define PROJECTION_CAMERA_ROW_TEXELS 17\n"));
        assertTrue(glsl.contains("mat4 projectionContentProjection(int row) { return projectionCameraMatrix(row, 0); }"));
        assertTrue(glsl.contains("mat4 projectionContentView(int row) { return projectionCameraMatrix(row, 4); }"));
        assertTrue(glsl.contains("mat4 projectionApertureProjection(int row) { return projectionCameraMatrix(row, 8); }"));
        assertTrue(glsl.contains("mat4 projectionApertureView(int row) { return projectionCameraMatrix(row, 12); }"));
        assertTrue(glsl.contains("ivec4 projectionSky(int row) { return ivec4(projectionCameraTexel(row, 16)); }"));
    }

    private static ProjectionCameraTable.ProjectionCamera camera(float seed, int skyLayer, boolean sky) {
        return new ProjectionCameraTable.ProjectionCamera(matrix(seed), ProjectionMatrix.of(
            1.0f, 0.0f, 0.0f, 0.0f,
            0.0f, 0.0f, 1.0f, 0.0f,
            0.0f, -1.0f, 0.0f, 0.0f,
            0.0f, 0.0f, 0.0f, 1.0f), matrix(seed * 2.0f), matrix(seed - 1.0f), skyLayer, sky);
    }

    private static ProjectionMatrix matrix(float seed) {
        float[] values = new float[ProjectionMatrix.FLOATS];
        for (int index = 0; index < values.length; index++) {
            values[index] = seed * (index + 1) - index;
        }
        return ProjectionMatrix.of(values);
    }
}
