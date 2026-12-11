package art.arcane.optics.render.table;

import java.util.Objects;

import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.frame.OpticTransform;
import art.arcane.optics.frame.Similarity;

/**
 * What the game knows about a planned projection and the recursion plan does not: how its meshes map into the plan's
 * content space, where it lands in the target, and its depth, shade, fog, sky, feather, lightmap slot and id.
 *
 * @param meshToContent the map from the projection's mesh space to the plan's content space; identity when meshes are
 *                      already in content space, a scaled similarity for a scaled pair
 * @param apertureClip  the parent aperture's plane in the space the game builds this projection's aperture mesh in;
 *                      {@link ProjectionRow.Vector#ZERO} for a projection seen from the root camera
 */
public record ProjectionEnvironment(Similarity meshToContent,
                                    ProjectionRow.Viewport viewport,
                                    ProjectionRow.DepthTransform depthTransform,
                                    ProjectionRow.Shade shade,
                                    ProjectionRow.Fog fog,
                                    ProjectionRow.Sky sky,
                                    ProjectionRow.Feather feather,
                                    ProjectionRow.Vector apertureClip,
                                    int lightmapSlot,
                                    int projectionId) {
    public ProjectionEnvironment {
        Objects.requireNonNull(meshToContent, "meshToContent");
        Objects.requireNonNull(viewport, "viewport");
        Objects.requireNonNull(depthTransform, "depthTransform");
        Objects.requireNonNull(shade, "shade");
        Objects.requireNonNull(fog, "fog");
        Objects.requireNonNull(sky, "sky");
        Objects.requireNonNull(feather, "feather");
        Objects.requireNonNull(apertureClip, "apertureClip");
    }

    /** No viewport, unshaded, unfogged, skyless and uncut: what a projection carries before the game has described it. */
    public static ProjectionEnvironment blank(int lightmapSlot, int projectionId) {
        return new ProjectionEnvironment(Similarity.IDENTITY, ProjectionRow.Viewport.EMPTY, ProjectionRow.DepthTransform.ZERO_TO_ONE,
            ProjectionRow.Shade.VANILLA, ProjectionRow.Fog.NONE, ProjectionRow.Sky.NONE, ProjectionRow.Feather.NONE, ProjectionRow.Vector.ZERO, lightmapSlot, projectionId);
    }

    /** Supplies a planned projection's environment; the builder asks once per row, in row order. */
    @FunctionalInterface
    public interface Source {
        ProjectionEnvironment environment(PlannedProjection projection);
    }

    /**
     * A projection as the plan places it, before the game describes it.
     *
     * @param row           its row
     * @param parent        its parent's row, {@link ProjectionTable#NO_PARENT} for the root projection
     * @param depth         its recursion depth
     * @param geometry      its aperture, in the space of {@code geometryToRoot}
     * @param geometryToRoot the map from the aperture's space to the root camera's space
     * @param contentToRoot the map from its content space to the root camera's space (a mirror adds its reflection)
     */
    public record PlannedProjection(int row,
                                    int parent,
                                    int depth,
                                    ApertureDescriptor geometry,
                                    OpticTransform geometryToRoot,
                                    OpticTransform contentToRoot) {
    }
}
