package art.arcane.optics.render.counters;

/** Where the render thread spends a frame's projection work. A phase's time excludes the phases opened inside it. */
public enum FramePhase {
    /** Choosing which projections a camera sees and the viewport each covers. */
    SELECT,
    /** Ordering a projection's sections and testing them against its frustum. */
    CULL_ORDER,
    /** Re-sorting translucent geometry for a projection's camera. */
    TRANSLUCENT_SORT,
    /** Writing per-projection uniforms or table rows. */
    UNIFORM_PACK,
    /** Acquiring a projection's render target, composite uniform and aperture mesh. */
    TARGETS,
    /** Opening passes and recording their draws. */
    PASS_ENCODE,
    /** Preparing and recording entities and block entities seen in projections. */
    FEATURES,
    /** Preparing a destination's sky, fog, clouds and lightmap. */
    ENVIRONMENT,
    /** Finishing, scheduling and restoring section mesh builds. */
    BUILDS,
    /** Keeping the streamed sections a projection needs resident. */
    RESIDENCY,
    /** Projection work outside the named phases. */
    OTHER
}
