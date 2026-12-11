package art.arcane.optics.render.table;

import java.nio.BufferOverflowException;
import java.nio.FloatBuffer;
import java.util.List;

/**
 * Writes projection rows into a float buffer in the {@link ProjectionTexel} layout and reads them back. Row {@code r}
 * of a table starts at float {@code r * ProjectionTable.ROW_FLOATS} of it; the table holds as many rows as its buffer
 * holds.
 */
public final class ProjectionTablePacker {
    private ProjectionTablePacker() {
    }

    /**
     * Packs {@code rows} as a table starting at the buffer's position and advances the position past it. The rows must
     * be in table order: every parent before its children, each child one level deeper than its parent.
     *
     * @throws IllegalArgumentException when the rows break table order
     * @throws BufferOverflowException when the buffer has fewer than {@link ProjectionTable#floats(int)} floats remaining
     */
    public static void pack(List<ProjectionRow> rows, FloatBuffer out) {
        validate(rows);
        int needed = ProjectionTable.floats(rows.size());
        if (out.remaining() < needed) {
            throw new BufferOverflowException();
        }
        int start = out.position();
        for (int row = 0; row < rows.size(); row++) {
            write(rows.get(row), out, start + row * ProjectionTable.ROW_FLOATS);
        }
        out.position(start + needed);
    }

    /** Writes one row at absolute float index {@code base}, leaving the position alone. */
    public static void write(ProjectionRow row, FloatBuffer out, int base) {
        affine(out, base, ProjectionTexel.FRAME, row.frame());
        vector(out, base, ProjectionTexel.CLIP, row.clip());
        vector(out, base, ProjectionTexel.EYE_HIGH, row.eye().high());
        vector(out, base, ProjectionTexel.EYE_LOW, row.eye().low());
        ProjectionRow.Viewport viewport = row.viewport();
        texel(out, base, ProjectionTexel.VIEWPORT, 0, integer(viewport.width()), integer(viewport.height()), integer(viewport.x()),
            integer(viewport.y()));
        ProjectionRow.DepthTransform depth = row.depthTransform();
        texel(out, base, ProjectionTexel.DEPTH_TRANSFORM, 0, depth.scale(), depth.offset(), 0.0f, 0.0f);
        for (int column = 0; column < 4; column++) {
            ProjectionMatrix matrix = depth.toRoot();
            texel(out, base, ProjectionTexel.DEPTH_TO_ROOT, column, matrix.get(column, 0), matrix.get(column, 1), matrix.get(column, 2),
                matrix.get(column, 3));
        }
        ProjectionRow.Shade shade = row.shade();
        texel(out, base, ProjectionTexel.SHADE, 0, integer(shade.mode()), shade.determinant(), shade.skyEnabled() ? 1.0f : 0.0f,
            integer(shade.skyKind()));
        affine(out, base, ProjectionTexel.SHADE_TRANSFORM, shade.transform());
        ProjectionRow.Fog fog = row.fog();
        vector(out, base, ProjectionTexel.FOG_COLOR, fog.color());
        texel(out, base, ProjectionTexel.FOG_RANGE, 0, fog.environmentalStart(), fog.environmentalEnd(), fog.renderDistanceStart(),
            fog.renderDistanceEnd());
        texel(out, base, ProjectionTexel.FOG_EXTENT, 0, fog.skyEnd(), fog.cloudEnd(), 0.0f, 0.0f);
        ProjectionRow.Sky sky = row.sky();
        texel(out, base, ProjectionTexel.SKY_COLOR, 0, sky.red(), sky.green(), sky.blue(), integer(sky.skybox()));
        vector(out, base, ProjectionTexel.SKY_SUNRISE, sky.sunrise());
        texel(out, base, ProjectionTexel.SKY_ANGLES, 0, sky.sunAngle(), sky.moonAngle(), sky.starAngle(), integer(sky.moonPhase()));
        texel(out, base, ProjectionTexel.SKY_LIGHT, 0, sky.rainBrightness(), sky.starBrightness(), sky.occluderStartAngle(),
            sky.occluderEndAngle());
        ProjectionRow.Feather feather = row.feather();
        texel(out, base, ProjectionTexel.FEATHER, 0, feather.red(), feather.green(), feather.blue(), feather.width());
        texel(out, base, ProjectionTexel.LINKS, 0, integer(row.parent()), integer(row.depth()), integer(row.lightmapSlot()),
            integer(row.projectionId()));
        vector(out, base, ProjectionTexel.VIEW_CLIP, row.viewClip());
        vector(out, base, ProjectionTexel.APERTURE_CLIP, row.apertureClip());
    }

    /** Reads row {@code row} of a table that starts at float 0 of {@code table}. */
    public static ProjectionRow decode(FloatBuffer table, int row) {
        int base = Math.multiplyExact(row, ProjectionTable.ROW_FLOATS);
        ProjectionAffine frame = affine(table, base, ProjectionTexel.FRAME);
        ProjectionRow.Vector clip = vector(table, base, ProjectionTexel.CLIP);
        ProjectionRow.Eye eye = new ProjectionRow.Eye(vector(table, base, ProjectionTexel.EYE_HIGH), vector(table, base, ProjectionTexel.EYE_LOW));
        ProjectionRow.Vector viewport = vector(table, base, ProjectionTexel.VIEWPORT);
        ProjectionRow.Vector depth = vector(table, base, ProjectionTexel.DEPTH_TRANSFORM);
        float[] columns = new float[ProjectionMatrix.FLOATS];
        int matrix = base + ProjectionTexel.DEPTH_TO_ROOT.offset() * ProjectionTable.FLOATS_PER_TEXEL;
        for (int index = 0; index < ProjectionMatrix.FLOATS; index++) {
            columns[index] = table.get(matrix + index);
        }
        ProjectionRow.Vector shade = vector(table, base, ProjectionTexel.SHADE);
        ProjectionRow.Vector fogRange = vector(table, base, ProjectionTexel.FOG_RANGE);
        ProjectionRow.Vector fogExtent = vector(table, base, ProjectionTexel.FOG_EXTENT);
        ProjectionRow.Vector skyColor = vector(table, base, ProjectionTexel.SKY_COLOR);
        ProjectionRow.Vector skyAngles = vector(table, base, ProjectionTexel.SKY_ANGLES);
        ProjectionRow.Vector skyLight = vector(table, base, ProjectionTexel.SKY_LIGHT);
        ProjectionRow.Vector feather = vector(table, base, ProjectionTexel.FEATHER);
        ProjectionRow.Vector links = vector(table, base, ProjectionTexel.LINKS);
        return new ProjectionRow(integer(links.x()), integer(links.y()), integer(links.w()), integer(links.z()), frame, eye, clip,
            new ProjectionRow.Viewport(integer(viewport.z()), integer(viewport.w()), integer(viewport.x()), integer(viewport.y())),
            new ProjectionRow.DepthTransform(depth.x(), depth.y(), ProjectionMatrix.of(columns)),
            new ProjectionRow.Shade(integer(shade.x()), shade.y(), integer(shade.w()), affine(table, base, ProjectionTexel.SHADE_TRANSFORM)),
            new ProjectionRow.Fog(vector(table, base, ProjectionTexel.FOG_COLOR), fogRange.x(), fogRange.y(), fogRange.z(), fogRange.w(),
                fogExtent.x(), fogExtent.y()),
            new ProjectionRow.Sky(integer(skyColor.w()), skyColor.x(), skyColor.y(), skyColor.z(), vector(table, base, ProjectionTexel.SKY_SUNRISE),
                skyAngles.x(), skyAngles.y(), skyAngles.z(), integer(skyAngles.w()), skyLight.x(), skyLight.y(), skyLight.z(), skyLight.w()),
            new ProjectionRow.Feather(feather.x(), feather.y(), feather.z(), feather.w()),
            vector(table, base, ProjectionTexel.VIEW_CLIP), vector(table, base, ProjectionTexel.APERTURE_CLIP));
    }

    /** The float that carries {@code value} exactly; {@code value} must lie in {@code [-2^24, 2^24]}. */
    public static float integer(int value) {
        return ProjectionRow.exact("integer", value);
    }

    /** The integer a table float carries; fails on a float that no packed integer produces. */
    public static int integer(float value) {
        if (value != Math.rint(value) || Math.abs(value) > ProjectionTable.MAX_EXACT_INTEGER) {
            throw new IllegalArgumentException("Table float " + value + " is not a packed integer");
        }
        return (int) value;
    }

    /**
     * Fails unless {@code rows} are in table order: the first row of every tree has no parent and depth 0, every other
     * row names an earlier row as parent and lies one level below it.
     */
    public static void validate(List<ProjectionRow> rows) {
        for (int index = 0; index < rows.size(); index++) {
            ProjectionRow row = rows.get(index);
            if (row.parent() == ProjectionTable.NO_PARENT) {
                if (row.depth() != 0) {
                    throw new IllegalArgumentException("Row " + index + " has no parent but depth " + row.depth());
                }
                continue;
            }
            if (row.parent() >= index) {
                throw new IllegalArgumentException("Row " + index + " names parent " + row.parent() + ", which does not precede it");
            }
            int parentDepth = rows.get(row.parent()).depth();
            if (row.depth() != parentDepth + 1) {
                throw new IllegalArgumentException("Row " + index + " has depth " + row.depth() + " under a parent of depth " + parentDepth);
            }
        }
    }

    private static void texel(FloatBuffer out, int base, ProjectionTexel texel, int index, float x, float y, float z, float w) {
        int at = base + (texel.offset() + index) * ProjectionTable.FLOATS_PER_TEXEL;
        out.put(at, x);
        out.put(at + 1, y);
        out.put(at + 2, z);
        out.put(at + 3, w);
    }

    private static void vector(FloatBuffer out, int base, ProjectionTexel texel, ProjectionRow.Vector vector) {
        texel(out, base, texel, 0, vector.x(), vector.y(), vector.z(), vector.w());
    }

    private static void affine(FloatBuffer out, int base, ProjectionTexel texel, ProjectionAffine affine) {
        for (int row = 0; row < 3; row++) {
            texel(out, base, texel, row, affine.get(row, 0), affine.get(row, 1), affine.get(row, 2), affine.get(row, 3));
        }
    }

    private static ProjectionRow.Vector vector(FloatBuffer table, int base, ProjectionTexel texel) {
        int at = base + texel.offset() * ProjectionTable.FLOATS_PER_TEXEL;
        return new ProjectionRow.Vector(table.get(at), table.get(at + 1), table.get(at + 2), table.get(at + 3));
    }

    private static ProjectionAffine affine(FloatBuffer table, int base, ProjectionTexel texel) {
        float[] values = new float[ProjectionAffine.FLOATS];
        int at = base + texel.offset() * ProjectionTable.FLOATS_PER_TEXEL;
        for (int index = 0; index < ProjectionAffine.FLOATS; index++) {
            values[index] = table.get(at + index);
        }
        return ProjectionAffine.of(values);
    }
}
