package art.arcane.optics.render;

/**
 * How large a portal view renders relative to the image it is composited into. A root view shaded by a shader pack
 * renders at {@code shadedScale} of the screen; a view seen through another renders at {@code nestedScale} of the view
 * it is seen through, so each level of nesting scales again. Out-of-range scales are clamped, and non-finite ones fall
 * back to the defaults.
 */
public record ViewResolution(double shadedScale, double nestedScale) {
    public static final double MIN_SHADED_SCALE = 0.5D;
    public static final double MIN_NESTED_SCALE = 0.25D;
    public static final double DEFAULT_SHADED_SCALE = 1.0D;
    public static final double DEFAULT_NESTED_SCALE = 0.5D;
    public static final ViewResolution DEFAULT = new ViewResolution(DEFAULT_SHADED_SCALE, DEFAULT_NESTED_SCALE);

    public ViewResolution {
        shadedScale = clamp(shadedScale, MIN_SHADED_SCALE, DEFAULT_SHADED_SCALE);
        nestedScale = clamp(nestedScale, MIN_NESTED_SCALE, DEFAULT_NESTED_SCALE);
    }

    /**
     * The pixel size along one axis of a view's target, for an image {@code imageSize} pixels across at nesting
     * {@code depth} (0 for a root view), drawn by a shader pack when {@code shaded}.
     */
    public int size(int imageSize, int depth, boolean shaded) {
        double scale = depth > 0 ? nestedScale : shaded ? shadedScale : 1.0D;
        return Math.max(1, (int) Math.round(imageSize * scale));
    }

    private static double clamp(double value, double min, double fallback) {
        return Double.isFinite(value) ? Math.max(min, Math.min(1.0D, value)) : fallback;
    }
}
