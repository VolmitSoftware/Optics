package art.arcane.optics.render.table;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.frame.AxisPermutation;
import art.arcane.optics.frame.Frame;
import art.arcane.optics.frame.OpticTransform;
import art.arcane.optics.frame.Similarity;
import art.arcane.optics.frame.ViewWindow;
import art.arcane.optics.math.Box;
import art.arcane.optics.math.Face;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.portal.PortalDefinition;
import art.arcane.optics.recursion.ClientRecursionPlanner;

/** The scenarios of {@code ClientRecursionPlannerVisibilityTest} and {@code ViewWindowTest}, checked as table rows. */
final class ProjectionTableBuilderTest {
    /** The tolerance {@code ViewWindowTest} maps destination eyes with. */
    static final double TOLERANCE = 0.00001D;
    static final ProjectionEnvironment.Source BLANK = projection -> ProjectionEnvironment.blank(projection.row(), projection.row() + 1);

    @Test
    void everyAxisPermutationKeepsTheChildRowAndItsFrame() {
        Vec3d eye = new Vec3d(0.5D, 0.5D, -3.0D);
        Vec3d interior = new Vec3d(0.5D, 0.5D, 6.5D);
        for (int index = 0; index < 48; index++) {
            OpticTransform transform = OpticTransform.of(AxisPermutation.ofIndex(index), 10.0D, 20.0D, 30.0D);
            ApertureDescriptor child = descriptor(portal(-10, -10, 5, 15, 21).transformed(transform), false, 0);
            ApertureDescriptor root = descriptor(portal(0, 0, 0, 1, 1).transformed(transform), false, 0).withNested(List.of(child));
            Vec3d mappedEye = transform.point(eye);
            List<ClientRecursionPlanner.NestedCone> cones = new ClientRecursionPlanner(2).plan(root, mappedEye.x(), mappedEye.y(), mappedEye.z());
            List<ProjectionRow> rows = verified(root, mappedEye, cones);
            assertEquals(2, rows.size(), transform.toString());
            assertLinks(rows.get(0), ProjectionTable.NO_PARENT, 0);
            assertLinks(rows.get(1), 0, 1);
            assertFrame(rows.get(1), cones.getFirst().transform(), Similarity.IDENTITY, mappedEye);
            Vec3d mappedInterior = transform.point(interior);
            assertTrue(clipValue(rows.get(1), mappedInterior, mappedEye) < 0.0D, transform.toString());
            assertTrue(clipValue(rows.get(0), mappedInterior, mappedEye) < 0.0D, transform.toString());
        }
    }

    @Test
    void largeWorldCoordinatesKeepFramesAndClipsExact() {
        ApertureDescriptor child = descriptor(portal(29_999_980, -10, -29_999_990, 15, 21), false, 0);
        ApertureDescriptor root = descriptor(portal(29_999_990, 0, -29_999_995, 1, 1), false, 0).withNested(List.of(child));
        Vec3d eye = new Vec3d(29_999_990.5D, 0.5D, -29_999_998.0D);
        List<ClientRecursionPlanner.NestedCone> cones = new ClientRecursionPlanner(2).plan(root, eye.x(), eye.y(), eye.z());
        List<ProjectionRow> rows = verified(root, eye, cones);
        assertEquals(2, rows.size());
        assertFrame(rows.get(1), cones.getFirst().transform(), Similarity.IDENTITY, eye);
        assertEquals(eye, rows.get(1).eye().position());
        assertTrue(clipValue(rows.get(1), new Vec3d(29_999_990.5D, 0.5D, -29_999_988.5D), eye) < 0.0D);
        assertEquals(3.5D, rows.get(0).clip().w(), TOLERANCE);
    }

    @Test
    void reflectedRootFramesReflectAndHandTheirChildTheSameFrame() {
        ApertureDescriptor child = descriptor(PortalDefinition.builder().facing(Face.S).origin(-10, -10, -5).size(15, 21).build(), false, 0);
        Vec3d eye = new Vec3d(0.5D, 0.5D, -3.0D);
        for (int turn = 0; turn < 4; turn++) {
            ApertureDescriptor root = descriptor(portal(0, 0, 0, 1, 1), true, turn).withNested(List.of(child));
            List<ClientRecursionPlanner.NestedCone> cones = new ClientRecursionPlanner(2).plan(root, eye.x(), eye.y(), eye.z());
            List<ProjectionRow> rows = verified(root, eye, cones);
            assertEquals(2, rows.size(), "mirror turn " + turn);
            assertEquals(root.mirrorTransform(), ProjectionTableBuilder.contentToRoot(root, OpticTransform.IDENTITY));
            assertEquals(cones.getFirst().transform(), ProjectionTableBuilder.contentToRoot(root, OpticTransform.IDENTITY));
            assertFrame(rows.get(0), root.mirrorTransform(), Similarity.IDENTITY, eye);
            assertFrame(rows.get(1), cones.getFirst().transform(), Similarity.IDENTITY, eye);
            assertTrue(rows.get(0).frame().determinant() < 0.0D, "mirror turn " + turn);
            assertTrue(rows.get(1).frame().determinant() < 0.0D, "mirror turn " + turn);
            Vec3d interior = cones.getFirst().transform().point(new Vec3d(0.5D, 0.5D, -4.5D));
            assertTrue(clipValue(rows.get(0), interior, eye) < 0.0D, "mirror turn " + turn);
        }
    }

    @Test
    void deeperWindowsChainParentsAndDepths() {
        ApertureDescriptor grandchild = descriptor(portal(-10, -10, 10, 15, 21), false, 0);
        ApertureDescriptor child = descriptor(portal(-10, -10, 5, 15, 21), false, 0).withNested(List.of(grandchild));
        ApertureDescriptor root = descriptor(portal(0, 0, 0, 1, 1), false, 0).withNested(List.of(child));
        Vec3d eye = new Vec3d(0.5D, 0.5D, -3.0D);
        List<ClientRecursionPlanner.NestedCone> cones = new ClientRecursionPlanner(2).plan(root, eye.x(), eye.y(), eye.z());
        List<ProjectionRow> rows = verified(root, eye, cones);
        assertEquals(3, rows.size());
        assertLinks(rows.get(0), ProjectionTable.NO_PARENT, 0);
        assertLinks(rows.get(1), 0, 1);
        assertLinks(rows.get(2), 1, 2);
        assertEquals(List.of(root, child), cones.get(1).ancestors());
        assertTrue(clipValue(rows.get(2), new Vec3d(0.5D, 0.5D, 12.0D), eye) < 0.0D);
        assertTrue(clipValue(rows.get(2), new Vec3d(0.5D, 0.5D, 8.0D), eye) > 0.0D);
    }

    @Test
    void reflectedChildrenComposeTheirReflectionIntoTheContentFrame() {
        ApertureDescriptor reflected = descriptor(PortalDefinition.builder().facing(Face.S).origin(-20, -20, 1).size(41, 41).build(), false, 0);
        ApertureDescriptor mirror = descriptor(portal(-10, -10, 5, 21, 21), true, 1).withNested(List.of(reflected));
        ApertureDescriptor root = descriptor(portal(-2, -2, 0, 5, 5), false, 0).withNested(List.of(mirror));
        Vec3d eye = new Vec3d(0.5D, 0.5D, -3.0D);
        List<ClientRecursionPlanner.NestedCone> cones = new ClientRecursionPlanner(3).plan(root, eye.x(), eye.y(), eye.z());
        List<ProjectionRow> rows = verified(root, eye, cones);
        assertEquals(cones.size() + 1, rows.size());
        assertEquals(3, rows.size());
        OpticTransform mirrorContent = cones.getFirst().transform().compose(mirror.mirrorTransform());
        assertFrame(rows.get(1), mirrorContent, Similarity.IDENTITY, eye);
        assertTrue(rows.get(1).frame().determinant() < 0.0D);
        assertEquals(mirrorContent, cones.get(1).transform());
        assertLinks(rows.get(2), 1, 2);
    }

    @Test
    void rowsAreOrderedByLevelAndKeepPlanOrderWithinALevel() {
        ApertureDescriptor innerA = descriptor(portal(2, 2, 8, 5, 5), false, 0);
        ApertureDescriptor a = descriptor(portal(1, 1, 5, 8, 18), false, 0).withNested(List.of(innerA));
        ApertureDescriptor b = descriptor(portal(11, 1, 5, 8, 18), false, 0);
        ApertureDescriptor root = descriptor(portal(0, 0, 0, 20, 20), false, 0).withNested(List.of(a, b));
        Vec3d eye = new Vec3d(10.0D, 10.0D, -10.0D);
        List<ClientRecursionPlanner.NestedCone> cones = new ClientRecursionPlanner(2).plan(root, eye.x(), eye.y(), eye.z());
        assertEquals(3, cones.size());
        assertSame(a, cones.get(0).geometry());
        assertSame(innerA, cones.get(1).geometry());
        assertSame(b, cones.get(2).geometry());
        List<ProjectionEnvironment.PlannedProjection> planned = new ArrayList<ProjectionEnvironment.PlannedProjection>();
        List<ProjectionRow> rows = ProjectionTableBuilder.build(root, eye, cones, projection -> {
            planned.add(projection);
            return BLANK.environment(projection);
        });
        assertEquals(List.of(root, a, b, innerA), planned.stream().map(ProjectionEnvironment.PlannedProjection::geometry).toList());
        assertLinks(rows.get(1), 0, 1);
        assertLinks(rows.get(2), 0, 1);
        assertLinks(rows.get(3), 1, 2);
        for (int row = 0; row < planned.size(); row++) {
            assertEquals(row, planned.get(row).row());
            assertEquals(row + 1, rows.get(row).projectionId());
        }
        assertEquals(rows, ProjectionTableBuilder.build(root, eye, cones, BLANK));
        assertEquals(rows, ProjectionTableBuilder.build(new ClientRecursionPlanner(2), root, eye, BLANK));
    }

    @Test
    void rowCountMatchesThePlanAtEveryScaleWithoutACap() {
        for (int projections : new int[] {1, 4, 16, 64, 3000}) {
            int children = projections - 1;
            int side = (int) Math.ceil(Math.sqrt(Math.max(1, children)));
            List<ApertureDescriptor> nested = new ArrayList<ApertureDescriptor>(children);
            for (int index = 0; index < children; index++) {
                nested.add(descriptor(portal(1 + 2 * (index % side), 1 + 2 * (index / side), 2, 1, 1), false, 0));
            }
            ApertureDescriptor root = descriptor(portal(0, 0, 0, 2 * side + 2, 2 * side + 2), false, 0).withNested(nested);
            Vec3d eye = new Vec3d(side + 1.0D, side + 1.0D, -40.0D);
            List<ClientRecursionPlanner.NestedCone> cones = new ClientRecursionPlanner(2).plan(root, eye.x(), eye.y(), eye.z());
            assertEquals(children, cones.size(), projections + " projections");
            List<ProjectionRow> rows = verified(root, eye, cones);
            assertEquals(projections, rows.size());
            assertEquals(projections * ProjectionTable.ROW_FLOATS, ProjectionTable.floats(rows.size()));
        }
    }

    @Test
    void deepChainsKeepEveryLevel() {
        for (int levels : new int[] {4, 16}) {
            ApertureDescriptor deepest = null;
            for (int level = levels; level >= 1; level--) {
                ApertureDescriptor window = descriptor(portal(-40, -40, 2 * level, 81, 81), false, levels);
                deepest = deepest == null ? window : window.withNested(List.of(deepest));
            }
            ApertureDescriptor root = descriptor(portal(0, 0, 0, 1, 1), false, levels).withNested(List.of(deepest));
            Vec3d eye = new Vec3d(0.5D, 0.5D, -3.0D);
            List<ClientRecursionPlanner.NestedCone> cones = new ClientRecursionPlanner(levels).plan(root, eye.x(), eye.y(), eye.z());
            assertEquals(levels, cones.size());
            List<ProjectionRow> rows = verified(root, eye, cones);
            for (int row = 1; row < rows.size(); row++) {
                assertLinks(rows.get(row), row - 1, row);
            }
        }
    }

    @Test
    void scaledLinkedWindowsComposeTheirMeshScaleIntoTheFrame() {
        Vec3d localOrigin = new Vec3d(-31.5D, 68.0D, -2.5D);
        Vec3d remoteOrigin = new Vec3d(124.5D, -16.0D, 241.5D);
        Vec3d eye = new Vec3d(-28.25D, 70.5D, -9.75D);
        for (Face local : Face.values()) {
            for (Face remote : Face.values()) {
                for (boolean front : new boolean[] {false, true}) {
                    ViewWindow window = ViewWindow.between(localOrigin, Frame.canonical(local), remoteOrigin, Frame.canonical(remote), front, 160);
                    for (double scale : new double[] {0.125D, 0.37D, 1.0D, 8.0D}) {
                        Similarity mesh = Similarity.of(window.toward(), scale);
                        ProjectionTableBuilder.ProjectionFrame frame = ProjectionTableBuilder.frame(window.transform(), mesh, eye);
                        assertFrame(frame.affine(), frame.eye(), window.transform(), mesh, eye);
                        assertEquals(Math.pow(scale, 3.0D) * (window.transform().permutation().reflects() ? -1.0D : 1.0D),
                            frame.affine().determinant(), 1.0E-6D * Math.pow(scale, 3.0D));
                    }
                }
            }
        }
    }

    @Test
    void conesOutOfPlannerOrderAreRejected() {
        ApertureDescriptor grandchild = descriptor(portal(-10, -10, 10, 15, 21), false, 0);
        ApertureDescriptor child = descriptor(portal(-10, -10, 5, 15, 21), false, 0).withNested(List.of(grandchild));
        ApertureDescriptor root = descriptor(portal(0, 0, 0, 1, 1), false, 0).withNested(List.of(child));
        Vec3d eye = new Vec3d(0.5D, 0.5D, -3.0D);
        List<ClientRecursionPlanner.NestedCone> cones = new ClientRecursionPlanner(2).plan(root, eye.x(), eye.y(), eye.z());
        assertThrows(IllegalArgumentException.class, () -> ProjectionTableBuilder.build(root, eye, List.of(cones.get(1)), BLANK));
    }

    /** Builds the rows, checks table order, every frame and clip against the plan, and the packed round trip. */
    static List<ProjectionRow> verified(ApertureDescriptor root, Vec3d eye, List<ClientRecursionPlanner.NestedCone> cones) {
        List<ProjectionEnvironment.PlannedProjection> planned = new ArrayList<ProjectionEnvironment.PlannedProjection>();
        List<ProjectionRow> rows = ProjectionTableBuilder.build(root, eye, cones, projection -> {
            planned.add(projection);
            return BLANK.environment(projection);
        });
        assertEquals(cones.size() + 1, rows.size());
        ProjectionTablePacker.validate(rows);
        for (int row = 0; row < rows.size(); row++) {
            ProjectionRow projection = rows.get(row);
            ProjectionEnvironment.PlannedProjection plan = planned.get(row);
            assertEquals(row, plan.row());
            if (row > 0) {
                assertTrue(projection.parent() >= 0 && projection.parent() < row, "row " + row);
                assertEquals(rows.get(projection.parent()).depth() + 1, projection.depth(), "row " + row);
                assertTrue(rows.get(row - 1).depth() <= projection.depth(), "row " + row);
                ClientRecursionPlanner.NestedCone cone = cone(cones, plan.geometry());
                assertEquals(cone.depth(), projection.depth());
                assertSame(cone.ancestors().getLast(), planned.get(projection.parent()).geometry(), "row " + row);
                assertEquals(cone.transform(), plan.geometryToRoot());
            }
            assertEquals(ProjectionTableBuilder.contentToRoot(plan.geometry(), plan.geometryToRoot()), plan.contentToRoot());
            assertFrame(projection, plan.contentToRoot(), Similarity.IDENTITY, eye);
            assertClip(projection, plan.geometry(), plan.geometryToRoot(), eye);
            assertViewClip(projection);
            assertEquals(ProjectionRow.Vector.ZERO, projection.apertureClip());
        }
        FloatBuffer table = FloatBuffer.allocate(ProjectionTable.floats(rows.size()));
        ProjectionTablePacker.pack(rows, table);
        for (int row = 0; row < rows.size(); row++) {
            assertEquals(rows.get(row), ProjectionTablePacker.decode(table, row), "row " + row);
        }
        return rows;
    }

    private static ClientRecursionPlanner.NestedCone cone(List<ClientRecursionPlanner.NestedCone> cones, ApertureDescriptor geometry) {
        for (ClientRecursionPlanner.NestedCone cone : cones) {
            if (cone.geometry() == geometry) {
                return cone;
            }
        }
        throw new AssertionError("No cone for " + geometry);
    }

    static void assertLinks(ProjectionRow row, int parent, int depth) {
        assertEquals(parent, row.parent());
        assertEquals(depth, row.depth());
    }

    static void assertFrame(ProjectionRow row, OpticTransform contentToRoot, Similarity meshToContent, Vec3d rootEye) {
        assertFrame(row.frame(), row.eye(), contentToRoot, meshToContent, rootEye);
    }

    /** The row frame applied to mesh points around the eye lands where the plan's composition puts them. */
    static void assertFrame(ProjectionAffine frame, ProjectionRow.Eye eye, OpticTransform contentToRoot, Similarity meshToContent, Vec3d rootEye) {
        Vec3d meshEye = eye.position();
        double[] expected = new double[3];
        double[] actual = new double[3];
        double[][] offsets = {{0.0D, 0.0D, 0.0D}, {1.0D, 0.0D, 0.0D}, {0.0D, 1.0D, 0.0D}, {0.0D, 0.0D, 1.0D},
            {37.25D, -12.5D, 96.0D}, {-140.0D, 63.75D, -7.125D}};
        for (double[] offset : offsets) {
            meshToContent.pointInto(meshEye.x() + offset[0], meshEye.y() + offset[1], meshEye.z() + offset[2], expected);
            contentToRoot.pointInto(expected[0], expected[1], expected[2], expected);
            frame.pointInto(offset[0], offset[1], offset[2], actual);
            for (int axis = 0; axis < 3; axis++) {
                assertEquals(expected[axis] - rootEye.x() * (axis == 0 ? 1 : 0) - rootEye.y() * (axis == 1 ? 1 : 0)
                    - rootEye.z() * (axis == 2 ? 1 : 0), actual[axis], TOLERANCE, "axis " + axis);
            }
        }
    }

    /** The clip plane passes through the aperture's corners in root space and is positive at the eye. */
    static void assertClip(ProjectionRow row, ApertureDescriptor geometry, OpticTransform geometryToRoot, Vec3d rootEye) {
        Box area = geometry.apertureArea();
        int axis = geometry.facingDirection().axisIndex();
        double plane = geometry.planeCoordinate();
        for (int corner = 0; corner < 8; corner++) {
            double[] point = {(corner & 1) == 0 ? area.getXa() : area.getXb(), (corner & 2) == 0 ? area.getYa() : area.getYb(),
                (corner & 4) == 0 ? area.getZa() : area.getZb()};
            point[axis] = plane;
            Vec3d root = geometryToRoot.point(new Vec3d(point[0], point[1], point[2]));
            assertEquals(0.0D, clipValue(row, root, rootEye), TOLERANCE);
        }
        assertTrue(row.clip().w() >= 0.0F);
        assertEquals(1.0D, Math.abs(row.clip().x()) + Math.abs(row.clip().y()) + Math.abs(row.clip().z()), 0.0D);
    }

    /** The view clip cuts mesh points around the content eye exactly where the clip cuts their root positions. */
    static void assertViewClip(ProjectionRow row) {
        double[] root = new double[3];
        double[][] offsets = {{0.0D, 0.0D, 0.0D}, {1.0D, 0.0D, 0.0D}, {0.0D, 1.0D, 0.0D}, {0.0D, 0.0D, 1.0D},
            {37.25D, -12.5D, 96.0D}, {-140.0D, 63.75D, -7.125D}};
        for (double[] offset : offsets) {
            row.frame().pointInto(offset[0], offset[1], offset[2], root);
            double expected = row.clip().plane(root[0], root[1], root[2]);
            assertEquals(expected, row.viewClip().plane(offset[0], offset[1], offset[2]), TOLERANCE * Math.max(1.0D, Math.abs(expected)));
        }
    }

    @Test
    void theEnvironmentsApertureClipLandsInItsRow() {
        ApertureDescriptor child = descriptor(portal(-10, -10, 5, 15, 21), false, 0);
        ApertureDescriptor root = descriptor(portal(0, 0, 0, 1, 1), false, 0).withNested(List.of(child));
        Vec3d eye = new Vec3d(0.5D, 0.5D, -3.0D);
        List<ClientRecursionPlanner.NestedCone> cones = new ClientRecursionPlanner(2).plan(root, eye.x(), eye.y(), eye.z());
        ProjectionRow.Vector parentPlane = new ProjectionRow.Vector(0.0f, 0.0f, -1.0f, 2.5f);
        List<ProjectionRow> rows = ProjectionTableBuilder.build(root, eye, cones, projection -> {
            ProjectionEnvironment blank = BLANK.environment(projection);
            return new ProjectionEnvironment(blank.meshToContent(), blank.viewport(), blank.depthTransform(), blank.shade(), blank.fog(),
                blank.sky(), blank.feather(), projection.parent() == ProjectionTable.NO_PARENT ? ProjectionRow.Vector.ZERO : parentPlane,
                blank.lightmapSlot(), blank.projectionId());
        });
        assertEquals(ProjectionRow.Vector.ZERO, rows.get(0).apertureClip());
        assertEquals(parentPlane, rows.get(1).apertureClip());
    }

    static double clipValue(ProjectionRow row, Vec3d root, Vec3d rootEye) {
        return row.clip().plane(root.x() - rootEye.x(), root.y() - rootEye.y(), root.z() - rootEye.z());
    }

    static PortalDefinition portal(int x, int y, int z, int width, int height) {
        return PortalDefinition.builder().facing(Face.N).origin(x, y, z).size(width, height).build();
    }

    /** {@code ClientRecursionPlannerVisibilityTest}'s descriptor, with a recursion depth for deep chains. */
    static ApertureDescriptor descriptor(PortalDefinition portal, boolean mirror, int mirrorTurnsOrDepth) {
        ApertureDescriptor surface = ApertureDescriptor.fromPortal(portal.source(true, 32)).orElseThrow();
        int mirrorTurns = mirror ? mirrorTurnsOrDepth : 0;
        int recursion = mirror ? 2 : Math.max(2, mirrorTurnsOrDepth);
        return new ApertureDescriptor(surface.originX(), surface.originY(), surface.originZ(), surface.facing(), true,
            surface.quarterTurns() | (mirrorTurns << 2), mirror, surface.apertureWidth(), surface.apertureHeight(), surface.apertureMask(),
            surface.shape(), 0.0F, 0.0F, 1.0F, 32, recursion, 0, 0, 0, 0, 0, 0, surface.planeOffset(), 0, 0L, List.of());
    }
}
