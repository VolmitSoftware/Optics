package art.arcane.optics.render.table;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.frame.AxisPermutation;
import art.arcane.optics.frame.OpticTransform;
import art.arcane.optics.frame.Similarity;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.recursion.ClientRecursionPlanner;

final class ProjectionTablePropertyTest {
    private static final int SCENES = 200;

    @Test
    void randomTransformChainsComposeExactlyAsTheirSteps() {
        Random random = new Random(0xF4A3E5L);
        for (int scene = 0; scene < SCENES; scene++) {
            int steps = 1 + random.nextInt(12);
            OpticTransform chain = OpticTransform.IDENTITY;
            List<OpticTransform> parts = new ArrayList<OpticTransform>(steps);
            for (int step = 0; step < steps; step++) {
                OpticTransform part = OpticTransform.of(AxisPermutation.ofIndex(random.nextInt(48)), offset(random), offset(random), offset(random));
                parts.add(part);
                chain = chain.compose(part);
            }
            Similarity mesh = Similarity.of(OpticTransform.of(AxisPermutation.ofIndex(random.nextInt(48)), offset(random), offset(random),
                offset(random)), Math.scalb(1.0D, random.nextInt(7) - 3));
            Vec3d eye = new Vec3d(offset(random) * 1000.0D, random.nextDouble() * 384.0D - 64.0D, offset(random) * 1000.0D);
            ProjectionTableBuilder.ProjectionFrame frame = ProjectionTableBuilder.frame(chain, mesh, eye);
            double[] sequential = new double[3];
            double[] actual = new double[3];
            Vec3d meshEye = frame.eye().position();
            for (int sample = 0; sample < 8; sample++) {
                double dx = random.nextDouble() * 256.0D - 128.0D;
                double dy = random.nextDouble() * 256.0D - 128.0D;
                double dz = random.nextDouble() * 256.0D - 128.0D;
                mesh.pointInto(meshEye.x() + dx, meshEye.y() + dy, meshEye.z() + dz, sequential);
                for (int step = steps - 1; step >= 0; step--) {
                    parts.get(step).pointInto(sequential[0], sequential[1], sequential[2], sequential);
                }
                frame.affine().pointInto(dx, dy, dz, actual);
                assertEquals(sequential[0] - eye.x(), actual[0], ProjectionTableBuilderTest.TOLERANCE, "scene " + scene);
                assertEquals(sequential[1] - eye.y(), actual[1], ProjectionTableBuilderTest.TOLERANCE, "scene " + scene);
                assertEquals(sequential[2] - eye.z(), actual[2], ProjectionTableBuilderTest.TOLERANCE, "scene " + scene);
            }
        }
    }

    @Test
    void randomlyPlacedPlansKeepTableOrderFramesClipsAndRoundTrip() {
        Random random = new Random(0x0B71C5L);
        int planned = 0;
        for (int scene = 0; scene < SCENES; scene++) {
            OpticTransform placement = OpticTransform.of(AxisPermutation.ofIndex(random.nextInt(48)), offset(random) * 1000.0D,
                random.nextInt(256), offset(random) * 1000.0D);
            int levels = 1 + random.nextInt(5);
            ApertureDescriptor deepest = null;
            for (int level = levels; level >= 1; level--) {
                List<ApertureDescriptor> siblings = new ArrayList<ApertureDescriptor>();
                if (deepest != null) {
                    siblings.add(deepest);
                }
                for (int sibling = random.nextInt(3); sibling > 0; sibling--) {
                    siblings.add(ProjectionTableBuilderTest.descriptor(ProjectionTableBuilderTest.portal(-30 + random.nextInt(50),
                        -30 + random.nextInt(50), 2 * level + 1, 1 + random.nextInt(10), 1 + random.nextInt(10)).transformed(placement), false, levels));
                }
                deepest = ProjectionTableBuilderTest.descriptor(ProjectionTableBuilderTest.portal(-40, -40, 2 * level, 81, 81).transformed(placement),
                    false, levels).withNested(siblings);
            }
            ApertureDescriptor root = ProjectionTableBuilderTest.descriptor(ProjectionTableBuilderTest.portal(0, 0, 0, 2, 2).transformed(placement),
                false, levels).withNested(List.of(deepest));
            Vec3d eye = placement.point(new Vec3d(random.nextDouble() + 0.5D, random.nextDouble() + 0.5D, -1.0D - random.nextDouble() * 6.0D));
            List<ClientRecursionPlanner.NestedCone> cones = new ClientRecursionPlanner(levels + 1).plan(root, eye.x(), eye.y(), eye.z());
            planned += cones.size();
            List<ProjectionRow> rows = ProjectionTableBuilderTest.verified(root, eye, cones);
            double scale = Math.scalb(1.0D, random.nextInt(5) - 2);
            List<ProjectionRow> scaled = ProjectionTableBuilder.build(root, eye, cones, projection -> new ProjectionEnvironment(
                Similarity.of(OpticTransform.IDENTITY, scale), ProjectionRow.Viewport.EMPTY, ProjectionRow.DepthTransform.ZERO_TO_ONE,
                ProjectionRow.Shade.VANILLA, ProjectionRow.Fog.NONE, ProjectionRow.Sky.NONE, ProjectionRow.Feather.NONE, ProjectionRow.Vector.ZERO,
                projection.row(), projection.row()));
            for (int row = 0; row < rows.size(); row++) {
                assertEquals(rows.get(row).parent(), scaled.get(row).parent());
                assertEquals(rows.get(row).clip(), scaled.get(row).clip());
            }
            FloatBuffer table = FloatBuffer.allocate(ProjectionTable.floats(scaled.size()));
            ProjectionTablePacker.pack(scaled, table);
            for (int row = 0; row < scaled.size(); row++) {
                assertEquals(scaled.get(row), ProjectionTablePacker.decode(table, row));
            }
        }
        assertTrue(planned > SCENES, "the random plans must reach nested projections, planned " + planned);
    }

    private static double offset(Random random) {
        return Math.rint((random.nextDouble() * 2.0D - 1.0D) * 4096.0D) * 0.5D;
    }
}
