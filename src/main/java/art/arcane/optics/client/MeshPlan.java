package art.arcane.optics.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import art.arcane.optics.math.Vec3d;
import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.math.BlockBox;
import art.arcane.optics.math.Box;
import art.arcane.optics.math.Face;
import art.arcane.optics.frame.OpticTransform;

public final class MeshPlan {
    private MeshPlan() {
    }

    public static BlockBox bounds(ApertureDescriptor geometry) {
        Box area = geometry.apertureArea();
        int[] min = {(int) Math.floor(area.getXa()), (int) Math.floor(area.getYa()), (int) Math.floor(area.getZa())};
        int[] max = {(int) Math.floor(area.getXb()), (int) Math.floor(area.getYb()), (int) Math.floor(area.getZb())};
        Face normal = geometry.facingDirection();
        int axis = normal.axisIndex();
        int step = (normal.x() + normal.y() + normal.z()) * (geometry.frontSide() ? -1 : 1);
        for (int i = 0; i < 3; i++) {
            if (i != axis) {
                min[i] -= geometry.depthBlocks();
                max[i] += geometry.depthBlocks();
            } else if (step > 0) {
                max[i] += geometry.depthBlocks();
            } else {
                min[i] -= geometry.depthBlocks();
            }
        }
        return BlockBox.spanning(min[0], min[1], min[2], max[0], max[1], max[2]);
    }

    public static BlockBox bounds(ApertureDescriptor geometry, Extent extent) {
        return extent.clamp(bounds(geometry));
    }

    public static int capacity(ApertureDescriptor geometry) {
        return capacity(bounds(geometry));
    }

    public static int capacity(BlockBox box) {
        long x = (((long) box.minX() + box.sizeX() - 1) >> 4) - (box.minX() >> 4) + 1;
        long y = (((long) box.minY() + box.sizeY() - 1) >> 4) - (box.minY() >> 4) + 1;
        long z = (((long) box.minZ() + box.sizeZ() - 1) >> 4) - (box.minZ() >> 4) + 1;
        return Math.toIntExact(x * y * z);
    }

    /**
     * The largest depth whose {@link #bounds} still lie inside {@code content}, at most the geometry's own depth. Null
     * content covers the whole plan; content that misses the aperture's near face reaches nothing.
     */
    public static int reach(ApertureDescriptor geometry, BlockBox content) {
        int depth = geometry.depthBlocks();
        if (content == null) {
            return depth;
        }
        if (content.cells() == 0L) {
            return 0;
        }
        Box area = geometry.apertureArea();
        int[] min = {(int) Math.floor(area.getXa()), (int) Math.floor(area.getYa()), (int) Math.floor(area.getZa())};
        int[] max = {(int) Math.floor(area.getXb()), (int) Math.floor(area.getYb()), (int) Math.floor(area.getZb())};
        int[] contentMin = {content.minX(), content.minY(), content.minZ()};
        int[] contentMax = {content.maxX(), content.maxY(), content.maxZ()};
        Face normal = geometry.facingDirection();
        int axis = normal.axisIndex();
        int step = (normal.x() + normal.y() + normal.z()) * (geometry.frontSide() ? -1 : 1);
        int reach = depth;
        for (int i = 0; i < 3; i++) {
            int below = min[i] - contentMin[i];
            int above = contentMax[i] - max[i];
            if (i == axis && (step > 0 ? below : above) < 0) {
                return 0;
            }
            if (i != axis || step < 0) {
                reach = Math.min(reach, below);
            }
            if (i != axis || step > 0) {
                reach = Math.min(reach, above);
            }
        }
        return Math.max(0, reach);
    }

    /**
     * The part of {@code bounds}, the geometry's own bounds or a clamp of them, that a plan cut to {@code reach} still
     * covers; {@link BlockBox#EMPTY} when the two share no cell.
     */
    public static BlockBox reached(ApertureDescriptor geometry, BlockBox bounds, int reach) {
        if (reach >= geometry.depthBlocks()) {
            return bounds;
        }
        BlockBox cut = bounds(geometry.withDepth(reach));
        return BlockBox.spanning(Math.max(bounds.minX(), cut.minX()), Math.max(bounds.minY(), cut.minY()),
            Math.max(bounds.minZ(), cut.minZ()), Math.min(bounds.maxX(), cut.maxX()), Math.min(bounds.maxY(), cut.maxY()),
            Math.min(bounds.maxZ(), cut.maxZ()));
    }

    public static List<Section> visible(ApertureDescriptor geometry, Vec3d eye) {
        return visible(geometry, bounds(geometry), eye);
    }

    /** Plans the sections of {@code bounds}, which is the geometry's own bounds or a clamp of them. */
    public static List<Section> visible(ApertureDescriptor geometry, BlockBox bounds, Vec3d eye) {
        Box area = geometry.apertureArea();
        double[] eyeAt = {eye.x(), eye.y(), eye.z()};
        double[] apertureMin = {area.getXa(), area.getYa(), area.getZa()};
        double[] apertureMax = {area.getXb(), area.getYb(), area.getZb()};
        int[] min = {bounds.minX() >> 4, bounds.minY() >> 4, bounds.minZ() >> 4};
        int[] max = {(bounds.minX() + bounds.sizeX() - 1) >> 4, (bounds.minY() + bounds.sizeY() - 1) >> 4,
            (bounds.minZ() + bounds.sizeZ() - 1) >> 4};
        Face normal = geometry.facingDirection();
        int axis = normal.axisIndex();
        int right = (axis + 1) % 3;
        int up = (axis + 2) % 3;
        double plane = geometry.planeCoordinate();
        double denominator = plane - eyeAt[axis];
        ArrayList<Section> selected = new ArrayList<Section>();
        int[][] rows = new int[max[axis] - min[axis] + 1][];
        for (int n = min[axis]; n <= max[axis]; n++) {
            int[] rowMin = min.clone();
            int[] rowMax = max.clone();
            if (Math.abs(denominator) > 0.05) {
                double scaleA = ((n << 4) - eyeAt[axis]) / denominator;
                double scaleB = ((n << 4) + 16 - eyeAt[axis]) / denominator;
                for (int lateral : new int[] {right, up}) {
                    double pad = geometry.aperturePadding() + 1;
                    double low = Double.POSITIVE_INFINITY;
                    double high = Double.NEGATIVE_INFINITY;
                    for (double scale : new double[] {scaleA, scaleB}) {
                        double a = eyeAt[lateral] + (apertureMin[lateral] - pad - eyeAt[lateral]) * scale;
                        double b = eyeAt[lateral] + (apertureMax[lateral] + pad - eyeAt[lateral]) * scale;
                        low = Math.min(low, Math.min(a, b));
                        high = Math.max(high, Math.max(a, b));
                    }
                    rowMin[lateral] = Math.max(min[lateral], ((int) Math.floor(low) >> 4) - 1);
                    rowMax[lateral] = Math.min(max[lateral], ((int) Math.floor(high) >> 4) + 1);
                }
            }
            rows[n - min[axis]] = new int[] {rowMin[right], rowMax[right], rowMin[up], rowMax[up]};
            int[] coordinate = new int[3];
            coordinate[axis] = n;
            for (int r = rowMin[right]; r <= rowMax[right]; r++) {
                coordinate[right] = r;
                for (int u = rowMin[up]; u <= rowMax[up]; u++) {
                    coordinate[up] = u;
                    double dx = (coordinate[0] << 4) + 8 - eye.x();
                    double dy = (coordinate[1] << 4) + 8 - eye.y();
                    double dz = (coordinate[2] << 4) + 8 - eye.z();
                    double distance = dx * dx + dy * dy + dz * dz;
                    selected.add(new Section(coordinate[0], coordinate[1], coordinate[2], distance));
                }
            }
        }
        int[] nearbyMin = new int[3];
        int[] nearbyMax = new int[3];
        for (int i = 0; i < 3; i++) {
            nearbyMin[i] = Math.max(min[i], ((int) Math.floor(apertureMin[i]) - 32) >> 4);
            nearbyMax[i] = Math.min(max[i], ((int) Math.floor(apertureMax[i]) + 32) >> 4);
        }
        int[] coordinate = new int[3];
        for (int x = nearbyMin[0]; x <= nearbyMax[0]; x++) {
            coordinate[0] = x;
            for (int y = nearbyMin[1]; y <= nearbyMax[1]; y++) {
                coordinate[1] = y;
                for (int z = nearbyMin[2]; z <= nearbyMax[2]; z++) {
                    coordinate[2] = z;
                    int[] row = rows[coordinate[axis] - min[axis]];
                    if (coordinate[right] < row[0] || coordinate[right] > row[1]
                        || coordinate[up] < row[2] || coordinate[up] > row[3]) {
                        double dx = (x << 4) + 8 - eye.x();
                        double dy = (y << 4) + 8 - eye.y();
                        double dz = (z << 4) + 8 - eye.z();
                        selected.add(new Section(x, y, z, dx * dx + dy * dy + dz * dz));
                    }
                }
            }
        }
        selected.sort(Comparator.comparingDouble(Section::distance));
        return selected;
    }

    public record Section(int x, int y, int z, double distance) {
        public BlockBox clip() {
            return new BlockBox(x << 4, y << 4, z << 4, 16, 16, 16);
        }

        public Coordinate coordinate() {
            return new Coordinate(x, y, z);
        }
    }

    public record Coordinate(int x, int y, int z) {
    }

    /** The view-space cells, along one axis, that can hold content; {@link #NONE} leaves the plan unbounded. */
    public record Extent(int axis, int min, int max) {
        public static final Extent NONE = new Extent(-1, 0, 0);

        public Extent {
            if (axis < -1 || axis > 2 || axis >= 0 && min >= max) {
                throw new IllegalArgumentException("Invalid mesh extent " + axis + " " + min + ".." + max);
            }
        }

        /**
         * Finds the view cells whose source cell, as {@code viewToSource} samples it, lies in the vertical range
         * {@code [minY, maxY)} of the source.
         */
        public static Extent vertical(OpticTransform viewToSource, int minY, int maxY) {
            if (minY >= maxY) {
                return NONE;
            }
            int base = sourceY(viewToSource, -1, 0);
            int axis = -1;
            for (int candidate = 0; candidate < 3 && axis < 0; candidate++) {
                if (sourceY(viewToSource, candidate, 1) != base) {
                    axis = candidate;
                }
            }
            if (axis < 0) {
                return NONE;
            }
            double[] view = new double[3];
            OpticTransform sourceToView = viewToSource.inverse();
            sourceToView.pointInto(0.5D, minY + 0.5D, 0.5D, view);
            int low = (int) Math.floor(view[axis]);
            sourceToView.pointInto(0.5D, maxY - 0.5D, 0.5D, view);
            int high = (int) Math.floor(view[axis]);
            int first = Math.min(low, high);
            int last = Math.max(low, high);
            while (inside(viewToSource, axis, first - 1, minY, maxY)) {
                first--;
            }
            while (first <= last && !inside(viewToSource, axis, first, minY, maxY)) {
                first++;
            }
            while (inside(viewToSource, axis, last + 1, minY, maxY)) {
                last++;
            }
            while (last >= first && !inside(viewToSource, axis, last, minY, maxY)) {
                last--;
            }
            return first > last ? NONE : new Extent(axis, first, last + 1);
        }

        /** Clamps bounds to the extent; bounds the extent misses entirely are returned unchanged. */
        public BlockBox clamp(BlockBox bounds) {
            if (axis < 0) {
                return bounds;
            }
            int[] min = {bounds.minX(), bounds.minY(), bounds.minZ()};
            int[] max = {bounds.minX() + bounds.sizeX() - 1, bounds.minY() + bounds.sizeY() - 1, bounds.minZ() + bounds.sizeZ() - 1};
            int low = Math.max(min[axis], this.min);
            int high = Math.min(max[axis], this.max - 1);
            if (low > high) {
                return bounds;
            }
            min[axis] = low;
            max[axis] = high;
            return BlockBox.spanning(min[0], min[1], min[2], max[0], max[1], max[2]);
        }

        private static boolean inside(OpticTransform viewToSource, int axis, int coordinate, int minY, int maxY) {
            int y = sourceY(viewToSource, axis, coordinate);
            return y >= minY && y < maxY;
        }

        private static int sourceY(OpticTransform viewToSource, int axis, int coordinate) {
            double[] source = new double[3];
            viewToSource.snappedPointInto(axis == 0 ? coordinate + 0.5D : 0.5D, axis == 1 ? coordinate + 0.5D : 0.5D,
                axis == 2 ? coordinate + 0.5D : 0.5D, source);
            return (int) Math.floor(source[1]);
        }
    }
}
