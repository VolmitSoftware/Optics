package art.arcane.optics.occlusion;

import art.arcane.optics.math.Box;
import art.arcane.optics.math.Vec3d;

/** Conservative visibility test for a whole aperture behind a voxel wall, floor or ceiling. */
public final class ApertureOcclusion {
    // Stop testing large or distant openings before a visibility check becomes a world scan.
    static final int READS_PER_AXIS = 128;
    private static final double EDGE_MARGIN = 0.01;
    private static final double NEAR_MARGIN = 0.2;

    private ApertureOcclusion() {}

    @FunctionalInterface
    public interface Opaque {
        /** True only for a loaded cell whose entire cube blocks the view. */
        boolean fullCube(int x, int y, int z);
    }

    /**
     * Returns true only if every ray from the eye to the box must meet an opaque cell.
     * Project the box onto a plane halfway through each intervening layer of cells.
     * One complete layer across the projected rectangle suffices. Missing or partially
     * covered layers, including diagonal arrangements, may leave an opening visible.
     */
    public static boolean hidden(Vec3d eye, Box bounds, Opaque blocks) {
        return valid(eye, bounds) && (covered(eye, bounds, blocks, 0, eye.x())
            || covered(eye, bounds, blocks, 1, eye.y()) || covered(eye, bounds, blocks, 2, eye.z()));
    }

    /**
     * A reflected or teleported eye can sit behind terrain that the renderer clips away.
     * Project from the virtual eye and start testing at the first complete layer on the
     * visible side of an axis-aligned exit. An unknown or tilted clip plane fails open.
     */
    public static boolean hiddenBeyond(Vec3d eye, Box bounds, Vec3d point, Vec3d normal, Opaque blocks) {
        int axis = normal.x() != 0 ? 0 : normal.y() != 0 ? 1 : 2;
        double direction = normal.component(axis);
        double clip = point.component(axis);
        if (Math.abs(direction) != 1.0 || normal.component((axis + 1) % 3) != 0 || normal.component((axis + 2) % 3) != 0
            || !inRange(clip) || !valid(eye, bounds) || direction * (clip - eye.component(axis)) < 0) {
            return false;
        }
        double nearest = direction > 0 ? bounds.min(axis) : bounds.max(axis);
        return direction * (nearest - clip) >= 1 + NEAR_MARGIN && covered(eye, bounds, blocks, axis, clip);
    }

    private static boolean valid(Vec3d eye, Box bounds) {
        for (int axis = 0; axis < 3; axis++) {
            if (!inRange(eye.component(axis)) || !inRange(bounds.min(axis)) || !inRange(bounds.max(axis))) {
                return false;
            }
        }
        return true;
    }

    private static boolean inRange(double coordinate) {
        return coordinate > Integer.MIN_VALUE + 2.0 && coordinate < Integer.MAX_VALUE - 2.0;
    }

    private static boolean covered(Vec3d eye, Box target, Opaque blocks, int axis, double start) {
        double origin = eye.component(axis);
        int step = origin < target.min(axis) ? 1 : -1;
        double near = step > 0 ? target.min(axis) - origin : origin - target.max(axis);
        if (near < 1 + NEAR_MARGIN) {
            return false;
        }
        double far = step > 0 ? target.max(axis) - origin : origin - target.min(axis);
        int u = (axis + 1) % 3;
        int v = (axis + 2) % 3;
        double a = eye.component(u);
        double b = eye.component(v);
        // Each coordinate is monotone in depth for a fixed numerator. The extrema
        // therefore occur at one of the near or far corners, including tilted boxes.
        double minU = lower(target.min(u) - a, near, far);
        double minV = lower(target.min(v) - b, near, far);
        double maxU = -lower(a - target.max(u), near, far);
        double maxV = -lower(b - target.max(v), near, far);
        int budget = READS_PER_AXIS;
        int layer = (int) Math.floor(start) + step;
        for (; budget > 0; layer += step) {
            double distance = step * (layer + .5 - origin);
            if (distance + .5 > near) {
                return false;
            }
            if (step * (layer + .5 - start) - .5 < NEAR_MARGIN) {
                continue;
            }
            int left = (int) Math.floor(a + distance * minU - EDGE_MARGIN);
            int right = (int) Math.floor(a + distance * maxU + EDGE_MARGIN);
            int bottom = (int) Math.floor(b + distance * minV - EDGE_MARGIN);
            int top = (int) Math.floor(b + distance * maxV + EDGE_MARGIN);
            if ((right - (double) left + 1) * (top - (double) bottom + 1) > budget) {
                return false;
            }
            boolean solid = true;
            for (int i = left; solid && i <= right; i++) {
                for (int j = bottom; j <= top; j++) {
                    budget--;
                    solid = switch (axis) {
                        case 0 -> blocks.fullCube(layer, i, j);
                        case 1 -> blocks.fullCube(j, layer, i);
                        default -> blocks.fullCube(i, j, layer);
                    };
                    if (!solid) break;
                }
            }
            if (solid) return true;
        }
        return false;
    }

    private static double lower(double offset, double near, double far) {
        return offset / (offset < 0 ? near : far);
    }
}
