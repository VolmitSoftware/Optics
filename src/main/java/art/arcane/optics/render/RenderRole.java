package art.arcane.optics.render;

/** A job in the client's frame that exactly one renderer module performs at a time. */
public enum RenderRole {
    /** Draws the world's chunk geometry. */
    TERRAIN,
    /** Replaces the vanilla shader pipeline. */
    SHADING,
    /** Draws distant terrain beyond the chunk render distance. */
    LOD
}
