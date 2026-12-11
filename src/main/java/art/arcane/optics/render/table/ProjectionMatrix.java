package art.arcane.optics.render.table;

import java.util.Arrays;

/** A full 4x4 in column-major order, the order GLSL's {@code mat4(c0, c1, c2, c3)} takes; for projective maps. */
public final class ProjectionMatrix {
    public static final int FLOATS = 16;
    public static final ProjectionMatrix IDENTITY = new ProjectionMatrix(new float[] {
        1.0f, 0.0f, 0.0f, 0.0f,
        0.0f, 1.0f, 0.0f, 0.0f,
        0.0f, 0.0f, 1.0f, 0.0f,
        0.0f, 0.0f, 0.0f, 1.0f});

    private final float[] values;

    private ProjectionMatrix(float[] values) {
        this.values = values;
    }

    /** The matrix with these sixteen column-major floats. */
    public static ProjectionMatrix of(float... columnMajor) {
        if (columnMajor.length != FLOATS) {
            throw new IllegalArgumentException("A 4x4 has " + FLOATS + " floats, not " + columnMajor.length);
        }
        return new ProjectionMatrix(columnMajor.clone());
    }

    /** The component at {@code column} and {@code row}, both 0..3. */
    public float get(int column, int row) {
        return values[column * 4 + row];
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ProjectionMatrix that && Arrays.equals(values, that.values);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(values);
    }

    @Override
    public String toString() {
        return "ProjectionMatrix" + Arrays.toString(values);
    }
}
