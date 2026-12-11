package art.arcane.optics.render.table;

import java.util.Arrays;

/**
 * The recursion levels of a projection table: rows sorted by depth, so level {@code d} is the row range
 * {@code [start(d), end(d))}. A frame drawn in place resolves ownership one level at a time, parents before children,
 * so its pass count follows the deepest level, not the number of projections.
 */
public final class ProjectionLevels {
    private final int[] starts;

    private ProjectionLevels(int[] starts) {
        this.starts = starts;
    }

    /** The levels of {@code rows} rows whose depths are {@code depths[0..rows)}, which must not decrease and start at 0. */
    public static ProjectionLevels of(int[] depths, int rows) {
        if (rows < 0 || rows > depths.length) {
            throw new IllegalArgumentException("Row count " + rows + " outside the " + depths.length + " depths given");
        }
        if (rows == 0) {
            return new ProjectionLevels(new int[] {0});
        }
        if (depths[0] != 0) {
            throw new IllegalArgumentException("The first row must lie at depth 0, not " + depths[0]);
        }
        int levels = depths[rows - 1] + 1;
        int[] starts = new int[levels + 1];
        int level = 0;
        for (int row = 1; row < rows; row++) {
            int depth = depths[row];
            if (depth < level || depth > level + 1) {
                throw new IllegalArgumentException("Row " + row + " at depth " + depth + " follows depth " + level);
            }
            if (depth == level + 1) {
                level = depth;
                starts[level] = row;
            }
        }
        starts[levels] = rows;
        return new ProjectionLevels(starts);
    }

    public int count() {
        return starts.length - 1;
    }

    public int start(int level) {
        return starts[checked(level)];
    }

    public int end(int level) {
        return starts[checked(level) + 1];
    }

    private int checked(int level) {
        if (level < 0 || level >= count()) {
            throw new IndexOutOfBoundsException("Level " + level + " outside " + count() + " levels");
        }
        return level;
    }

    @Override
    public String toString() {
        return "ProjectionLevels" + Arrays.toString(starts);
    }
}
