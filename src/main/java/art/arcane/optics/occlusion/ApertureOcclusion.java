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
     * A complete layer suffices. Partial layers can narrow the cone for subsequent
     * tests, so overlapping walls at different depths can also prove occlusion.
     */
    public static boolean hidden(Vec3d eye, Box bounds, Opaque blocks) {
        return valid(eye, bounds) && (covered(eye, bounds, blocks, 0, eye.x())
            || covered(eye, bounds, blocks, 1, eye.y()) || covered(eye, bounds, blocks, 2, eye.z()));
    }

    /**
     * A reflected or teleported eye can sit behind terrain that the renderer clips away.
     * Project from the virtual eye but only count blockers beyond the exit plane.
     * The normal must be a unit vector pointing into the visible half-space.
     */
    public static boolean hiddenBeyond(Vec3d eye, Box bounds, Vec3d point, Vec3d normal, Opaque blocks) {
        int axis = normal.x() != 0 ? 0 : normal.y() != 0 ? 1 : 2;
        double direction = normal.component(axis);
        double clip = point.component(axis);
        if (!valid(eye, bounds) || !inRange(clip)) return false;
        if (normal.component((axis + 1) % 3) != 0 || normal.component((axis + 2) % 3) != 0) {
            return tilted(eye, bounds, point, normal, blocks);
        }
        if (Math.abs(direction) != 1.0 || direction * (clip - eye.component(axis)) < 0) {
            return false;
        }
        double nearest = direction > 0 ? bounds.min(axis) : bounds.max(axis);
        return direction * (nearest - clip) >= 1 + NEAR_MARGIN && covered(eye, bounds, blocks, axis, clip);
    }

    private static boolean tilted(Vec3d eye, Box bounds, Vec3d point, Vec3d normal, Opaque blocks) {
        if (!normal.isFinite() || Math.abs(normal.lengthSquared() - 1) > 1e-8) return false;
        double behind = 0;
        double beyond = 0;
        double margin = NEAR_MARGIN;
        for (int axis = 0; axis < 3; axis++) {
            double n = normal.component(axis);
            double p = point.component(axis);
            if (!inRange(p)) return false;
            behind += n * (p - eye.component(axis));
            beyond += n * ((n > 0 ? bounds.min(axis) : bounds.max(axis)) - p);
            // Leave room for an entire blocker between its ray sample and the plane.
            margin += Math.abs(n);
        }
        if (behind < 0 || beyond <= margin) return false;

        // Signed distance varies linearly along each ray. At this fraction even
        // the nearest corner has cleared the exit. Pick the axis with the most
        // complete layers left after the furthest corner has reached that fraction.
        double fraction = (behind + margin) / (behind + beyond);
        int best = -1;
        double start = 0;
        double span = 1 + NEAR_MARGIN;
        for (int axis = 0; axis < 3; axis++) {
            double origin = eye.component(axis);
            int step = origin < bounds.min(axis) ? 1 : -1;
            double far = step > 0 ? bounds.max(axis) : bounds.min(axis);
            double near = step > 0 ? bounds.min(axis) : bounds.max(axis);
            double cut = origin + (far - origin) * fraction;
            double remaining = step * (near - cut);
            if (remaining > span) {
                best = axis;
                start = cut;
                span = remaining;
            }
        }
        return best >= 0 && covered(eye, bounds, blocks, best, start);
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
        double midU = (minU + maxU) * .5;
        double midV = (minV + maxV) * .5;
        int budget = READS_PER_AXIS;
        int first = (int) Math.floor(start) + step;
        for (int layer = first; budget > 0; layer += step) {
            double distance = step * (layer + .5 - origin);
            if (distance + .5 > near) {
                return false;
            }
            if (step * (layer + .5 - start) - .5 < NEAR_MARGIN) {
                continue;
            }
            // A single open cell rules out a complete layer. Probe the centre
            // ray first so open space and aligned windows take one read each.
            int probeU = (int) Math.floor(a + distance * midU);
            int probeV = (int) Math.floor(b + distance * midV);
            budget--;
            if (!solid(blocks, axis, layer, probeU, probeV)) continue;
            int left = (int) Math.floor(a + distance * minU - EDGE_MARGIN);
            int right = (int) Math.floor(a + distance * maxU + EDGE_MARGIN);
            int bottom = (int) Math.floor(b + distance * minV - EDGE_MARGIN);
            int top = (int) Math.floor(b + distance * maxV + EDGE_MARGIN);
            if ((right - (double) left + 1) * (top - (double) bottom + 1) > budget + 1) {
                return false;
            }
            if (left == right && bottom == top) return true;

            int gapLeft = Integer.MAX_VALUE;
            int gapRight = Integer.MIN_VALUE;
            int gapBottom = Integer.MAX_VALUE;
            int gapTop = Integer.MIN_VALUE;
            for (int i = left; i <= right; i++) {
                for (int j = bottom; j <= top; j++) {
                    if (i == probeU && j == probeV) continue;
                    budget--;
                    if (solid(blocks, axis, layer, i, j)) continue;
                    gapLeft = Math.min(gapLeft, i);
                    gapRight = i;
                    gapBottom = Math.min(gapBottom, j);
                    gapTop = Math.max(gapTop, j);
                }
            }
            if (gapLeft > gapRight) return true;

            // Every surviving ray passes through a gap. Bound all gaps together,
            // expanding their edges so that grazing rays always remain candidates.
            double u0 = Math.max(minU, (gapLeft - a - EDGE_MARGIN) / distance);
            double u1 = Math.min(maxU, (gapRight + 1.0 - a + EDGE_MARGIN) / distance);
            double v0 = Math.max(minV, (gapBottom - b - EDGE_MARGIN) / distance);
            double v1 = Math.min(maxV, (gapTop + 1.0 - b + EDGE_MARGIN) / distance);
            if (u0 > u1 || v0 > v1) return false;
            if (u0 > minU || u1 < maxU || v0 > minV || v1 < maxV) {
                minU = u0;
                maxU = u1;
                minV = v0;
                maxV = v1;
                midU = (u0 + u1) * .5;
                midV = (v0 + v1) * .5;
                // The old centre ray may no longer be part of the cone. Revisit
                // earlier layers without replenishing the original read budget.
                layer = first - step;
            }
        }
        return false;
    }

    private static boolean solid(Opaque blocks, int axis, int layer, int u, int v) {
        return switch (axis) {
            case 0 -> blocks.fullCube(layer, u, v);
            case 1 -> blocks.fullCube(v, layer, u);
            default -> blocks.fullCube(u, v, layer);
        };
    }

    private static double lower(double offset, double near, double far) {
        return offset / (offset < 0 ? near : far);
    }
}
