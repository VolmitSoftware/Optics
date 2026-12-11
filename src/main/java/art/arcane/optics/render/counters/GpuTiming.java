package art.arcane.optics.render.counters;

/** Whether a frame's GPU figures hold measured time. */
public enum GpuTiming {
    /** The device or backend offers no timestamp queries, or the frame recorded none. */
    UNAVAILABLE,
    /** Queries were recorded but no result has arrived yet. */
    PENDING,
    /** At least one GPU result arrived during the frame. */
    MEASURED
}
