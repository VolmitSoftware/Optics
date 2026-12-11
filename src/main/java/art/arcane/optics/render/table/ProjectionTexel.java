package art.arcane.optics.render.table;

/**
 * The texels of one projection table row, in row order. Every texel is four floats of an RGBA32F texel buffer; a field
 * that spans several texels occupies consecutive ones. The offsets here are the only definition of the row layout: the
 * packer writes by them and {@link ProjectionTable#glsl(String)} emits them as shader defines and accessors.
 */
public enum ProjectionTexel {
    /** Content to root frame, rows 0..2 of an affine 3x4, eye-relative on both sides: {@code root - rootEye = L (content - contentEye) + t}. */
    FRAME(0, 3, Shape.AFFINE, "projectionFrame"),
    /** Aperture plane in root-eye-relative space, positive on the eye side: a fragment with {@code dot(vec4(p, 1), clip) > 0} is discarded. */
    CLIP(3, 1, Shape.VECTOR, "projectionClip"),
    /** The root eye in the projection's content (mesh) space, high float part (xyz). */
    EYE_HIGH(4, 1, Shape.VECTOR, "projectionEyeHigh"),
    /** The low float part of the content eye: {@code eye = high + low} to about 48 bits. */
    EYE_LOW(5, 1, Shape.VECTOR, "projectionEyeLow"),
    /** Viewport in the target, in pixels: width, height, x, y (the order of the Portal block's TargetSize). */
    VIEWPORT(6, 1, Shape.VECTOR, "projectionViewport"),
    /** Depth transform: scale, offset, unused, unused (the Portal block's DepthTransform). */
    DEPTH_TRANSFORM(7, 1, Shape.VECTOR, "projectionDepthTransform"),
    /** Content clip space to root clip space, a full 4x4 stored by columns (the ViewDepth block's ContentToRoot). */
    DEPTH_TO_ROOT(8, 4, Shape.MATRIX, "projectionDepthToRoot"),
    /** Shade mode, shade determinant, sky enabled (0 or 1), sky kind (the Portal block's Shade). */
    SHADE(12, 1, Shape.VECTOR, "projectionShade"),
    /** The terrain's source to destination shading transform, rows 0..2 of an affine 3x4 (the TextureMat slot today). */
    SHADE_TRANSFORM(13, 3, Shape.AFFINE, "projectionShadeTransform"),
    /** Fog colour, rgba. */
    FOG_COLOR(16, 1, Shape.VECTOR, "projectionFogColor"),
    /** Fog environmental start, environmental end, render distance start, render distance end. */
    FOG_RANGE(17, 1, Shape.VECTOR, "projectionFogRange"),
    /** Fog sky end, cloud end, unused, unused. */
    FOG_EXTENT(18, 1, Shape.VECTOR, "projectionFogExtent"),
    /** Sky colour rgb and the destination's skybox kind (0 none, 1 overworld, 2 end). */
    SKY_COLOR(19, 1, Shape.VECTOR, "projectionSkyColor"),
    /** Sunrise and sunset colour, rgba. */
    SKY_SUNRISE(20, 1, Shape.VECTOR, "projectionSkySunrise"),
    /** Sun angle, moon angle, star angle, moon phase. */
    SKY_ANGLES(21, 1, Shape.VECTOR, "projectionSkyAngles"),
    /** Rain brightness, star brightness, occluder start angle, occluder end angle. */
    SKY_LIGHT(22, 1, Shape.VECTOR, "projectionSkyLight"),
    /** Aperture edge feather colour rgb (alpha is 1) and feather width. */
    FEATHER(23, 1, Shape.VECTOR, "projectionFeather"),
    /** Parent row ({@link ProjectionTable#NO_PARENT} for a root), recursion depth, lightmap slot, projection id; exact integers. */
    LINKS(24, 1, Shape.INTEGERS, "projectionLinks"),
    /**
     * The aperture plane relative to the root eye in the projection's content (mesh) space, positive on the eye side: the
     * plane a draw that places content with the projection's own camera cuts with, {@code dot(vec4(mesh - eye, 1), viewClip)}.
     */
    VIEW_CLIP(25, 1, Shape.VECTOR, "projectionViewClip"),
    /**
     * The parent aperture's plane in the space of this projection's aperture mesh, positive on the parent eye's side; zero,
     * which cuts nothing, for a projection seen from the root camera.
     */
    APERTURE_CLIP(26, 1, Shape.VECTOR, "projectionApertureClip");

    private final int offset;
    private final int texels;
    private final Shape shape;
    private final String accessor;

    ProjectionTexel(int offset, int texels, Shape shape, String accessor) {
        this.offset = offset;
        this.texels = texels;
        this.shape = shape;
        this.accessor = accessor;
    }

    public int offset() {
        return offset;
    }

    public int texels() {
        return texels;
    }

    public Shape shape() {
        return shape;
    }

    /** The GLSL function that reads this field for a row. */
    public String accessor() {
        return accessor;
    }

    /** The GLSL define that holds this field's texel offset. */
    public String define() {
        return "PROJECTION_" + name();
    }

    public enum Shape {
        /** One texel read as a {@code vec4}. */
        VECTOR,
        /** Three texels holding the rows of an affine 3x4, read as a {@code mat4} with the implicit row {@code (0, 0, 0, 1)}. */
        AFFINE,
        /** Four texels holding the columns of a 4x4, read as a {@code mat4}. */
        MATRIX,
        /** One texel of integral floats, read as an {@code ivec4}. */
        INTEGERS
    }
}
