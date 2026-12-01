package art.arcane.optics.stream;

public interface ViewStreamTransport<O> {
    void send(O player, byte[] payload);

    void flush(O player);

    /** True when frames to the player cross a network link that does not compress them, so stream-level deflate saves bandwidth. */
    default boolean linkUncompressed(O player) {
        return true;
    }
}
