package art.arcane.optics.render.counters;

/** The smallest, middle and largest value of one fractional counter across a window of frames. */
public record FractionStat(double min, double median, double max) {
}
