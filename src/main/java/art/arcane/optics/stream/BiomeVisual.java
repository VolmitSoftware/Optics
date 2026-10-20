package art.arcane.optics.stream;

import java.util.Objects;

public record BiomeVisual(float temperature, float downfall, boolean precipitation, TemperatureModifier temperatureModifier,
                          int waterColor, int foliageColor, int dryFoliageColor, int grassColor, GrassModifier grassModifier) {
    public static final int ENCODED_BYTES = 27;

    public BiomeVisual {
        Objects.requireNonNull(temperatureModifier, "temperatureModifier");
        Objects.requireNonNull(grassModifier, "grassModifier");
        if (!Float.isFinite(temperature) || !Float.isFinite(downfall)
            || waterColor < 0 || waterColor > 0xFFFFFF || !optionalColor(foliageColor)
            || !optionalColor(dryFoliageColor) || !optionalColor(grassColor)) {
            throw new IllegalArgumentException("Invalid biome visual properties");
        }
    }

    public void write(ViewStreamWriter out) {
        out.f32(temperature);
        out.f32(downfall);
        out.u8(precipitation ? 1 : 0);
        out.u8(temperatureModifier.ordinal());
        out.i32(waterColor);
        out.i32(foliageColor);
        out.i32(dryFoliageColor);
        out.i32(grassColor);
        out.u8(grassModifier.ordinal());
    }

    public static BiomeVisual read(ViewStreamReader in) throws ViewStreamProtocolException {
        try {
            float temperature = in.f32();
            float downfall = in.f32();
            int precipitation = in.u8();
            if (precipitation > 1) {
                throw new ViewStreamProtocolException("Invalid biome precipitation " + precipitation);
            }
            return new BiomeVisual(temperature, downfall, precipitation == 1,
                readEnum(in, TemperatureModifier.values()), in.i32(), in.i32(), in.i32(), in.i32(),
                readEnum(in, GrassModifier.values()));
        } catch (IllegalArgumentException invalid) {
            throw new ViewStreamProtocolException("Invalid biome visual definition", invalid);
        }
    }

    private static <T> T readEnum(ViewStreamReader in, T[] values) throws ViewStreamProtocolException {
        int ordinal = in.u8();
        if (ordinal >= values.length) {
            throw new ViewStreamProtocolException("Invalid biome modifier " + ordinal);
        }
        return values[ordinal];
    }

    private static boolean optionalColor(int value) {
        return value >= -1 && value <= 0xFFFFFF;
    }

    public enum TemperatureModifier {
        NONE, FROZEN
    }

    public enum GrassModifier {
        NONE, DARK_FOREST, SWAMP
    }
}
