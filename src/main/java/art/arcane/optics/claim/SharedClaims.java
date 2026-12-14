package art.arcane.optics.claim;

import art.arcane.optics.math.CellKeys;

/**
 * Reuses sampled values across observers of the same destination. A hit must match
 * the complete light key and displayed data, even when two portal transforms send
 * the same source cell to different positions. The only mutable field of a claim
 * is its cached registry ID, so a pool belongs to one registry and one thread.
 */
public final class SharedClaims<B, V> {
    private final V view;
    // Lazy 64 x 64 planes. Aliasing at any distance is just a cache miss.
    @SuppressWarnings("unchecked")
    private final BlockClaim<B, V>[][] planes = new BlockClaim[64][];

    public SharedClaims(V view) {
        this.view = java.util.Objects.requireNonNull(view);
    }

    @SuppressWarnings("unchecked")
    public BlockClaim<B, V> sample(B data, long remoteKey) {
        int y = CellKeys.unpackY(remoteKey) & 63;
        BlockClaim<B, V>[] plane = planes[y];
        if (plane == null) {
            planes[y] = plane = new BlockClaim[4096];
        }
        int index = ((CellKeys.unpackX(remoteKey) & 63) << 6) | (CellKeys.unpackZ(remoteKey) & 63);
        BlockClaim<B, V> value = plane[index];
        if (value == null || value.getLightRemoteKey() != remoteKey
            || (value.getData() != data && !value.getData().equals(data))) {
            plane[index] = value = new BlockClaim<>(data, view, remoteKey, false);
        }
        return value;
    }

    public boolean belongsTo(V candidate) {
        return view == candidate;
    }
}
