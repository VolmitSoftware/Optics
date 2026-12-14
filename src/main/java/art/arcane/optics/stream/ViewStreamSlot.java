package art.arcane.optics.stream;

import java.util.ArrayList;
import java.util.UUID;
import java.nio.ByteBuffer;

import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.frame.OpticTransform;
import art.arcane.optics.aperture.ApertureCoating;
import art.arcane.optics.render.ViewStyle;
import art.arcane.optics.internal.stream.EncodedPlate;
import art.arcane.optics.plate.ViewPlate;

final class ViewStreamSlot<B> {
    final UUID portalId;
    final int key;
    final boolean standby;
    final UUID childId;
    final UUID contextId;
    /** How many views this one is seen through: 0 for a root view, its parent's depth plus one for a nested view. */
    final int depth;
    final ArrayList<ViewStreamSlot<B>> children;

    boolean effects;
    long lastInterestTick;
    long lastEffectTick;
    long geometryStamp;
    ApertureDescriptor baseGeometry;
    ApertureCoating coating = ApertureCoating.NONE;
    ViewStyle style = ViewStyle.NONE;
    ViewPlate<B> observedPlate;
    ViewStreamSlot<B> standbySlot;
    EntityFrameTarget entityTarget;

    volatile GeometrySnapshot geometrySnapshot;
    volatile AffineSample affine;
    OpticTransform destinationToMesh;
    volatile PlateTarget<B> target;
    volatile boolean needFullEntities;
    volatile boolean needFullScene;
    volatile boolean failed;
    volatile long missDeadlineNanos;

    boolean laneAttached;
    boolean announced;
    GeometrySnapshot sentSnapshot;
    AffineSample sentAffine;
    int geometryRevision;
    ViewPlate<B> sentPlate;
    EncodedPlate sentEncoded;
    int plateRevision;
    EncodedPlate awaitingEncoded;
    int awaitingRevision;
    boolean windowOpen;
    int windowSequence;

    ViewStreamSlot(UUID portalId, int key, boolean standby) {
        this(portalId, key, standby, null, 0);
    }

    ViewStreamSlot(UUID portalId, int key, boolean standby, UUID childId, int depth) {
        this.portalId = portalId;
        this.depth = depth;
        this.key = key;
        this.standby = standby;
        this.childId = childId;
        this.contextId = childId == null ? portalId : contextId(portalId, childId);
        this.children = new ArrayList<ViewStreamSlot<B>>(0);
    }

    static UUID contextId(UUID parent, UUID child) {
        return UUID.nameUUIDFromBytes(ByteBuffer.allocate(32)
            .putLong(parent.getMostSignificantBits()).putLong(parent.getLeastSignificantBits())
            .putLong(child.getMostSignificantBits()).putLong(child.getLeastSignificantBits()).array());
    }

    ViewStreamSlot<B> successor(int newKey) {
        ViewStreamSlot<B> next = new ViewStreamSlot<B>(portalId, newKey, standby, childId, depth);
        next.effects = effects;
        next.lastInterestTick = lastInterestTick;
        next.lastEffectTick = lastEffectTick;
        next.geometryStamp = geometryStamp;
        next.baseGeometry = baseGeometry;
        next.coating = coating;
        next.style = style;
        next.observedPlate = observedPlate;
        next.target = target;
        next.needFullEntities = true;
        next.needFullScene = true;
        return next;
    }

    ApertureDescriptor geometry() {
        GeometrySnapshot snapshot = geometrySnapshot;
        return snapshot == null ? null : snapshot.geometry();
    }

    ApertureDescriptor sentGeometry() {
        GeometrySnapshot sent = sentSnapshot;
        return sent == null ? null : sent.geometry();
    }

    boolean nestedChild() {
        return childId != null;
    }

    ViewStreamSlot<B> child(UUID id) {
        for (int i = 0; i < children.size(); i++) {
            ViewStreamSlot<B> child = children.get(i);
            if (child.childId.equals(id)) {
                return child;
            }
        }
        return null;
    }

    boolean awaitingMiss() {
        return awaitingEncoded != null;
    }

    record GeometrySnapshot(ApertureDescriptor geometry, ApertureCoating coating, ViewStyle style, ViewStreamEndpoints.GeometryMetadata metadata) {
    }

    record AffineSample(GeometrySnapshot geometry, ViewStreamMessage.PortalAffine message) {}

    record PlateTarget<B>(ViewPlate<B> plate, BrickLightSource light) {
    }
}
