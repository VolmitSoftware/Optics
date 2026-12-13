package art.arcane.optics.plate;

/** A view's claim on a cached plate: while any lease on its key is open the cache keeps the plate. Closing twice is harmless. */
@FunctionalInterface
public interface PlateLease extends AutoCloseable {
    PlateLease NONE = () -> { };

    @Override
    void close();
}
