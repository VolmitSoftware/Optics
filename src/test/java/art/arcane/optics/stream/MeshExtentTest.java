package art.arcane.optics.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.client.MeshPlan;
import art.arcane.optics.frame.AxisPermutation;
import art.arcane.optics.frame.OpticTransform;
import art.arcane.optics.math.BlockBox;
import art.arcane.optics.math.Face;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.shape.ShapeDescriptor;

final class MeshExtentTest {
    @Test
    void verticalExtentMatchesTheCellsTheCaptureSamplesInsideTheSource() {
        List<OpticTransform> transforms = List.of(OpticTransform.IDENTITY,
            OpticTransform.translation(4.0D, 80.0D, -9.0D),
            OpticTransform.translation(0.5D, -37.5D, 0.5D),
            OpticTransform.of(AxisPermutation.of(Face.U, Face.W, Face.S), 3.0D, 10.0D, 0.0D),
            OpticTransform.of(AxisPermutation.of(Face.D, Face.E, Face.S), 0.5D, 10.5D, -2.0D),
            OpticTransform.of(AxisPermutation.of(Face.E, Face.N, Face.U), 0.0D, -6.0D, 12.0D),
            OpticTransform.of(AxisPermutation.of(Face.E, Face.D, Face.S), 0.0D, 255.0D, 0.0D));
        for (OpticTransform viewToSource : transforms) {
            MeshPlan.Extent extent = MeshPlan.Extent.vertical(viewToSource, -64, 320);
            assertTrue(extent.axis() >= 0, viewToSource.toString());
            for (int coordinate = -800; coordinate <= 800; coordinate++) {
                double[] source = new double[3];
                viewToSource.snappedPointInto(extent.axis() == 0 ? coordinate + 0.5D : 0.5D, extent.axis() == 1 ? coordinate + 0.5D : 0.5D,
                    extent.axis() == 2 ? coordinate + 0.5D : 0.5D, source);
                int y = (int) Math.floor(source[1]);
                boolean inside = y >= -64 && y < 320;
                assertEquals(inside, coordinate >= extent.min() && coordinate < extent.max(), viewToSource + " at " + coordinate);
            }
            assertEquals(384, extent.max() - extent.min());
        }
        assertEquals(MeshPlan.Extent.NONE, MeshPlan.Extent.vertical(OpticTransform.IDENTITY, 5, 5));
    }

    @Test
    void clampedPlansStayInsideTheExtentAndShrinkTheirCapacity() {
        ApertureDescriptor geometry = new ApertureDescriptor(-17, 63, -33, Face.N.ordinal(), true,
            0, false, 3, 4, new long[] {(1L << 12) - 1}, ShapeDescriptor.FULL, 0, 0.75F, 1, 192,
            0, 0, 0, 0, 0, 0, 0, 0.0D, 0, 1, List.of());
        MeshPlan.Extent extent = MeshPlan.Extent.vertical(OpticTransform.IDENTITY, -64, 128);
        BlockBox full = MeshPlan.bounds(geometry);
        BlockBox clamped = MeshPlan.bounds(geometry, extent);
        assertEquals(-64, clamped.minY());
        assertEquals(127, clamped.minY() + clamped.sizeY() - 1);
        assertEquals(full.minX(), clamped.minX());
        assertEquals(full.sizeZ(), clamped.sizeZ());
        assertTrue(MeshPlan.capacity(clamped) < MeshPlan.capacity(full));
        Vec3d eye = new Vec3d(-15.5D, 65.0D, -28.0D);
        List<MeshPlan.Section> plan = MeshPlan.visible(geometry, clamped, eye);
        Set<MeshPlan.Coordinate> planned = new HashSet<>();
        for (MeshPlan.Section section : plan) {
            assertTrue(section.y() >= -4 && section.y() <= 7, section.toString());
            planned.add(section.coordinate());
        }
        for (MeshPlan.Section section : MeshPlan.visible(geometry, eye)) {
            assertEquals(section.y() >= -4 && section.y() <= 7, planned.contains(section.coordinate()), section.toString());
        }
        assertTrue(planned.size() < MeshPlan.visible(geometry, eye).size());
        assertEquals(full, MeshPlan.bounds(geometry, MeshPlan.Extent.NONE));
        assertEquals(full, new MeshPlan.Extent(1, 4000, 4100).clamp(full));
    }
}
