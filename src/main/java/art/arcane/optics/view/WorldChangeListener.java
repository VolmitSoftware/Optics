package art.arcane.optics.view;

import java.util.UUID;

public interface WorldChangeListener {
    void blockChanged(UUID worldId, long blockKey);

    void columnChanged(UUID worldId, int chunkX, int chunkZ);

    /** A change confined to one section, such as its light; listeners that track whole columns treat it as its column. */
    default void sectionChanged(UUID worldId, int sectionX, int sectionY, int sectionZ) {
        columnChanged(worldId, sectionX, sectionZ);
    }

    void worldCleared(UUID worldId);
}
