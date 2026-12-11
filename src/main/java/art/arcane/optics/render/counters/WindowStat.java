package art.arcane.optics.render.counters;

/** The smallest, middle and largest value of one counter across a window of frames. */
public record WindowStat(long min, long median, long max) {
}
