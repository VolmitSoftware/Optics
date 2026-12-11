package art.arcane.optics.render.counters;

/** The stretches of a frame's GPU work that timestamps around projection passes can separate. */
public enum GpuSpan {
    /** Rendering projections' destinations into their targets, nested projections included. */
    DESTINATION,
    /** Compositing apertures into the portal layer and recording each view's depth. */
    APERTURE,
    /** Replacing aperture plane depth with view depth in the main target. */
    PUBLISH
}
