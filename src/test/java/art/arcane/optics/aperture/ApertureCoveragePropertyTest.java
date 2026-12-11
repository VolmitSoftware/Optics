package art.arcane.optics.aperture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import art.arcane.optics.math.Face;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.shape.FitMode;
import art.arcane.optics.shape.ShapeDescriptor;
import art.arcane.optics.shape.ShapeMesh;
import art.arcane.optics.shape.Shapes;
import org.junit.jupiter.api.Test;

/**
 * Root and nested coverage against a pixel estimate of the same region, over seeded camera poses, depth conventions,
 * mirrored views, aperture sizes, masks and shapes. Shaped apertures are sampled against the triangles of the mesh the
 * coverage reads, so the estimate checks projection and clipping; how well that mesh follows its shape is
 * {@link ApertureCoverageTest#aRingCoversItsAnnulusNotItsDisc}'s concern.
 */
final class ApertureCoveragePropertyTest {
    private static final int CASES = 120;
    private static final int RESOLUTION = 160;
    private static final double ROUNDING = 1.0E-9D;

    @Test
    void coverageMatchesSampledScreenArea() {
        Random random = new Random(0x0C0FE12AL);
        int visibleRoots = 0;
        int visibleNested = 0;
        for (int scenario = 0; scenario < CASES; scenario++) {
            AperturePolygon parent = randomAperture(random);
            AperturePolygon child = randomAperture(random);
            CoverageCamera parentCamera = randomCamera(random, parent);
            CoverageCamera childCamera = randomCamera(random, child).with(parentCamera.projection());
            CoverageCamera.PlaneRegion parentRegion = region(parent);
            CoverageCamera.PlaneRegion childRegion = region(child);
            String label = "scenario " + scenario + " " + parentCamera.projection();

            ApertureCoverage root = ApertureCoverageTest.coverage(parent, parentCamera);
            CoverageSampler.Estimate rootEstimate = CoverageSampler.estimate(RESOLUTION,
                (x, y) -> parentCamera.sees(parent, parentRegion, x, y));
            inRange(root.fraction(), label);
            assertEquals(rootEstimate.fraction(), root.fraction(), rootEstimate.bound() + ROUNDING, label);

            ApertureCoverage alone = ApertureCoverageTest.coverage(child, childCamera);
            ApertureCoverage nested = root.through(child, ApertureCoverageTest.SUBDIVISIONS, childCamera.matrix(), childCamera.depth());
            CoverageSampler.Estimate nestedEstimate = CoverageSampler.estimate(RESOLUTION,
                (x, y) -> parentCamera.sees(parent, parentRegion, x, y) && childCamera.sees(child, childRegion, x, y));
            inRange(nested.fraction(), label);
            assertTrue(nested.fraction() <= Math.min(root.fraction(), alone.fraction()) + ROUNDING, label);
            assertEquals(nestedEstimate.fraction(), nested.fraction(), nestedEstimate.bound() + ROUNDING, label);
            assertEquals(nested.fraction(), alone.intersect(root).fraction(), ROUNDING, label);
            if (!nested.isEmpty()) {
                assertTrue(nested.bounds().minU() >= Math.max(root.bounds().minU(), alone.bounds().minU()) - ROUNDING, label);
                assertTrue(nested.bounds().maxV() <= Math.min(root.bounds().maxV(), alone.bounds().maxV()) + ROUNDING, label);
            }
            visibleRoots += root.isEmpty() ? 0 : 1;
            visibleNested += nested.isEmpty() ? 0 : 1;
        }
        assertTrue(visibleRoots > CASES / 2, "too few visible roots: " + visibleRoots);
        assertTrue(visibleNested > CASES / 5, "too few visible nested openings: " + visibleNested);
    }

    private static void inRange(double fraction, String label) {
        assertTrue(fraction >= 0.0D && fraction <= 1.0D, label + " fraction " + fraction);
    }

    private static AperturePolygon randomAperture(Random random) {
        Face face = Face.values()[random.nextInt(Face.values().length)];
        int columns = 1 + random.nextInt(8);
        int rows = 1 + random.nextInt(8);
        double keep = random.nextDouble() < 0.5D ? 1.0D : 0.75D;
        boolean[] open = new boolean[columns * rows];
        boolean any = false;
        for (int cell = 0; cell < open.length; cell++) {
            open[cell] = random.nextDouble() < keep;
            any |= open[cell];
        }
        if (!any) {
            open[random.nextInt(open.length)] = true;
        }
        ShapeDescriptor shape = switch (random.nextInt(6)) {
            case 0 -> ShapeDescriptor.of(Shapes.circle(1.0D), FitMode.CONTAIN);
            case 1 -> ShapeDescriptor.of(Shapes.ring(1.0D, 0.4D + 0.4D * random.nextDouble()), FitMode.STRETCH);
            case 2 -> ShapeDescriptor.of(Shapes.star(5 + random.nextInt(3), 1.0D, 0.5D, 360.0D * random.nextDouble()), FitMode.COVER);
            default -> ShapeDescriptor.FULL;
        };
        return ApertureCoverageTest.aperture(face, columns, rows, shape, (column, row) -> open[row * columns + column]);
    }

    private static CoverageCamera randomCamera(Random random, AperturePolygon aperture) {
        Vec3d normal = ApertureCoverageTest.normal(aperture);
        Vec3d centre = aperture.point(random.nextDouble() * 6.0D, random.nextDouble() * 6.0D);
        double distance = 0.2D + random.nextDouble() * 12.0D;
        Vec3d eye = centre.add(normal.multiply(random.nextDouble() < 0.8D ? distance : -distance)).add(jitter(random, 3.0D));
        Vec3d target = centre.add(jitter(random, 2.5D));
        Vec3d upHint = ApertureCoverageTest.upHint(normal).add(jitter(random, 0.4D));
        CoverageCamera.Projection projection = CoverageCamera.Projection.values()[random.nextInt(CoverageCamera.Projection.values().length)];
        CoverageCamera camera = CoverageCamera.looking(eye, target, upHint, 50.0D + random.nextDouble() * 60.0D,
            0.6D + random.nextDouble() * 1.4D, projection);
        return random.nextDouble() < 0.3D ? camera.mirrored() : camera;
    }

    private static Vec3d jitter(Random random, double size) {
        return new Vec3d((random.nextDouble() * 2.0D - 1.0D) * size, (random.nextDouble() * 2.0D - 1.0D) * size,
            (random.nextDouble() * 2.0D - 1.0D) * size);
    }

    private static CoverageCamera.PlaneRegion region(AperturePolygon aperture) {
        if (!aperture.hasShape()) {
            return aperture::contains;
        }
        ShapeMesh mesh = aperture.mesh(ApertureCoverageTest.SUBDIVISIONS);
        int columns = aperture.planeShape().columns();
        int rows = aperture.planeShape().rows();
        List<List<Integer>> byCell = new ArrayList<List<Integer>>(columns * rows);
        for (int cell = 0; cell < columns * rows; cell++) {
            byCell.add(new ArrayList<Integer>());
        }
        float[] positions = mesh.positions();
        int[] indices = mesh.indices();
        for (int triangle = 0; triangle < mesh.triangleCount(); triangle++) {
            int minColumn = Integer.MAX_VALUE;
            int maxColumn = Integer.MIN_VALUE;
            int minRow = Integer.MAX_VALUE;
            int maxRow = Integer.MIN_VALUE;
            for (int corner = 0; corner < 3; corner++) {
                int vertex = indices[triangle * 3 + corner];
                minColumn = Math.min(minColumn, (int) Math.floor(positions[vertex * 2]));
                maxColumn = Math.max(maxColumn, (int) Math.floor(positions[vertex * 2]));
                minRow = Math.min(minRow, (int) Math.floor(positions[vertex * 2 + 1]));
                maxRow = Math.max(maxRow, (int) Math.floor(positions[vertex * 2 + 1]));
            }
            for (int row = Math.max(0, minRow); row <= Math.min(rows - 1, maxRow); row++) {
                for (int column = Math.max(0, minColumn); column <= Math.min(columns - 1, maxColumn); column++) {
                    byCell.get(row * columns + column).add(triangle);
                }
            }
        }
        return (column, row) -> {
            if (!(column >= 0.0D && row >= 0.0D && column < columns && row < rows)) {
                return false;
            }
            for (int triangle : byCell.get((int) row * columns + (int) column)) {
                if (inside(positions, indices, triangle, column, row)) {
                    return true;
                }
            }
            return false;
        };
    }

    private static boolean inside(float[] positions, int[] indices, int triangle, double column, double row) {
        double sign = 0.0D;
        for (int corner = 0; corner < 3; corner++) {
            int from = indices[triangle * 3 + corner];
            int to = indices[triangle * 3 + (corner + 1) % 3];
            double cross = (positions[to * 2] - positions[from * 2]) * (row - positions[from * 2 + 1])
                - (positions[to * 2 + 1] - positions[from * 2 + 1]) * (column - positions[from * 2]);
            if (cross != 0.0D) {
                if (sign != 0.0D && Math.signum(cross) != sign) {
                    return false;
                }
                sign = Math.signum(cross);
            }
        }
        return true;
    }
}
