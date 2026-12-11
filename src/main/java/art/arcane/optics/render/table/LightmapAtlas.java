package art.arcane.optics.render.table;

/**
 * The layout of the lightmap atlas: every projection's 16x16 lightmap side by side in one texture, slot {@code s} at
 * x {@code 16 s}. The slot count is padded to a power of two, so the atlas width is one too. A coordinate is snapped
 * to the sub-texel grid before the slot offset is added, so the sum is exact and filtering sees the same sub-texel
 * position in every slot.
 */
public final class LightmapAtlas {
    public static final int SLOT_TEXELS = 16;
    /** The sub-texel positions per texel that a texture filter resolves (8 bits). */
    public static final int SUBTEXEL_STEPS = 256;

    private LightmapAtlas() {
    }

    /** The slot count of an atlas that holds {@code needed} slots: the next power of two, at least one. */
    public static int slots(int needed) {
        if (needed < 0) {
            throw new IllegalArgumentException("Slot count must not be negative: " + needed);
        }
        return needed <= 1 ? 1 : Integer.highestOneBit(needed - 1) << 1;
    }

    public static int width(int slots) {
        return Math.multiplyExact(slots(slots), SLOT_TEXELS);
    }

    /**
     * A slot's texel position of lightmap coordinate {@code u}, {@code 16 u} truncated to a 1/256 texel as the
     * filter truncates it, so adding a slot offset afterwards cannot round it differently.
     */
    public static float texel(float u) {
        return (float) Math.floor(u * SLOT_TEXELS * SUBTEXEL_STEPS) / SUBTEXEL_STEPS;
    }

    /** The atlas coordinate of lightmap coordinate {@code u} in slot {@code slot} of an atlas with {@code slots} slots. */
    public static float u(float u, int slot, int slots) {
        if (slot < 0 || slot >= slots) {
            throw new IllegalArgumentException("Slot " + slot + " outside " + slots);
        }
        return (texel(u) + (float) (slot * SLOT_TEXELS)) / (float) (slots * SLOT_TEXELS);
    }

    /** GLSL that maps a clamped lightmap coordinate into a slot of the atlas with {@code slots} slots, as {@link #u} does. */
    public static String glsl() {
        return "vec2 lightmapAtlasCoordinate(vec2 uv, int slot, float slots) {\n"
            + "    float texel = floor(uv.x * " + SLOT_TEXELS + ".0 * " + SUBTEXEL_STEPS + ".0) / " + SUBTEXEL_STEPS + ".0;\n"
            + "    return vec2((texel + float(slot * " + SLOT_TEXELS + ")) / (slots * " + SLOT_TEXELS + ".0), uv.y);\n"
            + "}\n";
    }
}
