package art.arcane.optics.stream;

import java.util.List;

public interface ViewStreamExtension<X> {
    int firstId();

    int lastId();

    boolean serverbound(int id);

    boolean clientbound(int id);

    Class<X> type();

    String name(int id);

    int id(X message);

    void encode(X message, ViewStreamWriter out) throws ViewStreamProtocolException;

    /**
     * Opts into appending the body directly after a frame header. The encoder must
     * work at any writer offset and must never retain the writer or its buffer.
     * The default keeps a separate body writer for existing extensions.
     */
    default boolean supportsFramedWrites() {
        return false;
    }

    X decode(int id, ViewStreamReader in) throws ViewStreamProtocolException;

    long capabilities();

    default long versionBound() {
        return ViewStreamCapability.NONE;
    }

    default long requires(long capability) {
        return ViewStreamCapability.NONE;
    }

    default List<X> coalesce(List<X> messages) {
        return messages;
    }

    default ViewStreamMessage.Extension wrap(X message) {
        return new ViewStreamMessage.Extension(id(message), message);
    }
}
