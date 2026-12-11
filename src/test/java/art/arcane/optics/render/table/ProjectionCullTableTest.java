package art.arcane.optics.render.table;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.BufferOverflowException;
import java.nio.FloatBuffer;
import java.util.SplittableRandom;

import org.junit.jupiter.api.Test;

/**
 * Bounds tested against a row's planes must never drop a box the CPU frustum keeps. The CPU side here is the frustum
 * intersection test the renderer culls with (planes normalized in float, the farthest corner along each normal compared
 * with the plane), run on boxes placed as the renderer places sections: a double world position minus a double camera,
 * rounded to float. The device side builds the same box from a float offset plus mesh-relative bounds.
 */
final class ProjectionCullTableTest {
    private static final int FRUSTA = 400;
    private static final int BOXES = 400;

    @Test
    void planesNeverDropABoxTheCpuFrustumKeeps() {
        SplittableRandom random = new SplittableRandom(0x5EC7105L);
        long kept = 0L;
        long falseKeeps = 0L;
        long total = 0L;
        for (int frustum = 0; frustum < FRUSTA; frustum++) {
            float[] matrix = frustum(random);
            float[] planes = new float[ProjectionCullTable.ROW_FLOATS];
            ProjectionCullTable.planes(matrix, planes);
            double cameraX = random.nextDouble(-30_000_000.0, 30_000_000.0);
            double cameraY = random.nextDouble(-64.0, 320.0);
            double cameraZ = random.nextDouble(-30_000_000.0, 30_000_000.0);
            for (int box = 0; box < BOXES; box++) {
                int sectionX = (int) Math.floor(cameraX / 16.0) + random.nextInt(-40, 41);
                int sectionY = (int) Math.floor(cameraY / 16.0) + random.nextInt(-12, 13);
                int sectionZ = (int) Math.floor(cameraZ / 16.0) + random.nextInt(-40, 41);
                double x = sectionX << 4;
                double y = sectionY << 4;
                double z = sectionZ << 4;
                boolean cpu = cpuVisible(matrix, (float) (x - 1 - cameraX), (float) (y - 1 - cameraY), (float) (z - 1 - cameraZ),
                    (float) (x + 17 - cameraX), (float) (y + 17 - cameraY), (float) (z + 17 - cameraZ));
                float offsetX = (float) (x - cameraX);
                float offsetY = (float) (y - cameraY);
                float offsetZ = (float) (z - cameraZ);
                boolean device = ProjectionCullTable.keeps(planes, offsetX + -1.0f, offsetY + -1.0f, offsetZ + -1.0f, offsetX + 17.0f,
                    offsetY + 17.0f, offsetZ + 17.0f);
                if (cpu) {
                    assertTrue(device, "dropped a box the CPU keeps: frustum " + frustum + " box " + box);
                    kept++;
                } else if (device) {
                    falseKeeps++;
                }
                total++;
            }
        }
        assertTrue(kept > 1000L, "too few visible boxes to mean anything: " + kept + " of " + total);
        assertTrue(falseKeeps * 50L < kept, "false keeps " + falseKeeps + " against " + kept + " kept");
    }

    @Test
    void planesNeverDropABoxTheCpuFrustumKeepsAtArbitraryBoxes() {
        SplittableRandom random = new SplittableRandom(42L);
        for (int frustum = 0; frustum < FRUSTA; frustum++) {
            float[] matrix = frustum(random);
            float[] planes = new float[ProjectionCullTable.ROW_FLOATS];
            ProjectionCullTable.planes(matrix, planes);
            for (int box = 0; box < BOXES; box++) {
                float scale = (float) Math.pow(10.0, random.nextDouble(-2.0, 4.0));
                float minX = (float) random.nextDouble(-1.0, 1.0) * scale;
                float minY = (float) random.nextDouble(-1.0, 1.0) * scale;
                float minZ = (float) random.nextDouble(-1.0, 1.0) * scale;
                float maxX = minX + (float) random.nextDouble(0.0, 1.0) * scale;
                float maxY = minY + (float) random.nextDouble(0.0, 1.0) * scale;
                float maxZ = minZ + (float) random.nextDouble(0.0, 1.0) * scale;
                if (cpuVisible(matrix, minX, minY, minZ, maxX, maxY, maxZ)) {
                    assertTrue(ProjectionCullTable.keeps(planes, minX, minY, minZ, maxX, maxY, maxZ));
                }
            }
        }
    }

    @Test
    void boxesBehindTheCameraOrFarOffAxisAreDropped() {
        float[] matrix = multiply(perspective(70.0f, 16.0f / 9.0f, 0.05f, 512.0f), identity());
        float[] planes = new float[ProjectionCullTable.ROW_FLOATS];
        ProjectionCullTable.planes(matrix, planes);
        assertTrue(ProjectionCullTable.keeps(planes, -1.0f, -1.0f, -20.0f, 1.0f, 1.0f, -10.0f));
        assertFalse(ProjectionCullTable.keeps(planes, -1.0f, -1.0f, 10.0f, 1.0f, 1.0f, 20.0f));
        assertFalse(ProjectionCullTable.keeps(planes, 200.0f, -1.0f, -20.0f, 210.0f, 1.0f, -10.0f));
        assertFalse(ProjectionCullTable.keeps(planes, -1.0f, -1.0f, -900.0f, 1.0f, 1.0f, -800.0f));
        float[] all = new float[ProjectionCullTable.ROW_FLOATS];
        ProjectionCullTable.keepAll(all);
        assertTrue(ProjectionCullTable.keeps(all, 1.0e6f, 1.0e6f, 1.0e6f, 2.0e6f, 2.0e6f, 2.0e6f));
    }

    @Test
    void rowsWriteSixPlanesAndTheGlslMirrorsTheTest() {
        float[] planes = new float[ProjectionCullTable.ROW_FLOATS];
        for (int index = 0; index < planes.length; index++) {
            planes[index] = index;
        }
        FloatBuffer out = FloatBuffer.allocate(2 * ProjectionCullTable.ROW_FLOATS);
        ProjectionCullTable.write(out, 1, planes);
        assertEquals(23.0f, out.get(2 * ProjectionCullTable.ROW_FLOATS - 1));
        assertEquals(0.0f, out.get(ProjectionCullTable.ROW_FLOATS - 1));
        assertThrows(BufferOverflowException.class, () -> ProjectionCullTable.write(out, 2, planes));
        assertThrows(IllegalArgumentException.class, () -> ProjectionCullTable.planes(new float[15], planes));
        assertEquals(ProjectionCullTable.ROW_FLOATS * 4L * 3, ProjectionCullTable.bytes(3));
        String glsl = ProjectionCullTable.glslReading("frameCullTexel");
        assertTrue(glsl.contains("bool projectionCullKeeps(int row, vec3 lo, vec3 hi)"));
        assertTrue(glsl.contains("frameCullTexel(row * 6 + plane)"));
        assertTrue(glsl.contains("mix(lo, hi, step(0.0, p.xyz))"));
        assertTrue(glsl.contains(Float.toString(ProjectionCullTable.MARGIN)));
    }

    /** A perspective projection, cropped to a random window of the screen as an aperture's frustum is, times a random view rotation. */
    private static float[] frustum(SplittableRandom random) {
        float[] projection = perspective((float) random.nextDouble(30.0, 110.0), (float) random.nextDouble(0.5, 2.5),
            (float) random.nextDouble(0.01, 0.2), (float) random.nextDouble(64.0, 1024.0));
        float left = (float) random.nextDouble(0.0, 0.9);
        float right = left + (float) random.nextDouble(0.05, 1.0 - left);
        float bottom = (float) random.nextDouble(0.0, 0.9);
        float top = bottom + (float) random.nextDouble(0.05, 1.0 - bottom);
        float[] crop = identity();
        crop[0] = 1.0f / (right - left);
        crop[5] = 1.0f / (top - bottom);
        crop[12] = (1.0f - right - left) / (right - left);
        crop[13] = (1.0f - top - bottom) / (top - bottom);
        float[] view = rotation((float) random.nextDouble(-Math.PI, Math.PI), (float) random.nextDouble(-1.5, 1.5),
            (float) random.nextDouble(-0.3, 0.3));
        return multiply(multiply(crop, projection), view);
    }

    /** The CPU frustum test: planes extracted and normalized in float, then the far corner compared with each plane. */
    private static boolean cpuVisible(float[] m, float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        for (int axis = 0; axis < 3; axis++) {
            for (float sign : new float[] {1.0f, -1.0f}) {
                float x = m[3] + sign * m[axis];
                float y = m[7] + sign * m[4 + axis];
                float z = m[11] + sign * m[8 + axis];
                float w = m[15] + sign * m[12 + axis];
                float inverse = 1.0f / (float) Math.sqrt(x * x + y * y + z * z);
                x *= inverse;
                y *= inverse;
                z *= inverse;
                w *= inverse;
                if (x * (x < 0 ? minX : maxX) + y * (y < 0 ? minY : maxY) + z * (z < 0 ? minZ : maxZ) < -w) {
                    return false;
                }
            }
        }
        return true;
    }

    private static float[] identity() {
        float[] m = new float[16];
        m[0] = 1.0f;
        m[5] = 1.0f;
        m[10] = 1.0f;
        m[15] = 1.0f;
        return m;
    }

    private static float[] perspective(float fovDegrees, float aspect, float near, float far) {
        float f = 1.0f / (float) Math.tan(Math.toRadians(fovDegrees) / 2.0);
        float[] m = new float[16];
        m[0] = f / aspect;
        m[5] = f;
        m[10] = (far + near) / (near - far);
        m[11] = -1.0f;
        m[14] = 2.0f * far * near / (near - far);
        return m;
    }

    private static float[] rotation(float yaw, float pitch, float roll) {
        return multiply(multiply(axis(2, roll), axis(0, pitch)), axis(1, yaw));
    }

    private static float[] axis(int axis, float angle) {
        float[] m = identity();
        float c = (float) Math.cos(angle);
        float s = (float) Math.sin(angle);
        int a = (axis + 1) % 3;
        int b = (axis + 2) % 3;
        m[a * 4 + a] = c;
        m[b * 4 + b] = c;
        m[a * 4 + b] = s;
        m[b * 4 + a] = -s;
        return m;
    }

    /** Column-major {@code a * b}. */
    private static float[] multiply(float[] a, float[] b) {
        float[] m = new float[16];
        for (int column = 0; column < 4; column++) {
            for (int row = 0; row < 4; row++) {
                float sum = 0.0f;
                for (int k = 0; k < 4; k++) {
                    sum += a[k * 4 + row] * b[column * 4 + k];
                }
                m[column * 4 + row] = sum;
            }
        }
        return m;
    }
}
