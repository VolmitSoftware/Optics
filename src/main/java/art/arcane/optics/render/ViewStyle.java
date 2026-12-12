package art.arcane.optics.render;

/**
 * How an aperture shows its view: as a grid of cells, captured on a cadence, held, or trailing earlier captures. A view is
 * captured into a surface spanning the aperture's bounding rectangle and drawn from it every frame.
 * <ul>
 *   <li>grid: {@code gridColumns x gridRows} cells, or none unless both are set;</li>
 *   <li>filter: hard cells, or linear between cell centres;</li>
 *   <li>frame ratio: the share of frames that capture, in {@code (0, 1]};</li>
 *   <li>max Hz: captures per second at most, {@code 0} for no cap;</li>
 *   <li>hold: keep the current capture until released;</li>
 *   <li>trail half-life: seconds for a capture to cover half of what was there, {@code 0} to replace it.</li>
 * </ul>
 */
public record ViewStyle(int gridColumns, int gridRows, Filter filter, float frameRatio, float maxHz, boolean hold, float trailHalfLife) {
    public static final int MAX_GRID = 512;
    public static final float MIN_FRAME_RATIO = 1.0F / 1024.0F;
    public static final float MIN_HZ = 0.05F;
    public static final float MAX_HZ = 240.0F;
    public static final float MAX_TRAIL_HALF_LIFE = 30.0F;
    /** The longer side of the surface of a style without a grid. */
    public static final int MAX_SURFACE = 512;
    public static final ViewStyle NONE = new ViewStyle(0, 0, Filter.NEAREST, 1.0F, 0.0F, false, 0.0F);

    public enum Filter {
        NEAREST,
        SMOOTH
    }

    public record SurfaceSize(int columns, int rows) {
    }

    public ViewStyle {
        gridColumns = Math.clamp(gridColumns, 0, MAX_GRID);
        gridRows = Math.clamp(gridRows, 0, MAX_GRID);
        filter = filter == null ? Filter.NEAREST : filter;
        frameRatio = Float.isFinite(frameRatio) ? Math.clamp(frameRatio, MIN_FRAME_RATIO, 1.0F) : 1.0F;
        maxHz = Float.isFinite(maxHz) && maxHz > 0.0F ? Math.clamp(maxHz, MIN_HZ, MAX_HZ) : 0.0F;
        trailHalfLife = Float.isFinite(trailHalfLife) ? Math.clamp(trailHalfLife, 0.0F, MAX_TRAIL_HALF_LIFE) : 0.0F;
    }

    public static boolean valid(int gridColumns, int gridRows, int filter, float frameRatio, float maxHz, boolean hold, float trailHalfLife) {
        return gridColumns >= 0 && gridColumns <= MAX_GRID && gridRows >= 0 && gridRows <= MAX_GRID
            && filter >= 0 && filter < Filter.values().length
            && frameRatio >= MIN_FRAME_RATIO && frameRatio <= 1.0F
            && (maxHz == 0.0F || maxHz >= MIN_HZ && maxHz <= MAX_HZ)
            && trailHalfLife >= 0.0F && trailHalfLife <= MAX_TRAIL_HALF_LIFE;
    }

    /** Whether the aperture shows its live view: no grid, every frame, no hold, no trail. The filter alone changes nothing. */
    public boolean isNone() {
        return !grid() && frameRatio >= 1.0F && maxHz == 0.0F && !hold && trailHalfLife == 0.0F;
    }

    public boolean grid() {
        return gridColumns > 0 && gridRows > 0;
    }

    /** The weight a capture taken {@code seconds} after the previous one is blended over it with. */
    public double trailWeight(double seconds) {
        if (trailHalfLife <= 0.0F || !Double.isFinite(seconds)) {
            return 1.0D;
        }
        return 1.0D - Math.pow(2.0D, -Math.max(0.0D, seconds) / trailHalfLife);
    }

    /** The texels of the surface for an aperture rectangle of {@code width x height}: the grid, or its aspect at {@link #MAX_SURFACE}. */
    public SurfaceSize surfaceSize(double width, double height) {
        if (grid()) {
            return new SurfaceSize(gridColumns, gridRows);
        }
        if (!(width > 0.0D) || !(height > 0.0D) || !Double.isFinite(width) || !Double.isFinite(height)) {
            return new SurfaceSize(MAX_SURFACE, MAX_SURFACE);
        }
        if (width >= height) {
            return new SurfaceSize(MAX_SURFACE, Math.max(1, (int) Math.round(MAX_SURFACE * height / width)));
        }
        return new SurfaceSize(Math.max(1, (int) Math.round(MAX_SURFACE * width / height)), MAX_SURFACE);
    }

    public ViewStyle withGrid(int columns, int rows) {
        return new ViewStyle(columns, rows, filter, frameRatio, maxHz, hold, trailHalfLife);
    }

    public ViewStyle withFilter(Filter value) {
        return new ViewStyle(gridColumns, gridRows, value, frameRatio, maxHz, hold, trailHalfLife);
    }

    public ViewStyle withFrameRatio(float value) {
        return new ViewStyle(gridColumns, gridRows, filter, value, maxHz, hold, trailHalfLife);
    }

    public ViewStyle withMaxHz(float value) {
        return new ViewStyle(gridColumns, gridRows, filter, frameRatio, value, hold, trailHalfLife);
    }

    public ViewStyle withHold(boolean value) {
        return new ViewStyle(gridColumns, gridRows, filter, frameRatio, maxHz, value, trailHalfLife);
    }

    public ViewStyle withTrailHalfLife(float value) {
        return new ViewStyle(gridColumns, gridRows, filter, frameRatio, maxHz, hold, value);
    }
}
