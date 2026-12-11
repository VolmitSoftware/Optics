package art.arcane.optics.aperture;

import java.util.Arrays;
import java.util.Objects;

import art.arcane.optics.shape.Bounds2;
import art.arcane.optics.shape.ShapeMesh;

/**
 * The part of the screen an opening covers, as disjoint convex pieces in device coordinates, optionally seen through
 * ancestor openings. Each piece is what {@link AperturePolygon#project} leaves of one mask rectangle, or of one shape
 * mesh triangle for shaped apertures, so holes and shapes are exact up to the mesh the opening is drawn with. Winding does not matter: every piece
 * is stored counter-clockwise. Immutable.
 */
public final class ApertureCoverage {
    public static final ApertureCoverage EMPTY = new ApertureCoverage(new double[0], new int[1], new double[0], 0, 0.0D, Bounds2.EMPTY);
    private static final double SCREEN_AREA = 4.0D;
    private static final double MIN_PIECE_AREA = 1.0E-12D;
    private static final int MAX_GRID = 64;

    private final double[] points;
    private final int[] starts;
    private final double[] boxes;
    private final int pieces;
    private final double area;
    private final Bounds2 bounds;

    private ApertureCoverage(double[] points, int[] starts, double[] boxes, int pieces, double area, Bounds2 bounds) {
        this.points = points;
        this.starts = starts;
        this.boxes = boxes;
        this.pieces = pieces;
        this.area = area;
        this.bounds = bounds;
    }

    /**
     * What the aperture covers under a column-major view projection whose clip space uses {@code depth}; a shaped
     * aperture covers its shape mesh at {@code subdivisions}, the mesh it is drawn with.
     *
     * @throws IllegalArgumentException when the matrix does not have sixteen finite elements, or a shaped aperture's
     *                                  subdivisions are out of range
     */
    public static ApertureCoverage of(AperturePolygon aperture, int subdivisions, double[] matrix, AperturePolygon.ClipDepth depth) {
        Objects.requireNonNull(aperture, "aperture");
        AperturePolygon.requireViewProjection(matrix, depth);
        Builder builder = new Builder(8);
        double[] plane = new double[8];
        double[] work = AperturePolygon.clipWork();
        double[] device = new double[work.length / 2];
        if (aperture.hasShape()) {
            ShapeMesh mesh = aperture.mesh(subdivisions);
            float[] positions = mesh.positions();
            int[] indices = mesh.indices();
            for (int index = 0; index < indices.length; index++) {
                int corner = index % 3;
                plane[corner * 2] = positions[indices[index] * 2];
                plane[corner * 2 + 1] = positions[indices[index] * 2 + 1];
                if (corner == 2) {
                    builder.add(device, 0, aperture.projectDevice(plane, 3, matrix, depth, work, device));
                }
            }
        } else {
            for (AperturePolygon.Rectangle rectangle : aperture.rectangles()) {
                plane[0] = rectangle.minColumn();
                plane[1] = rectangle.minRow();
                plane[2] = rectangle.maxColumn();
                plane[3] = rectangle.minRow();
                plane[4] = rectangle.maxColumn();
                plane[5] = rectangle.maxRow();
                plane[6] = rectangle.minColumn();
                plane[7] = rectangle.maxRow();
                builder.add(device, 0, aperture.projectDevice(plane, 4, matrix, depth, work, device));
            }
        }
        return builder.build();
    }

    /** The child opening's coverage under its own matrix on the same screen, seen through this coverage. */
    public ApertureCoverage through(AperturePolygon child, int subdivisions, double[] matrix, AperturePolygon.ClipDepth depth) {
        if (isEmpty()) {
            Objects.requireNonNull(child, "child");
            AperturePolygon.requireViewProjection(matrix, depth);
            return EMPTY;
        }
        return of(child, subdivisions, matrix, depth).intersect(this);
    }

    /** The screen area both coverages cover: the pairwise convex intersections of their pieces. */
    public ApertureCoverage intersect(ApertureCoverage other) {
        Objects.requireNonNull(other, "other");
        if (isEmpty() || other.isEmpty()) {
            return EMPTY;
        }
        double minX = Math.max(bounds.minU(), other.bounds.minU());
        double minY = Math.max(bounds.minV(), other.bounds.minV());
        double maxX = Math.min(bounds.maxU(), other.bounds.maxU());
        double maxY = Math.min(bounds.maxV(), other.bounds.maxV());
        if (!(minX < maxX && minY < maxY)) {
            return EMPTY;
        }
        int grid = Math.clamp((long) Math.ceil(Math.sqrt(other.pieces)), 1, MAX_GRID);
        double cellWidth = (maxX - minX) / grid;
        double cellHeight = (maxY - minY) / grid;
        int[] cellStarts = new int[grid * grid + 1];
        int[] range = new int[4];
        for (int piece = 0; piece < other.pieces; piece++) {
            if (other.cells(piece, minX, minY, maxX, maxY, cellWidth, cellHeight, grid, range)) {
                for (int row = range[1]; row <= range[3]; row++) {
                    for (int column = range[0]; column <= range[2]; column++) {
                        cellStarts[row * grid + column + 1]++;
                    }
                }
            }
        }
        for (int cell = 0; cell < grid * grid; cell++) {
            cellStarts[cell + 1] += cellStarts[cell];
        }
        int[] entries = new int[cellStarts[grid * grid]];
        int[] filled = Arrays.copyOf(cellStarts, grid * grid);
        for (int piece = 0; piece < other.pieces; piece++) {
            if (other.cells(piece, minX, minY, maxX, maxY, cellWidth, cellHeight, grid, range)) {
                for (int row = range[1]; row <= range[3]; row++) {
                    for (int column = range[0]; column <= range[2]; column++) {
                        entries[filled[row * grid + column]++] = piece;
                    }
                }
            }
        }
        int[] visited = new int[other.pieces];
        Builder builder = new Builder(Math.max(pieces, other.pieces));
        ConvexClip clip = new ConvexClip();
        for (int piece = 0; piece < pieces; piece++) {
            if (!cells(piece, minX, minY, maxX, maxY, cellWidth, cellHeight, grid, range)) {
                continue;
            }
            for (int row = range[1]; row <= range[3]; row++) {
                for (int column = range[0]; column <= range[2]; column++) {
                    int cell = row * grid + column;
                    for (int entry = cellStarts[cell]; entry < cellStarts[cell + 1]; entry++) {
                        int candidate = entries[entry];
                        if (visited[candidate] == piece + 1) {
                            continue;
                        }
                        visited[candidate] = piece + 1;
                        if (overlaps(boxes, piece, other.boxes, candidate)) {
                            int count = clip.clip(points, starts[piece], starts[piece + 1] - starts[piece],
                                other.points, other.starts[candidate], other.starts[candidate + 1] - other.starts[candidate]);
                            builder.add(clip.result, 0, count);
                        }
                    }
                }
            }
        }
        return builder.build();
    }

    /** The covered fraction of the screen, in [0, 1]. */
    public double fraction() {
        return Math.clamp(area / SCREEN_AREA, 0.0D, 1.0D);
    }

    public boolean isEmpty() {
        return pieces == 0;
    }

    /** The disjoint convex pieces the coverage is made of. */
    public int pieces() {
        return pieces;
    }

    /** The device-space box around every piece, x as u and y as v; {@link Bounds2#EMPTY} when empty. */
    public Bounds2 bounds() {
        return bounds;
    }

    private boolean cells(int piece, double minX, double minY, double maxX, double maxY, double cellWidth, double cellHeight, int grid,
                          int[] range) {
        int box = piece * 4;
        if (boxes[box] > maxX || boxes[box + 1] > maxY || boxes[box + 2] < minX || boxes[box + 3] < minY) {
            return false;
        }
        range[0] = cell(boxes[box], minX, cellWidth, grid);
        range[1] = cell(boxes[box + 1], minY, cellHeight, grid);
        range[2] = cell(boxes[box + 2], minX, cellWidth, grid);
        range[3] = cell(boxes[box + 3], minY, cellHeight, grid);
        return true;
    }

    private static int cell(double value, double min, double size, int grid) {
        return Math.clamp((long) Math.floor((value - min) / size), 0, grid - 1);
    }

    private static boolean overlaps(double[] first, int firstPiece, double[] second, int secondPiece) {
        int a = firstPiece * 4;
        int b = secondPiece * 4;
        return first[a] < second[b + 2] && second[b] < first[a + 2] && first[a + 1] < second[b + 3] && second[b + 1] < first[a + 3];
    }

    /** Collects counter-clockwise pieces with their boxes and area, skipping degenerate and non-finite ones. */
    private static final class Builder {
        private double[] points;
        private int[] starts;
        private double[] boxes;
        private int pieces;
        private int used;
        private double area;
        private double minX = Double.POSITIVE_INFINITY;
        private double minY = Double.POSITIVE_INFINITY;
        private double maxX = Double.NEGATIVE_INFINITY;
        private double maxY = Double.NEGATIVE_INFINITY;

        private Builder(int expectedPieces) {
            points = new double[expectedPieces * 8];
            starts = new int[expectedPieces + 1];
            boxes = new double[expectedPieces * 4];
        }

        private void add(double[] source, int offset, int count) {
            if (count < 3) {
                return;
            }
            double twiceArea = 0.0D;
            int previous = offset + (count - 1) * 2;
            for (int vertex = 0; vertex < count; vertex++) {
                int at = offset + vertex * 2;
                twiceArea += source[previous] * source[at + 1] - source[at] * source[previous + 1];
                previous = at;
            }
            double pieceArea = Math.abs(twiceArea) * 0.5D;
            if (!(pieceArea > MIN_PIECE_AREA) || !Double.isFinite(pieceArea)) {
                return;
            }
            if (used + count * 2 > points.length) {
                points = Arrays.copyOf(points, Math.max(points.length * 2, used + count * 2));
            }
            if (pieces + 2 > starts.length) {
                starts = Arrays.copyOf(starts, starts.length * 2);
                boxes = Arrays.copyOf(boxes, (starts.length - 1) * 4);
            }
            double pieceMinX = Double.POSITIVE_INFINITY;
            double pieceMinY = Double.POSITIVE_INFINITY;
            double pieceMaxX = Double.NEGATIVE_INFINITY;
            double pieceMaxY = Double.NEGATIVE_INFINITY;
            for (int vertex = 0; vertex < count; vertex++) {
                int at = offset + (twiceArea > 0.0D ? vertex : count - 1 - vertex) * 2;
                double x = source[at];
                double y = source[at + 1];
                points[used++] = x;
                points[used++] = y;
                pieceMinX = Math.min(pieceMinX, x);
                pieceMinY = Math.min(pieceMinY, y);
                pieceMaxX = Math.max(pieceMaxX, x);
                pieceMaxY = Math.max(pieceMaxY, y);
            }
            boxes[pieces * 4] = pieceMinX;
            boxes[pieces * 4 + 1] = pieceMinY;
            boxes[pieces * 4 + 2] = pieceMaxX;
            boxes[pieces * 4 + 3] = pieceMaxY;
            minX = Math.min(minX, pieceMinX);
            minY = Math.min(minY, pieceMinY);
            maxX = Math.max(maxX, pieceMaxX);
            maxY = Math.max(maxY, pieceMaxY);
            area += pieceArea;
            pieces++;
            starts[pieces] = used / 2;
        }

        private ApertureCoverage build() {
            return pieces == 0 ? EMPTY : new ApertureCoverage(points, starts, boxes, pieces, area, new Bounds2(minX, minY, maxX, maxY));
        }
    }

    /** Clips one counter-clockwise convex polygon by another, keeping the part left of every clip edge. */
    private static final class ConvexClip {
        private double[] result = new double[32];
        private double[] spare = new double[32];

        private int clip(double[] subject, int subjectStart, int subjectCount, double[] clipper, int clipperStart, int clipperCount) {
            ensure(subjectCount + clipperCount);
            System.arraycopy(subject, subjectStart * 2, result, 0, subjectCount * 2);
            int count = subjectCount;
            for (int edge = 0; edge < clipperCount && count > 0; edge++) {
                int from = (clipperStart + (edge + clipperCount - 1) % clipperCount) * 2;
                int to = (clipperStart + edge) * 2;
                double edgeX = clipper[to] - clipper[from];
                double edgeY = clipper[to + 1] - clipper[from + 1];
                double originX = clipper[from];
                double originY = clipper[from + 1];
                int written = 0;
                int previous = (count - 1) * 2;
                double previousSide = edgeX * (result[previous + 1] - originY) - edgeY * (result[previous] - originX);
                for (int vertex = 0; vertex < count; vertex++) {
                    int at = vertex * 2;
                    double side = edgeX * (result[at + 1] - originY) - edgeY * (result[at] - originX);
                    if ((previousSide >= 0.0D) != (side >= 0.0D)) {
                        double t = previousSide / (previousSide - side);
                        spare[written * 2] = result[previous] + (result[at] - result[previous]) * t;
                        spare[written * 2 + 1] = result[previous + 1] + (result[at + 1] - result[previous + 1]) * t;
                        written++;
                    }
                    if (side >= 0.0D) {
                        spare[written * 2] = result[at];
                        spare[written * 2 + 1] = result[at + 1];
                        written++;
                    }
                    previous = at;
                    previousSide = side;
                }
                double[] swap = result;
                result = spare;
                spare = swap;
                count = written;
            }
            return count;
        }

        private void ensure(int vertices) {
            if (vertices * 2 > result.length) {
                result = new double[vertices * 4];
                spare = new double[vertices * 4];
            }
        }
    }
}
