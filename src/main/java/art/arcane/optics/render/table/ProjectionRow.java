package art.arcane.optics.render.table;

import java.util.Objects;

import art.arcane.optics.math.Vec3d;

/**
 * One projection's row of the projection table: where its content sits relative to the root camera, where it is cut,
 * where it lands in the target, how it is shaded, fogged and skied, and where it hangs in the projection tree. Every
 * value is held at the precision the table stores, so a row decoded from a packed table equals the row that was packed.
 *
 * @param parent       the parent's row, {@link ProjectionTable#NO_PARENT} for a projection seen from the root camera
 * @param depth        recursion depth: 0 for the root projection, a parent's depth plus one for a nested one
 * @param projectionId the projection id the adapter uses as stencil reference and draw key
 * @param lightmapSlot the row of the lightmap atlas texture holding this projection's destination lightmap
 * @param frame        content to root, eye-relative on both sides; see {@link ProjectionTexel#FRAME}
 * @param eye          the root eye in the projection's content (mesh) space, as a high and low float
 * @param clip         the aperture plane in root-eye-relative space, positive on the eye side
 * @param viewClip     the same plane relative to the root eye in content (mesh) space; see {@link ProjectionTexel#VIEW_CLIP}
 * @param apertureClip the parent aperture's plane in this projection's aperture mesh space; see {@link ProjectionTexel#APERTURE_CLIP}
 */
public record ProjectionRow(int parent,
                            int depth,
                            int projectionId,
                            int lightmapSlot,
                            ProjectionAffine frame,
                            Eye eye,
                            Vector clip,
                            Viewport viewport,
                            DepthTransform depthTransform,
                            Shade shade,
                            Fog fog,
                            Sky sky,
                            Feather feather,
                            Vector viewClip,
                            Vector apertureClip) {
    public ProjectionRow {
        exact("parent", parent);
        exact("depth", depth);
        exact("projectionId", projectionId);
        exact("lightmapSlot", lightmapSlot);
        if (parent < ProjectionTable.NO_PARENT) {
            throw new IllegalArgumentException("Parent row must be a row or NO_PARENT: " + parent);
        }
        if (depth < 0) {
            throw new IllegalArgumentException("Depth must not be negative: " + depth);
        }
        if (lightmapSlot < 0) {
            throw new IllegalArgumentException("Lightmap slot must not be negative: " + lightmapSlot);
        }
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(eye, "eye");
        Objects.requireNonNull(clip, "clip");
        Objects.requireNonNull(viewport, "viewport");
        Objects.requireNonNull(depthTransform, "depthTransform");
        Objects.requireNonNull(shade, "shade");
        Objects.requireNonNull(fog, "fog");
        Objects.requireNonNull(sky, "sky");
        Objects.requireNonNull(feather, "feather");
        Objects.requireNonNull(viewClip, "viewClip");
        Objects.requireNonNull(apertureClip, "apertureClip");
    }

    /** Fails unless {@code value} lies in {@code [-2^24, 2^24]}, the integers a float holds exactly. */
    static int exact(String name, int value) {
        if (value < -ProjectionTable.MAX_EXACT_INTEGER || value > ProjectionTable.MAX_EXACT_INTEGER) {
            throw new IllegalArgumentException(name + " " + value + " does not survive a float texel; the exact range is +-"
                + ProjectionTable.MAX_EXACT_INTEGER);
        }
        return value;
    }

    public record Vector(float x, float y, float z, float w) {
        public static final Vector ZERO = new Vector(0.0f, 0.0f, 0.0f, 0.0f);

        /** The value of this plane at a point: {@code dot(vec4(p, 1), plane)}. */
        public double plane(double px, double py, double pz) {
            return x * px + y * py + z * pz + w;
        }
    }

    /** A double position carried as two floats: {@code value = high + low}. */
    public record Eye(Vector high, Vector low) {
        public Eye {
            Objects.requireNonNull(high, "high");
            Objects.requireNonNull(low, "low");
        }

        public static Eye of(double x, double y, double z) {
            float highX = (float) x;
            float highY = (float) y;
            float highZ = (float) z;
            return new Eye(new Vector(highX, highY, highZ, 0.0f),
                new Vector((float) (x - highX), (float) (y - highY), (float) (z - highZ), 0.0f));
        }

        public Vec3d position() {
            return new Vec3d((double) high.x() + low.x(), (double) high.y() + low.y(), (double) high.z() + low.z());
        }
    }

    /** A rectangle of the target, in pixels from its lower left corner. */
    public record Viewport(int x, int y, int width, int height) {
        public static final Viewport EMPTY = new Viewport(0, 0, 0, 0);

        public Viewport {
            exact("viewport x", x);
            exact("viewport y", y);
            exact("viewport width", width);
            exact("viewport height", height);
            if (width < 0 || height < 0) {
                throw new IllegalArgumentException("Viewport size must not be negative: " + width + "x" + height);
            }
        }
    }

    /**
     * The depth handling of a projection: the device depth transform ({@code depth = ndc * scale + offset}) and the
     * projective map from the projection's clipped clip space to the root's clip space.
     */
    public record DepthTransform(float scale, float offset, ProjectionMatrix toRoot) {
        public static final DepthTransform ZERO_TO_ONE = new DepthTransform(1.0f, 0.0f, ProjectionMatrix.IDENTITY);
        public static final DepthTransform NEGATIVE_ONE_TO_ONE = new DepthTransform(0.5f, 0.5f, ProjectionMatrix.IDENTITY);

        public DepthTransform {
            Objects.requireNonNull(toRoot, "toRoot");
        }
    }

    /**
     * How the shading renderer treats a projection.
     *
     * @param mode        the shade mode the shading renderer chose
     * @param determinant the sign of the source to destination rotation, -1 for a reflection
     * @param skyKind     which sky the shading renderer draws, 0 for the game's own
     * @param transform   the map from camera-relative source positions to destination positions relative to the root camera
     */
    public record Shade(int mode, float determinant, int skyKind, ProjectionAffine transform) {
        public static final Shade VANILLA = new Shade(0, 1.0f, 0, ProjectionAffine.IDENTITY);

        public Shade {
            exact("shade mode", mode);
            exact("sky kind", skyKind);
            Objects.requireNonNull(transform, "transform");
        }

        public boolean skyEnabled() {
            return skyKind != 0;
        }
    }

    public record Fog(Vector color, float environmentalStart, float environmentalEnd, float renderDistanceStart,
                      float renderDistanceEnd, float skyEnd, float cloudEnd) {
        public static final Fog NONE = new Fog(Vector.ZERO, Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, 0.0f, 0.0f);

        public Fog {
            Objects.requireNonNull(color, "color");
        }
    }

    /**
     * The destination sky's parameters. The sky is drawn per projection; the row carries what that draw reads.
     *
     * @param skybox the destination's kind of sky: 0 none, 1 overworld, 2 end
     */
    public record Sky(int skybox, float red, float green, float blue, Vector sunrise, float sunAngle, float moonAngle,
                      float starAngle, int moonPhase, float rainBrightness, float starBrightness, float occluderStartAngle,
                      float occluderEndAngle) {
        public static final Sky NONE = new Sky(0, 0.0f, 0.0f, 0.0f, Vector.ZERO, 0.0f, 0.0f, 0.0f, 0, 0.0f, 0.0f, 0.0f, 0.0f);

        public Sky {
            exact("skybox", skybox);
            exact("moon phase", moonPhase);
            Objects.requireNonNull(sunrise, "sunrise");
        }
    }

    /** The aperture edge feather: its colour (opaque) and width, 0 for a hard edge. */
    public record Feather(float red, float green, float blue, float width) {
        public static final Feather NONE = new Feather(0.0f, 0.0f, 0.0f, 0.0f);
    }
}
