package art.arcane.optics.aperture;

/**
 * A colour laid over the view an aperture shows. The surface shows {@code (1 - alpha) * view + alpha * rgb}, where for
 * the cosine {@code c} between the view ray and the aperture normal and {@code g = (1 - |c|)^5}:
 * <ul>
 *   <li>a mirror: {@code alpha = opacity * (1 - sheen * g)}, so the reflection gains at grazing angles;</li>
 *   <li>any other portal: {@code alpha = opacity + (1 - opacity) * sheen * g}, so the tint thickens at grazing angles.</li>
 * </ul>
 */
public record ApertureCoating(float opacity, float sheen, int rgb) {
    public static final float DEFAULT_OPACITY = 0.0F;
    public static final float DEFAULT_SHEEN = 0.0F;
    public static final int DEFAULT_RGB = 0x000000;
    public static final ApertureCoating NONE = new ApertureCoating(DEFAULT_OPACITY, DEFAULT_SHEEN, DEFAULT_RGB);

    public ApertureCoating {
        opacity = Float.isFinite(opacity) ? clamp(opacity) : DEFAULT_OPACITY;
        sheen = Float.isFinite(sheen) ? clamp(sheen) : DEFAULT_SHEEN;
        rgb &= 0xFFFFFF;
    }

    public static boolean valid(float opacity, float sheen, int rgb) {
        return opacity >= 0.0F && opacity <= 1.0F && sheen >= 0.0F && sheen <= 1.0F && (rgb & ~0xFFFFFF) == 0;
    }

    /** Whether the coating changes nothing: a mirror with no opacity, or a window with neither opacity nor sheen. */
    public boolean isNone(boolean mirror) {
        return opacity <= 0.0F && (mirror || sheen <= 0.0F);
    }

    public double alpha(double cosine, boolean mirror) {
        double c = Double.isFinite(cosine) ? Math.min(1.0D, Math.abs(cosine)) : 1.0D;
        double grazing = 1.0D - c;
        double squared = grazing * grazing;
        double fresnel = squared * squared * grazing;
        return mirror ? opacity * (1.0D - sheen * fresnel) : opacity + (1.0D - opacity) * sheen * fresnel;
    }

    public ApertureCoating withOpacity(float value) {
        return new ApertureCoating(value, sheen, rgb);
    }

    public ApertureCoating withSheen(float value) {
        return new ApertureCoating(opacity, value, rgb);
    }

    public ApertureCoating withRgb(int value) {
        return new ApertureCoating(opacity, sheen, value);
    }

    private static float clamp(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
