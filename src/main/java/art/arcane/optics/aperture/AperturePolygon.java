package art.arcane.optics.aperture;

import art.arcane.optics.frame.Frame;
import art.arcane.optics.math.Face;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.shape.PlaneShape;
import art.arcane.optics.shape.ShapeMesh;
import art.arcane.optics.shape.ShapeRaster;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class AperturePolygon {
    private static final int MAX_MESH_SUBDIVISIONS = 16;
    private static final int BOUNDARIES = 6;
    private static final int CLIPPED_VERTICES = 4 + BOUNDARIES;

    /** Caller-owned clipping buffers. Reuse for successive projections on one thread. */
    public static final class ProjectionScratch {
        private final double[] corners = new double[8];
        private final double[] work = clipWork();
    }

    private final ApertureDescriptor geometry;
    private final boolean shaped;
    private final ShapeMesh[] meshes = new ShapeMesh[MAX_MESH_SUBDIVISIONS + 1];
    private final int[] origin;
    private final int normalAxis;
    private final double planeCoordinate;
    private final int columnAxis;
    private final int width;
    private final int height;
    private final long[] mask;
    private final boolean frontSide;
    private final boolean reverseWinding;
    private final Plane plane;
    private final List<Rectangle> rectangles;
    private final List<Rectangle> coverageRectangles;
    private PlaneShape planeShape;

    private AperturePolygon(ApertureDescriptor geometry) {
        this.geometry = geometry;
        shaped = !geometry.shape().isFull();
        origin = new int[]{geometry.originX(), geometry.originY(), geometry.originZ()};
        Face normal = geometry.facingDirection();
        Frame canonical = Frame.canonical(normal);
        normalAxis = normal.axisIndex();
        planeCoordinate = geometry.planeCoordinate();
        columnAxis = canonical.getRight().axisIndex();
        width = geometry.apertureWidth();
        height = geometry.apertureHeight();
        mask = geometry.apertureMask();
        frontSide = geometry.frontSide();
        int orientation = switch (normalAxis) {
            case 0 -> -normal.x();
            case 1 -> -normal.y();
            default -> normal.z();
        };
        reverseWinding = (frontSide ? orientation : -orientation) < 0;
        plane = new Plane(normal.x(), normal.y(), normal.z(),
            -(normal.x() + normal.y() + normal.z()) * planeCoordinate);
        rectangles = mergeRows();
        coverageRectangles = shaped ? List.of(new Rectangle(0, 0, width, height)) : rectangles;
    }

    public static AperturePolygon from(ApertureDescriptor geometry) {
        Objects.requireNonNull(geometry, "geometry");
        if (!geometry.valid()) {
            throw new IllegalArgumentException("Invalid portal aperture geometry");
        }
        return new AperturePolygon(geometry);
    }

    public List<Rectangle> rectangles() {
        return rectangles;
    }

    public Vec3d point(double column, double row) {
        return new Vec3d(coordinate(0, column, row), coordinate(1, column, row), coordinate(2, column, row));
    }

    public Plane plane() {
        return plane;
    }

    public boolean servesEye(Vec3d eye) {
        double distance = plane.signedDistance(Objects.requireNonNull(eye, "eye"));
        return frontSide ? distance > 0 : distance < 0;
    }

    public boolean contains(double column, double row) {
        return Double.isFinite(column) && Double.isFinite(row) && column >= 0 && row >= 0 && column < width && row < height
            && open((int) column, (int) row) && (!shaped || planeShape().contains(column, row));
    }

    public PlaneShape planeShape() {
        PlaneShape plane = planeShape;
        if (plane == null) {
            plane = geometry.planeShape();
            if (shaped) {
                plane.raster(ShapeRaster.DEFAULT_SUBSAMPLES);
            }
            planeShape = plane;
        }
        return plane;
    }

    public ShapeMesh mesh(int subdivisions) {
        if (subdivisions < 1 || subdivisions > MAX_MESH_SUBDIVISIONS) {
            throw new IllegalArgumentException("Mesh subdivisions must be in 1.." + MAX_MESH_SUBDIVISIONS + ", got " + subdivisions);
        }
        ShapeMesh mesh = meshes[subdivisions];
        if (mesh == null) {
            mesh = planeShape().mesh(subdivisions, mask);
            meshes[subdivisions] = mesh;
        }
        return mesh;
    }

    public boolean hasShape() {
        return shaped;
    }

    public List<Vec3d> vertices(Rectangle rectangle) {
        Objects.requireNonNull(rectangle, "rectangle");
        Vec3d a = point(rectangle.minColumn(), rectangle.minRow());
        Vec3d b = point(rectangle.maxColumn(), rectangle.minRow());
        Vec3d c = point(rectangle.maxColumn(), rectangle.maxRow());
        Vec3d d = point(rectangle.minColumn(), rectangle.maxRow());
        return reverseWinding ? List.of(a, d, c, b) : List.of(a, b, c, d);
    }

    public List<ClipVertex> project(Rectangle rectangle, double[] matrix, ClipDepth depth) {
        Objects.requireNonNull(rectangle, "rectangle");
        requireViewProjection(matrix, depth);
        ProjectionScratch scratch = new ProjectionScratch();
        int count = clipRectangle(rectangle, matrix, depth, scratch);
        double[] work = scratch.work;
        List<ClipVertex> output = new ArrayList<>(count);
        for (int vertex = 0; vertex < count; vertex++) {
            output.add(new ClipVertex(work[vertex * 4], work[vertex * 4 + 1], work[vertex * 4 + 2], work[vertex * 4 + 3]));
        }
        return List.copyOf(output);
    }

    /** Conservative envelope for shaped surfaces. Unshaped masks retain their individual spans. */
    public List<Rectangle> coverageRectangles() {
        return coverageRectangles;
    }

    public record Bounds(double minX, double minY, double maxX, double maxY) {}

    /** Device coordinates of the clipped opening, or null when no pixels can be covered. */
    public Bounds projectedBounds(double[] matrix, ClipDepth depth, ProjectionScratch scratch) {
        requireViewProjection(matrix, depth);
        double[] work = scratch.work;
        double left = 1, bottom = 1, right = -1, top = -1;
        for (int i = 0; i < coverageRectangles.size(); i++) {
            int count = clipRectangle(coverageRectangles.get(i), matrix, depth, scratch);
            for (int at = 0; at < count * 4; at += 4) {
                double x = work[at] / work[at + 3];
                double y = work[at + 1] / work[at + 3];
                left = Math.min(left, x);
                bottom = Math.min(bottom, y);
                right = Math.max(right, x);
                top = Math.max(top, y);
            }
        }
        return left < right && bottom < top ? new Bounds(left, bottom, right, top) : null;
    }

    private int clipRectangle(Rectangle r, double[] matrix, ClipDepth depth, ProjectionScratch scratch) {
        double[] corners = scratch.corners;
        corners[0] = r.minColumn();
        corners[1] = r.minRow();
        corners[2] = reverseWinding ? r.minColumn() : r.maxColumn();
        corners[3] = reverseWinding ? r.maxRow() : r.minRow();
        corners[4] = r.maxColumn();
        corners[5] = r.maxRow();
        corners[6] = reverseWinding ? r.maxColumn() : r.minColumn();
        corners[7] = reverseWinding ? r.minRow() : r.maxRow();
        return clip(corners, 4, matrix, depth, scratch.work);
    }

    static void requireViewProjection(double[] matrix, ClipDepth depth) {
        Objects.requireNonNull(matrix, "matrix");
        Objects.requireNonNull(depth, "depth");
        if (matrix.length != 16) {
            throw new IllegalArgumentException("A view projection matrix needs sixteen column-major elements");
        }
        for (double element : matrix) {
            if (!Double.isFinite(element)) {
                throw new IllegalArgumentException("View projection matrix must be finite");
            }
        }
    }

    /** Scratch for {@link #projectDevice}: two buffers of the most vertices a clipped quad can have. */
    static double[] clipWork() {
        return new double[2 * CLIPPED_VERTICES * 4];
    }

    /**
     * Clips a convex plane polygon of up to four (column, row) vertices like {@link #project} and writes the device
     * x, y of what remains into {@code device}. Returns the vertex count, zero when nothing of nonzero area remains. The
     * matrix must have passed {@link #requireViewProjection}.
     */
    int projectDevice(double[] plane, int vertices, double[] matrix, ClipDepth depth, double[] work, double[] device) {
        int count = clip(plane, vertices, matrix, depth, work);
        for (int vertex = 0; vertex < count; vertex++) {
            double w = work[vertex * 4 + 3];
            device[vertex * 2] = work[vertex * 4] / w;
            device[vertex * 2 + 1] = work[vertex * 4 + 1] / w;
        }
        return count;
    }

    /** Leaves the clipped clip-space vertices at the start of {@code work} and returns their count. */
    private int clip(double[] plane, int vertices, double[] matrix, ClipDepth depth, double[] work) {
        for (int vertex = 0; vertex < vertices; vertex++) {
            double column = plane[vertex * 2];
            double row = plane[vertex * 2 + 1];
            double x = coordinate(0, column, row);
            double y = coordinate(1, column, row);
            double z = coordinate(2, column, row);
            int at = vertex * 4;
            work[at] = matrix[0] * x + matrix[4] * y + matrix[8] * z + matrix[12];
            work[at + 1] = matrix[1] * x + matrix[5] * y + matrix[9] * z + matrix[13];
            work[at + 2] = matrix[2] * x + matrix[6] * y + matrix[10] * z + matrix[14];
            work[at + 3] = matrix[3] * x + matrix[7] * y + matrix[11] * z + matrix[15];
        }
        // A convex polygon wholly inside the clip planes needs no clipping or buffer copies.
        boolean inside = true;
        for (int at = 0; at < vertices * 4; at += 4) {
            double w = work[at + 3];
            if (Math.abs(work[at]) > w || Math.abs(work[at + 1]) > w
                || work[at + 2] < (depth == ClipDepth.ZERO_TO_ONE ? 0 : -w)) {
                inside = false;
                break;
            }
        }
        if (inside) {
            return finish(work, vertices);
        }
        int count = vertices;
        int from = 0;
        int to = CLIPPED_VERTICES * 4;
        for (int boundary = 0; boundary < BOUNDARIES; boundary++) {
            count = count == 0 ? 0 : clip(work, from, count, to, boundary, depth);
            int swap = from;
            from = to;
            to = swap;
        }
        return finish(work, count);
    }

    private static int clip(double[] work, int from, int count, int to, int boundary, ClipDepth depth) {
        int written = 0;
        int previous = from + (count - 1) * 4;
        double previousDistance = distance(work, previous, boundary, depth);
        for (int vertex = 0; vertex < count; vertex++) {
            int current = from + vertex * 4;
            double currentDistance = distance(work, current, boundary, depth);
            if ((previousDistance >= 0) != (currentDistance >= 0)) {
                double fraction = previousDistance / (previousDistance - currentDistance);
                int at = to + written++ * 4;
                for (int component = 0; component < 4; component++) {
                    work[at + component] = work[previous + component] + (work[current + component] - work[previous + component]) * fraction;
                }
            }
            if (currentDistance >= 0) {
                System.arraycopy(work, current, work, to + written++ * 4, 4);
            }
            previous = current;
            previousDistance = currentDistance;
        }
        return written;
    }

    private static double distance(double[] work, int vertex, int boundary, ClipDepth depth) {
        double x = work[vertex];
        double y = work[vertex + 1];
        double z = work[vertex + 2];
        double w = work[vertex + 3];
        return switch (boundary) {
            case 0 -> w;
            case 1 -> x + w;
            case 2 -> w - x;
            case 3 -> y + w;
            case 4 -> w - y;
            default -> depth == ClipDepth.ZERO_TO_ONE ? z : z + w;
        };
    }

    /** Drops vertices on or behind the eye plane, clamps depth, removes repeats and rejects what has no area. */
    private static int finish(double[] work, int count) {
        int kept = 0;
        for (int vertex = 0; vertex < count; vertex++) {
            int at = vertex * 4;
            double w = work[at + 3];
            if (!(w > 0)) {
                continue;
            }
            int into = kept * 4;
            work[into] = work[at];
            work[into + 1] = work[at + 1];
            work[into + 2] = Math.min(work[at + 2], w);
            work[into + 3] = w;
            if (kept == 0 || !same(work, into - 4, into)) {
                kept++;
            }
        }
        if (kept > 1 && same(work, 0, (kept - 1) * 4)) {
            kept--;
        }
        return kept < 3 || projectedArea(work, kept) == 0 ? 0 : kept;
    }

    private static boolean same(double[] work, int first, int second) {
        return work[first] == work[second] && work[first + 1] == work[second + 1] && work[first + 2] == work[second + 2]
            && work[first + 3] == work[second + 3];
    }

    private static double projectedArea(double[] work, int count) {
        double area = 0;
        int previous = (count - 1) * 4;
        for (int vertex = 0; vertex < count; vertex++) {
            int at = vertex * 4;
            area += (work[previous] / work[previous + 3]) * (work[at + 1] / work[at + 3])
                - (work[at] / work[at + 3]) * (work[previous + 1] / work[previous + 3]);
            previous = at;
        }
        return area;
    }

    private List<Rectangle> mergeRows() {
        List<Rectangle> merged = new ArrayList<>();
        Long2IntOpenHashMap previous = new Long2IntOpenHashMap();
        Long2IntOpenHashMap current = new Long2IntOpenHashMap();
        previous.defaultReturnValue(-1);
        current.defaultReturnValue(-1);
        for (int row = 0; row < height; row++) {
            current.clear();
            int column = 0;
            while (column < width) {
                if (!open(column, row)) {
                    column++;
                    continue;
                }
                int start = column++;
                while (column < width && open(column, row)) {
                    column++;
                }
                long run = ((long) start << 32) | column;
                int index = previous.get(run);
                if (index < 0) {
                    index = merged.size();
                    merged.add(new Rectangle(start, row, column, row + 1));
                } else {
                    Rectangle existing = merged.get(index);
                    merged.set(index, new Rectangle(start, existing.minRow(), column, row + 1));
                }
                current.put(run, index);
            }
            Long2IntOpenHashMap swap = previous;
            previous = current;
            current = swap;
        }
        return List.copyOf(merged);
    }

    private boolean open(int column, int row) {
        int cell = row * width + column;
        return (mask[cell >>> 6] & (1L << (cell & 63))) != 0;
    }

    private double coordinate(int axis, double column, double row) {
        return axis == normalAxis ? planeCoordinate : origin[axis] + (axis == columnAxis ? column : row);
    }

    public record Plane(double x, double y, double z, double offset) {
        public double signedDistance(Vec3d point) {
            return x * point.x() + y * point.y() + z * point.z() + offset;
        }
    }

    public record Rectangle(int minColumn, int minRow, int maxColumn, int maxRow) {
    }

    public record ClipVertex(double x, double y, double z, double w) {
    }

    public enum ClipDepth {
        ZERO_TO_ONE,
        NEGATIVE_ONE_TO_ONE
    }
}
