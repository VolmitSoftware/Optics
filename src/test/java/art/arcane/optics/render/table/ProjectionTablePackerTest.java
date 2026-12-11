package art.arcane.optics.render.table;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.BufferOverflowException;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

final class ProjectionTablePackerTest {
    @Test
    void packedRowsDecodeToTheSameRowsAndRepackBitExact() {
        Random random = new Random(0x7AB1EL);
        List<ProjectionRow> rows = randomTree(random, 300);
        FloatBuffer table = FloatBuffer.allocate(ProjectionTable.floats(rows.size()));
        ProjectionTablePacker.pack(rows, table);
        assertEquals(table.capacity(), table.position());
        List<ProjectionRow> decoded = new ArrayList<ProjectionRow>();
        for (int row = 0; row < rows.size(); row++) {
            decoded.add(ProjectionTablePacker.decode(table, row));
            assertEquals(rows.get(row), decoded.getLast(), "row " + row);
        }
        FloatBuffer repacked = FloatBuffer.allocate(table.capacity());
        ProjectionTablePacker.pack(decoded, repacked);
        for (int index = 0; index < table.capacity(); index++) {
            assertEquals(Float.floatToRawIntBits(table.get(index)), Float.floatToRawIntBits(repacked.get(index)), "float " + index);
        }
    }

    @Test
    void fieldsLandAtTheirTexelOffsets() {
        ProjectionRow row = new ProjectionRow(ProjectionTable.NO_PARENT, 0, 77, 5, ProjectionAffine.IDENTITY,
            ProjectionRow.Eye.of(1.0D, 2.0D, 3.0D), new ProjectionRow.Vector(0.0f, 0.0f, -1.0f, 4.5f),
            new ProjectionRow.Viewport(10, 20, 300, 400), ProjectionRow.DepthTransform.NEGATIVE_ONE_TO_ONE, ProjectionRow.Shade.VANILLA,
            ProjectionRow.Fog.NONE, ProjectionRow.Sky.NONE, new ProjectionRow.Feather(0.25f, 0.5f, 0.75f, 2.0f),
            new ProjectionRow.Vector(0.0f, 1.0f, 0.0f, -2.5f), new ProjectionRow.Vector(1.0f, 0.0f, 0.0f, 3.25f));
        FloatBuffer table = FloatBuffer.allocate(ProjectionTable.floats(2));
        ProjectionTablePacker.write(row, table, ProjectionTable.ROW_FLOATS);
        int base = ProjectionTable.ROW_FLOATS;
        assertEquals(-1.0f, table.get(base + ProjectionTexel.CLIP.offset() * 4 + 2));
        assertEquals(4.5f, table.get(base + ProjectionTexel.CLIP.offset() * 4 + 3));
        assertEquals(300.0f, table.get(base + ProjectionTexel.VIEWPORT.offset() * 4));
        assertEquals(400.0f, table.get(base + ProjectionTexel.VIEWPORT.offset() * 4 + 1));
        assertEquals(10.0f, table.get(base + ProjectionTexel.VIEWPORT.offset() * 4 + 2));
        assertEquals(20.0f, table.get(base + ProjectionTexel.VIEWPORT.offset() * 4 + 3));
        assertEquals(0.5f, table.get(base + ProjectionTexel.DEPTH_TRANSFORM.offset() * 4 + 1));
        assertEquals(2.0f, table.get(base + ProjectionTexel.FEATHER.offset() * 4 + 3));
        assertEquals(-1.0f, table.get(base + ProjectionTexel.LINKS.offset() * 4));
        assertEquals(0.0f, table.get(base + ProjectionTexel.LINKS.offset() * 4 + 1));
        assertEquals(5.0f, table.get(base + ProjectionTexel.LINKS.offset() * 4 + 2));
        assertEquals(77.0f, table.get(base + ProjectionTexel.LINKS.offset() * 4 + 3));
        assertEquals(1.0f, table.get(base + ProjectionTexel.FRAME.offset() * 4));
        assertEquals(1.0f, table.get(base + ProjectionTexel.FRAME.offset() * 4 + 5));
        assertEquals(1.0f, table.get(base + ProjectionTexel.FRAME.offset() * 4 + 10));
        assertEquals(1.0f, table.get(base + ProjectionTexel.DEPTH_TO_ROOT.offset() * 4 + 15));
        assertEquals(1.0f, table.get(base + ProjectionTexel.VIEW_CLIP.offset() * 4 + 1));
        assertEquals(-2.5f, table.get(base + ProjectionTexel.VIEW_CLIP.offset() * 4 + 3));
        assertEquals(1.0f, table.get(base + ProjectionTexel.APERTURE_CLIP.offset() * 4));
        assertEquals(3.25f, table.get(base + ProjectionTexel.APERTURE_CLIP.offset() * 4 + 3));
        assertEquals(0, table.position());
    }

    @Test
    void integersAtTheEdgeOfTheExactRangeRoundTrip() {
        int max = ProjectionTable.MAX_EXACT_INTEGER;
        for (int value : new int[] {-max, -max + 1, -1, 0, 1, max - 1, max}) {
            assertEquals(value, ProjectionTablePacker.integer(ProjectionTablePacker.integer(value)));
        }
        assertEquals(max - 1, (int) (float) (max - 1));
        assertEquals((float) max, (float) (max + 1));
        assertThrows(IllegalArgumentException.class, () -> ProjectionTablePacker.integer(max + 1));
        assertThrows(IllegalArgumentException.class, () -> ProjectionTablePacker.integer(-max - 1));
        assertThrows(IllegalArgumentException.class, () -> ProjectionTablePacker.integer(0.5f));
        assertThrows(IllegalArgumentException.class, () -> ProjectionTablePacker.integer(Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> ProjectionTablePacker.integer(2.0f * max));

        ProjectionRow edge = row(max - 1, 1, max, max);
        List<ProjectionRow> rows = new ArrayList<ProjectionRow>();
        rows.add(row(ProjectionTable.NO_PARENT, 0, -max, 0));
        rows.add(row(0, 1, max, max));
        FloatBuffer table = FloatBuffer.allocate(ProjectionTable.floats(2));
        ProjectionTablePacker.pack(rows, table);
        assertEquals(rows.get(1), ProjectionTablePacker.decode(table, 1));
        assertEquals(-max, ProjectionTablePacker.decode(table, 0).projectionId());
        assertEquals(max, edge.lightmapSlot());
        assertThrows(IllegalArgumentException.class, () -> row(0, 1, max + 1, 0));
        assertThrows(IllegalArgumentException.class, () -> row(0, 1, 0, max + 1));
    }

    @Test
    void packingWritesAtThePositionAndRejectsAShortBuffer() {
        List<ProjectionRow> rows = randomTree(new Random(9L), 5);
        FloatBuffer table = FloatBuffer.allocate(ProjectionTable.floats(rows.size()) + 7);
        table.position(7);
        ProjectionTablePacker.pack(rows, table);
        assertEquals(table.capacity(), table.position());
        FloatBuffer view = table.duplicate().position(7).slice();
        for (int row = 0; row < rows.size(); row++) {
            assertEquals(rows.get(row), ProjectionTablePacker.decode(view, row));
        }
        FloatBuffer shortTable = FloatBuffer.allocate(ProjectionTable.floats(rows.size()) - 1);
        assertThrows(BufferOverflowException.class, () -> ProjectionTablePacker.pack(rows, shortTable));
        assertEquals(0, shortTable.position());
    }

    @Test
    void rowsOutOfTableOrderAreRejected() {
        List<ProjectionRow> forward = List.of(row(ProjectionTable.NO_PARENT, 0, 1, 0), row(2, 1, 2, 0), row(0, 1, 3, 0));
        assertThrows(IllegalArgumentException.class, () -> ProjectionTablePacker.validate(forward));
        List<ProjectionRow> self = List.of(row(ProjectionTable.NO_PARENT, 0, 1, 0), row(1, 1, 2, 0));
        assertThrows(IllegalArgumentException.class, () -> ProjectionTablePacker.validate(self));
        List<ProjectionRow> skipped = List.of(row(ProjectionTable.NO_PARENT, 0, 1, 0), row(0, 2, 2, 0));
        assertThrows(IllegalArgumentException.class, () -> ProjectionTablePacker.validate(skipped));
        List<ProjectionRow> deepRoot = List.of(row(ProjectionTable.NO_PARENT, 1, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> ProjectionTablePacker.validate(deepRoot));
        ProjectionTablePacker.validate(List.of(row(ProjectionTable.NO_PARENT, 0, 1, 0), row(ProjectionTable.NO_PARENT, 0, 2, 0), row(1, 1, 3, 0)));
    }

    @Test
    void thousandsOfRowsPackIntoACallerSizedBuffer() {
        List<ProjectionRow> rows = randomTree(new Random(0xC0FFEEL), 5000);
        FloatBuffer table = FloatBuffer.allocate(ProjectionTable.floats(rows.size()));
        ProjectionTablePacker.pack(rows, table);
        assertEquals(rows.getLast(), ProjectionTablePacker.decode(table, rows.size() - 1));
        assertEquals(rows.get(2500), ProjectionTablePacker.decode(table, 2500));
    }

    static ProjectionRow row(int parent, int depth, int projectionId, int lightmapSlot) {
        return new ProjectionRow(parent, depth, projectionId, lightmapSlot, ProjectionAffine.IDENTITY, ProjectionRow.Eye.of(0.0D, 0.0D, 0.0D),
            ProjectionRow.Vector.ZERO, ProjectionRow.Viewport.EMPTY, ProjectionRow.DepthTransform.ZERO_TO_ONE, ProjectionRow.Shade.VANILLA,
            ProjectionRow.Fog.NONE, ProjectionRow.Sky.NONE, ProjectionRow.Feather.NONE, ProjectionRow.Vector.ZERO, ProjectionRow.Vector.ZERO);
    }

    static List<ProjectionRow> randomTree(Random random, int count) {
        List<ProjectionRow> rows = new ArrayList<ProjectionRow>(count);
        for (int index = 0; index < count; index++) {
            int parent = index == 0 ? ProjectionTable.NO_PARENT : random.nextInt(index);
            int depth = parent == ProjectionTable.NO_PARENT ? 0 : rows.get(parent).depth() + 1;
            rows.add(new ProjectionRow(parent, depth, random.nextInt(1 << 20), random.nextInt(4096), affine(random),
                ProjectionRow.Eye.of(coordinate(random), coordinate(random), coordinate(random)), vector(random),
                new ProjectionRow.Viewport(random.nextInt(4096), random.nextInt(4096), random.nextInt(4096), random.nextInt(4096)),
                new ProjectionRow.DepthTransform(random.nextFloat(), random.nextFloat(), matrix(random)),
                new ProjectionRow.Shade(random.nextInt(4), random.nextBoolean() ? -1.0f : 1.0f, random.nextInt(3), affine(random)),
                new ProjectionRow.Fog(vector(random), random.nextFloat() * 512.0f, random.nextFloat() * 512.0f, random.nextFloat() * 512.0f,
                    random.nextFloat() * 512.0f, random.nextFloat() * 512.0f, random.nextFloat() * 512.0f),
                new ProjectionRow.Sky(random.nextInt(3), random.nextFloat(), random.nextFloat(), random.nextFloat(), vector(random),
                    random.nextFloat() * 6.3f, random.nextFloat() * 6.3f, random.nextFloat() * 6.3f, random.nextInt(8), random.nextFloat(),
                    random.nextFloat(), random.nextFloat() * 40.0f, random.nextFloat() * 20.0f),
                new ProjectionRow.Feather(random.nextFloat(), random.nextFloat(), random.nextFloat(), random.nextFloat() * 4.0f),
                vector(random), vector(random)));
        }
        return rows;
    }

    private static double coordinate(Random random) {
        return (random.nextDouble() * 2.0D - 1.0D) * 30_000_000.0D;
    }

    private static ProjectionRow.Vector vector(Random random) {
        return new ProjectionRow.Vector((float) random.nextGaussian(), (float) random.nextGaussian(), (float) random.nextGaussian(),
            (float) random.nextGaussian() * 1000.0f);
    }

    private static ProjectionAffine affine(Random random) {
        float[] values = new float[ProjectionAffine.FLOATS];
        for (int index = 0; index < values.length; index++) {
            values[index] = (float) random.nextGaussian() * 64.0f;
        }
        return ProjectionAffine.of(values);
    }

    private static ProjectionMatrix matrix(Random random) {
        float[] values = new float[ProjectionMatrix.FLOATS];
        for (int index = 0; index < values.length; index++) {
            values[index] = (float) random.nextGaussian();
        }
        return ProjectionMatrix.of(values);
    }
}
