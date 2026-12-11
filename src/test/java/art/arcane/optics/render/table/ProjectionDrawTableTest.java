package art.arcane.optics.render.table;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.BufferOverflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import org.junit.jupiter.api.Test;

final class ProjectionDrawTableTest {
    @Test
    void subDrawsHoldTheirRowAndOffsetExactly() {
        FloatBuffer table = FloatBuffer.allocate(3 * ProjectionDrawTable.FLOATS_PER_DRAW);
        ProjectionDrawTable.write(table, 0, 0, -0.0f, 1.5f, Float.MIN_VALUE);
        ProjectionDrawTable.write(table, 2, 1 << 24, -4096.125f, 16.0f, 7.0E-8f);
        assertEquals(0, ProjectionDrawTable.row(table, 0));
        assertEquals(1 << 24, ProjectionDrawTable.row(table, 2));
        assertEquals(-4096.125f, table.get(2 * ProjectionDrawTable.FLOATS_PER_DRAW + 1));
        assertEquals(7.0E-8f, table.get(2 * ProjectionDrawTable.FLOATS_PER_DRAW + 3));
        assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits(table.get(1)));
    }

    @Test
    void rowsBeyondExactFloatsAreRefused() {
        FloatBuffer table = FloatBuffer.allocate(ProjectionDrawTable.FLOATS_PER_DRAW);
        assertThrows(IllegalArgumentException.class, () -> ProjectionDrawTable.write(table, 0, (1 << 24) + 1, 0.0f, 0.0f, 0.0f));
        assertThrows(BufferOverflowException.class, () -> ProjectionDrawTable.write(table, 1, 0, 0.0f, 0.0f, 0.0f));
    }

    @Test
    void commandsUseTheIndexedIndirectLayout() {
        ByteBuffer commands = ByteBuffer.allocate(2 * ProjectionDrawTable.COMMAND_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        ProjectionDrawTable.command(commands, 1, 36, 12, -8, 5);
        assertEquals(36, commands.getInt(20));
        assertEquals(1, commands.getInt(24));
        assertEquals(12, commands.getInt(28));
        assertEquals(-8, commands.getInt(32));
        assertEquals(5, commands.getInt(36));
        assertThrows(BufferOverflowException.class, () -> ProjectionDrawTable.command(commands, 2, 1, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> ProjectionDrawTable.command(commands, 0, -1, 0, 0, 0));
    }

    @Test
    void boundsHoldBothCornersPerDraw() {
        FloatBuffer bounds = FloatBuffer.allocate(2 * ProjectionDrawTable.BOUNDS_FLOATS_PER_DRAW);
        ProjectionDrawTable.writeBounds(bounds, 1, -1.0f, -1.0f, -1.0f, 17.0f, 17.0f, 17.0f);
        assertEquals(-1.0f, bounds.get(ProjectionDrawTable.BOUNDS_FLOATS_PER_DRAW));
        assertEquals(17.0f, bounds.get(ProjectionDrawTable.BOUNDS_FLOATS_PER_DRAW + 4));
        assertThrows(BufferOverflowException.class, () -> ProjectionDrawTable.writeBounds(bounds, 2, 0, 0, 0, 1, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> ProjectionDrawTable.writeBounds(bounds, 0, 2, 0, 0, 1, 1, 1));
        String glsl = ProjectionDrawTable.glslBoundsReading("frameBoundsTexel");
        assertTrue(glsl.contains("vec3 projectionDrawBoundsMin(int draw) { return frameBoundsTexel(draw * 2).xyz; }"));
        assertTrue(glsl.contains("vec3 projectionDrawBoundsMax(int draw) { return frameBoundsTexel(draw * 2 + 1).xyz; }"));
    }

    @Test
    void sizesFollowTheCounts() {
        assertEquals(0L, ProjectionDrawTable.bytes(0));
        assertEquals(16L * 1000, ProjectionDrawTable.bytes(1000));
        assertEquals(20L * 1000, ProjectionDrawTable.commandBytes(1000));
        assertThrows(IllegalArgumentException.class, () -> ProjectionDrawTable.bytes(-1));
    }

    @Test
    void glslReadsRowAndOffset() {
        String glsl = ProjectionDrawTable.glsl("ProjectionDraws");
        assertTrue(glsl.contains("uniform samplerBuffer ProjectionDraws;\n"));
        assertTrue(glsl.contains("int projectionDrawRow(int draw) { return int(texelFetch(ProjectionDraws, draw).x); }"));
        assertTrue(glsl.contains("vec3 projectionDrawOffset(int draw) { return texelFetch(ProjectionDraws, draw).yzw; }"));
    }
}
