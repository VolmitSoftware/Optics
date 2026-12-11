package art.arcane.optics.aperture;

/**
 * How much of a mirror's reflection shows through its surface. The surface shows {@code R * reflection + (1 - R) * base},
 * where {@code R = mix(reflectance, schlick, fresnel)} and {@code schlick = reflectance + (1 - reflectance) * (1 - cos)^5}
 * for the cosine between the view ray and the mirror normal.
 */
public record MirrorCoating(float reflectance, float fresnel, int baseRgb) {
    public static final float DEFAULT_REFLECTANCE = 1.0F;
    public static final float DEFAULT_FRESNEL = 0.0F;
    public static final int DEFAULT_BASE_RGB = 0x000000;
    public static final MirrorCoating NONE = new MirrorCoating(DEFAULT_REFLECTANCE, DEFAULT_FRESNEL, DEFAULT_BASE_RGB);

    public MirrorCoating {
        reflectance = Float.isFinite(reflectance) ? clamp(reflectance) : DEFAULT_REFLECTANCE;
        fresnel = Float.isFinite(fresnel) ? clamp(fresnel) : DEFAULT_FRESNEL;
        baseRgb &= 0xFFFFFF;
    }

    public static boolean valid(float reflectance, float fresnel, int baseRgb) {
        return reflectance >= 0.0F && reflectance <= 1.0F && fresnel >= 0.0F && fresnel <= 1.0F && (baseRgb & ~0xFFFFFF) == 0;
    }

    public boolean isNone() {
        return reflectance >= 1.0F;
    }

    public double reflectance(double cosine) {
        double s = reflectance;
        double c = Double.isFinite(cosine) ? Math.min(1.0D, Math.abs(cosine)) : 1.0D;
        double grazing = 1.0D - c;
        double squared = grazing * grazing;
        double schlick = s + (1.0D - s) * squared * squared * grazing;
        return s + (schlick - s) * fresnel;
    }

    public MirrorCoating withReflectance(float value) {
        return new MirrorCoating(value, fresnel, baseRgb);
    }

    public MirrorCoating withFresnel(float value) {
        return new MirrorCoating(reflectance, value, baseRgb);
    }

    public MirrorCoating withBaseRgb(int value) {
        return new MirrorCoating(reflectance, fresnel, value);
    }

    private static float clamp(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
