package art.arcane.optics.aperture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;

import art.arcane.optics.frame.Frame;
import art.arcane.optics.math.Face;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.shape.Bounds2;
import art.arcane.optics.shape.FitMode;
import art.arcane.optics.shape.ShapeDescriptor;
import art.arcane.optics.shape.ShapeMesh;
import art.arcane.optics.shape.Shapes;
import org.junit.jupiter.api.Test;

final class ApertureCoverageTest {
    private static final double EXACT = 1.0E-12D;
    static final int SUBDIVISIONS = 4;

    @Test
    void unitQuadMatchesTheAnalyticFraction() {
        AperturePolygon quad = aperture(Face.S, 1, 1, ShapeDescriptor.FULL, (column, row) -> true);
        for (CoverageCamera.Projection projection : CoverageCamera.Projection.values()) {
            assertEquals(1.0D / 16.0D, coverage(quad, facing(quad, 0.5D, 0.5D, 2.0D, 1.0D, projection)).fraction(), EXACT, projection.name());
            assertEquals(9.0D / 256.0D, coverage(quad, facing(quad, 0.5D, 0.5D, 2.0D, 16.0D / 9.0D, projection)).fraction(), EXACT,
                projection.name());
        }
        Bounds2 bounds = coverage(quad, facing(quad, 0.5D, 0.5D, 2.0D, 1.0D, CoverageCamera.Projection.REVERSED_ZERO_TO_ONE)).bounds();
        assertEquals(-0.25D, bounds.minU(), EXACT);
        assertEquals(-0.25D, bounds.minV(), EXACT);
        assertEquals(0.25D, bounds.maxU(), EXACT);
        assertEquals(0.25D, bounds.maxV(), EXACT);
    }

    @Test
    void equalAngularSizeAtTwoDistancesCoversTheSame() {
        AperturePolygon small = aperture(Face.E, 1, 1, ShapeDescriptor.FULL, (column, row) -> true);
        AperturePolygon large = aperture(Face.E, 2, 2, ShapeDescriptor.FULL, (column, row) -> true);
        double near = coverage(small, facing(small, 0.5D, 0.5D, 2.0D, 1.0D, CoverageCamera.Projection.STANDARD_NEGATIVE_ONE_TO_ONE)).fraction();
        double far = coverage(large, facing(large, 1.0D, 1.0D, 4.0D, 1.0D, CoverageCamera.Projection.STANDARD_NEGATIVE_ONE_TO_ONE)).fraction();
        assertEquals(near, far, EXACT);
        assertEquals(1.0D / 16.0D, far, EXACT);
    }

    @Test
    void anOpeningBehindTheCameraIsEmpty() {
        AperturePolygon quad = aperture(Face.N, 3, 2, ShapeDescriptor.FULL, (column, row) -> true);
        for (CoverageCamera.Projection projection : CoverageCamera.Projection.values()) {
            CoverageCamera toward = facing(quad, 1.5D, 1.0D, 3.0D, 1.0D, projection);
            CoverageCamera away = CoverageCamera.looking(toward.eye(), toward.eye().add(toward.back()), toward.up(), 90.0D, 1.0D, projection);
            ApertureCoverage coverage = coverage(quad, away);
            assertSame(ApertureCoverage.EMPTY, coverage, projection.name());
            assertTrue(coverage.isEmpty());
            assertEquals(0.0D, coverage.fraction());
            assertEquals(0, coverage.pieces());
        }
    }

    @Test
    void anOpeningFillingTheViewCoversAll() {
        AperturePolygon wall = aperture(Face.U, 8, 8, ShapeDescriptor.FULL, (column, row) -> true);
        for (CoverageCamera.Projection projection : CoverageCamera.Projection.values()) {
            ApertureCoverage coverage = coverage(wall, facing(wall, 4.0D, 4.0D, 0.5D, 1.0D, projection));
            assertEquals(1.0D, coverage.fraction(), EXACT, projection.name());
            assertEquals(Bounds2.UNIT.minU(), coverage.bounds().minU(), EXACT);
            assertEquals(Bounds2.UNIT.maxV(), coverage.bounds().maxV(), EXACT);
        }
    }

    @Test
    void aMaskHoleIsNotCovered() {
        AperturePolygon holed = aperture(Face.S, 7, 7, ShapeDescriptor.FULL, (column, row) -> column != 3 || row != 3);
        assertTrue(holed.rectangles().size() > 1);
        ApertureCoverage coverage = coverage(holed, facing(holed, 3.5D, 3.5D, 10.0D, 1.0D, CoverageCamera.Projection.REVERSED_ZERO_TO_ONE));
        assertEquals(48.0D / 400.0D, coverage.fraction(), EXACT);
    }

    @Test
    void aRingCoversItsAnnulusNotItsDisc() {
        ShapeDescriptor ring = ShapeDescriptor.of(Shapes.ring(1.0D, 0.5D), FitMode.CONTAIN);
        AperturePolygon shaped = aperture(Face.W, 8, 8, ring, (column, row) -> true);
        assertTrue(shaped.hasShape());
        double annulus = Math.PI * (16.0D - 4.0D) / 400.0D;
        for (CoverageCamera.Projection projection : CoverageCamera.Projection.values()) {
            double fraction = coverage(shaped, facing(shaped, 4.0D, 4.0D, 10.0D, 1.0D, projection)).fraction();
            assertEquals(annulus, fraction, annulus * 0.01D, projection.name());
        }
    }

    @Test
    void aShapedOpeningCoversTheMeshItIsDrawnWith() {
        ShapeDescriptor circle = ShapeDescriptor.of(Shapes.circle(1.0D), FitMode.CONTAIN);
        AperturePolygon disc = aperture(Face.S, 3, 3, circle, (column, row) -> true);
        for (CoverageCamera.Projection projection : CoverageCamera.Projection.values()) {
            CoverageCamera camera = facing(disc, 1.5D, 1.5D, 6.0D, 1.0D, projection);
            double coarse = ApertureCoverage.of(disc, 4, camera.matrix(), camera.depth()).fraction();
            double fine = ApertureCoverage.of(disc, 8, camera.matrix(), camera.depth()).fraction();
            assertEquals(meshArea(disc, 8) / meshArea(disc, 4), fine / coarse, 1.0E-9D, projection.name());
            assertTrue(fine > coarse, projection.name());
        }
    }

    @Test
    void aMirroredViewCoversWhatTheUnmirroredViewCovers() {
        AperturePolygon holed = aperture(Face.E, 5, 4, ShapeDescriptor.FULL, (column, row) -> column != 2 || row != 1);
        ShapeDescriptor star = ShapeDescriptor.of(Shapes.star(5, 1.0D, 0.45D, 10.0D), FitMode.CONTAIN);
        AperturePolygon shaped = aperture(Face.N, 6, 6, star, (column, row) -> true);
        for (AperturePolygon aperture : List.of(holed, shaped)) {
            Vec3d centre = aperture.point(2.0D, 2.0D);
            Vec3d normal = normal(aperture);
            Vec3d eye = centre.add(normal.multiply(4.0D)).add(new Vec3d(0.7D, 1.3D, -0.4D));
            for (CoverageCamera.Projection projection : CoverageCamera.Projection.values()) {
                CoverageCamera camera = CoverageCamera.looking(eye, centre.add(new Vec3d(0.3D, -0.2D, 0.1D)), upHint(normal), 75.0D, 1.6D, projection);
                assertTrue(camera.mirrored().right().cross(camera.up()).dot(camera.back()) < 0.0D);
                double plain = coverage(aperture, camera).fraction();
                double mirrored = coverage(aperture, camera.mirrored()).fraction();
                assertTrue(plain > 0.01D);
                assertEquals(plain, mirrored, EXACT, projection.name());
            }
        }
    }

    @Test
    void anEyePressedAgainstTheOpeningCoversWhatItSees() {
        AperturePolygon wall = aperture(Face.S, 16, 16, ShapeDescriptor.FULL, (column, row) -> true);
        Vec3d normal = normal(wall);
        Vec3d along = wall.point(1.0D, 0.0D).subtract(wall.point(0.0D, 0.0D));
        Vec3d eye = wall.point(8.0D, 8.0D).add(normal.multiply(0.3D));
        Vec3d target = eye.add(along).subtract(normal.multiply(0.6D));
        for (CoverageCamera.Projection projection : CoverageCamera.Projection.values()) {
            CoverageCamera camera = CoverageCamera.looking(eye, target, upHint(normal), 90.0D, 1.0D, projection);
            assertTrue(straddles(wall, camera), "the eye plane must cut the opening");
            ApertureCoverage coverage = coverage(wall, camera);
            CoverageSampler.Estimate estimate = CoverageSampler.estimate(256, (x, y) -> camera.sees(wall, x, y));
            assertTrue(coverage.fraction() > 0.3D, projection.name() + " " + coverage.fraction());
            assertEquals(estimate.fraction(), coverage.fraction(), estimate.bound() + 1.0E-9D, projection.name());
        }
    }

    @Test
    void anEyeOnTheOpeningPlaneSeesNothing() {
        AperturePolygon wall = aperture(Face.S, 6, 6, ShapeDescriptor.FULL, (column, row) -> true);
        ShapeDescriptor circle = ShapeDescriptor.of(Shapes.circle(1.0D), FitMode.CONTAIN);
        AperturePolygon disc = aperture(Face.S, 6, 6, circle, (column, row) -> true);
        Vec3d along = wall.point(1.0D, 0.0D).subtract(wall.point(0.0D, 0.0D));
        Vec3d up = wall.point(0.0D, 1.0D).subtract(wall.point(0.0D, 0.0D));
        Vec3d eye = wall.point(-2.0D, 3.0D);
        for (CoverageCamera.Projection projection : CoverageCamera.Projection.values()) {
            CoverageCamera camera = CoverageCamera.looking(eye, eye.add(along).add(up.multiply(0.2D)), normal(wall), 90.0D, 1.0D, projection);
            assertTrue(coverage(wall, camera).isEmpty(), projection.name());
            assertTrue(coverage(disc, camera).isEmpty(), projection.name());
        }
    }

    @Test
    void aChildLargerThanItsParentCoversTheParent() {
        AperturePolygon parent = aperture(Face.S, 2, 2, ShapeDescriptor.FULL, (column, row) -> true);
        AperturePolygon child = aperture(Face.S, 16, 16, ShapeDescriptor.FULL, (column, row) -> true);
        CoverageCamera camera = facing(parent, 1.0D, 1.0D, 4.0D, 1.0D, CoverageCamera.Projection.REVERSED_ZERO_TO_ONE);
        ApertureCoverage outer = coverage(parent, camera);
        ApertureCoverage nested = outer.through(child, SUBDIVISIONS, camera.matrix(), camera.depth());
        assertEquals(outer.fraction(), nested.fraction(), EXACT);
        assertEquals(outer.bounds().minU(), nested.bounds().minU(), EXACT);
        assertEquals(outer.bounds().maxV(), nested.bounds().maxV(), EXACT);
        assertEquals(nested.fraction(), outer.intersect(coverage(child, camera)).fraction(), EXACT);
        assertEquals(nested.fraction(), coverage(child, camera).intersect(outer).fraction(), EXACT);
    }

    @Test
    void aChildBesideItsParentOnScreenIsEmpty() {
        AperturePolygon opening = aperture(Face.S, 2, 2, ShapeDescriptor.FULL, (column, row) -> true);
        CoverageCamera camera = facing(opening, 1.0D, 1.0D, 4.0D, 1.0D, CoverageCamera.Projection.STANDARD_NEGATIVE_ONE_TO_ONE);
        Vec3d shift = opening.point(2.5D, 0.0D).subtract(opening.point(0.0D, 0.0D));
        CoverageCamera beside = CoverageCamera.looking(camera.eye().add(shift), camera.eye().add(shift).subtract(camera.back()), camera.up(),
            90.0D, 1.0D, camera.projection());
        ApertureCoverage parent = coverage(opening, camera);
        assertTrue(parent.fraction() > 0.0D);
        assertTrue(coverage(opening, beside).fraction() > 0.0D);
        assertSame(ApertureCoverage.EMPTY, parent.through(opening, SUBDIVISIONS, beside.matrix(), beside.depth()));
    }

    @Test
    void nothingIsSeenThroughAnEmptyCoverage() {
        AperturePolygon opening = aperture(Face.S, 2, 2, ShapeDescriptor.FULL, (column, row) -> true);
        CoverageCamera camera = facing(opening, 1.0D, 1.0D, 4.0D, 1.0D, CoverageCamera.Projection.STANDARD_ZERO_TO_ONE);
        assertSame(ApertureCoverage.EMPTY, ApertureCoverage.EMPTY.through(opening, SUBDIVISIONS, camera.matrix(), camera.depth()));
        assertSame(ApertureCoverage.EMPTY, coverage(opening, camera).intersect(ApertureCoverage.EMPTY));
        assertTrue(ApertureCoverage.EMPTY.bounds().isEmpty());
    }

    @Test
    void nonFiniteMatricesAreRejectedAndHugeOnesStayInRange() {
        AperturePolygon opening = aperture(Face.S, 2, 2, ShapeDescriptor.FULL, (column, row) -> true);
        CoverageCamera camera = facing(opening, 1.0D, 1.0D, 4.0D, 1.0D, CoverageCamera.Projection.STANDARD_ZERO_TO_ONE);
        for (double broken : new double[]{Double.NaN, Double.POSITIVE_INFINITY}) {
            double[] matrix = camera.matrix();
            matrix[5] = broken;
            assertThrows(IllegalArgumentException.class, () -> ApertureCoverage.of(opening, SUBDIVISIONS, matrix, camera.depth()));
            ApertureCoverage parent = coverage(opening, camera);
            assertThrows(IllegalArgumentException.class, () -> parent.through(opening, SUBDIVISIONS, matrix, camera.depth()));
        }
        assertThrows(IllegalArgumentException.class, () -> ApertureCoverage.of(opening, SUBDIVISIONS, new double[15], camera.depth()));
        double[] huge = camera.matrix();
        for (int index = 0; index < huge.length; index++) {
            huge[index] *= 1.0E306D;
        }
        huge[12] = 1.0E308D;
        huge[15] = -1.0E308D;
        double fraction = ApertureCoverage.of(opening, SUBDIVISIONS, huge, camera.depth()).fraction();
        assertTrue(fraction >= 0.0D && fraction <= 1.0D, Double.toString(fraction));
    }

    static ApertureCoverage coverage(AperturePolygon aperture, CoverageCamera camera) {
        return ApertureCoverage.of(aperture, SUBDIVISIONS, camera.matrix(), camera.depth());
    }

    /** The plane area of the aperture's shape mesh at {@code subdivisions}. */
    private static double meshArea(AperturePolygon aperture, int subdivisions) {
        ShapeMesh mesh = aperture.mesh(subdivisions);
        float[] positions = mesh.positions();
        int[] indices = mesh.indices();
        double area = 0.0D;
        for (int index = 0; index < indices.length; index += 3) {
            double ax = positions[indices[index] * 2];
            double ay = positions[indices[index] * 2 + 1];
            double bx = positions[indices[index + 1] * 2];
            double by = positions[indices[index + 1] * 2 + 1];
            double cx = positions[indices[index + 2] * 2];
            double cy = positions[indices[index + 2] * 2 + 1];
            area += Math.abs((bx - ax) * (cy - ay) - (cx - ax) * (by - ay)) / 2.0D;
        }
        return area;
    }

    static CoverageCamera facing(AperturePolygon aperture, double column, double row, double distance, double aspect,
                                 CoverageCamera.Projection projection) {
        Vec3d centre = aperture.point(column, row);
        Vec3d normal = normal(aperture);
        return CoverageCamera.looking(centre.add(normal.multiply(distance)), centre, upHint(normal), 90.0D, aspect, projection);
    }

    static Vec3d normal(AperturePolygon aperture) {
        return new Vec3d(aperture.plane().x(), aperture.plane().y(), aperture.plane().z());
    }

    static Vec3d upHint(Vec3d normal) {
        return Math.abs(normal.y()) > 0.9D ? new Vec3d(0.0D, 0.0D, 1.0D) : new Vec3d(0.0D, 1.0D, 0.0D);
    }

    static AperturePolygon aperture(Face normal, int columns, int rows, ShapeDescriptor shape, BiPredicate<Integer, Integer> open) {
        Frame frame = Frame.canonical(normal);
        ApertureCells full = ShapedApertures.flat(normal, columns, rows);
        int columnAxis = frame.getRight().axisIndex();
        int rowAxis = frame.getUp().axisIndex();
        List<Vec3d> cells = new ArrayList<Vec3d>();
        for (Vec3d cell : full.getBlockPositions()) {
            int column = (int) (cell.component(columnAxis) - origin(columnAxis));
            int row = (int) (cell.component(rowAxis) - origin(rowAxis));
            if (open.test(column, row)) {
                cells.add(cell);
            }
        }
        ApertureCells aperture = new ApertureCells();
        aperture.restore(full.getArea(), cells);
        return AperturePolygon.from(ApertureDescriptor.fromPortal(ShapedApertures.source(aperture, frame, shape, 0.0D)).orElseThrow());
    }

    private static int origin(int axis) {
        return axis == 0 ? ShapedApertures.ORIGIN_X : axis == 1 ? ShapedApertures.ORIGIN_Y : ShapedApertures.ORIGIN_Z;
    }

    private static boolean straddles(AperturePolygon aperture, CoverageCamera camera) {
        boolean ahead = false;
        boolean behind = false;
        for (AperturePolygon.Rectangle rectangle : aperture.rectangles()) {
            for (Vec3d corner : aperture.vertices(rectangle)) {
                double depth = -camera.back().dot(corner.subtract(camera.eye()));
                ahead |= depth > 0.0D;
                behind |= depth < 0.0D;
            }
        }
        return ahead && behind;
    }
}
