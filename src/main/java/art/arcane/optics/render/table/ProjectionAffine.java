package art.arcane.optics.render.table;

import java.util.Arrays;

/**
 * An affine 3x4 in row-major order, as the table stores it: {@code out = L * in + t} with rows {@code (L[r][0], L[r][1],
 * L[r][2], t[r])}. Its linear part is general, so scaled frames, reflections and the products of both are exact up
 * to float rounding.
 */
public final class ProjectionAffine {
    public static final int FLOATS = 12;
    public static final ProjectionAffine IDENTITY = new ProjectionAffine(new float[] {
        1.0f, 0.0f, 0.0f, 0.0f,
        0.0f, 1.0f, 0.0f, 0.0f,
        0.0f, 0.0f, 1.0f, 0.0f});

    private final float[] values;

    private ProjectionAffine(float[] values) {
        this.values = values;
    }

    /** The affine with these twelve row-major floats. */
    public static ProjectionAffine of(float... rowMajor) {
        if (rowMajor.length != FLOATS) {
            throw new IllegalArgumentException("An affine 3x4 has " + FLOATS + " floats, not " + rowMajor.length);
        }
        return new ProjectionAffine(rowMajor.clone());
    }

    /** The affine with these twelve row-major doubles, each rounded to the nearest float. */
    public static ProjectionAffine of(double... rowMajor) {
        if (rowMajor.length != FLOATS) {
            throw new IllegalArgumentException("An affine 3x4 has " + FLOATS + " floats, not " + rowMajor.length);
        }
        float[] values = new float[FLOATS];
        for (int index = 0; index < FLOATS; index++) {
            values[index] = (float) rowMajor[index];
        }
        return new ProjectionAffine(values);
    }

    /** The component at {@code row} (0..2) and {@code column} (0..3, 3 being the translation). */
    public float get(int row, int column) {
        return values[row * 4 + column];
    }

    public void pointInto(double x, double y, double z, double[] out3) {
        double outX = get(0, 0) * x + get(0, 1) * y + get(0, 2) * z + get(0, 3);
        double outY = get(1, 0) * x + get(1, 1) * y + get(1, 2) * z + get(1, 3);
        double outZ = get(2, 0) * x + get(2, 1) * y + get(2, 2) * z + get(2, 3);
        out3[0] = outX;
        out3[1] = outY;
        out3[2] = outZ;
    }

    /** The determinant of the linear part: negative for a frame that reflects. */
    public double determinant() {
        return get(0, 0) * ((double) get(1, 1) * get(2, 2) - (double) get(1, 2) * get(2, 1))
            - get(0, 1) * ((double) get(1, 0) * get(2, 2) - (double) get(1, 2) * get(2, 0))
            + get(0, 2) * ((double) get(1, 0) * get(2, 1) - (double) get(1, 1) * get(2, 0));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ProjectionAffine that && Arrays.equals(values, that.values);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(values);
    }

    @Override
    public String toString() {
        return "ProjectionAffine" + Arrays.toString(values);
    }
}
