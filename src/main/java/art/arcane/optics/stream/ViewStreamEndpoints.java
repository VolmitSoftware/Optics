package art.arcane.optics.stream;

import java.util.List;
import java.util.UUID;

import art.arcane.optics.client.MeshPlan;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.view.WorldChangeTracker;
import art.arcane.optics.math.BlockBox;
import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.aperture.ApertureCoating;
import art.arcane.optics.render.ViewStyle;
import art.arcane.optics.plate.PlateLease;
import art.arcane.optics.plate.ViewPlate;

public interface ViewStreamEndpoints<O, B> {
    void interested(O observer, List<UUID> out);

    long geometryRevision(O observer, UUID portal);

    ApertureDescriptor geometry(O observer, UUID portal, SessionPalette palette);

    /** The coating of an endpoint; read again whenever its geometry revision changes. */
    default ApertureCoating coating(O observer, UUID portal) {
        return ApertureCoating.NONE;
    }

    /** The view style of an endpoint; read again whenever its geometry revision changes. */
    default ViewStyle style(O observer, UUID portal) {
        return ViewStyle.NONE;
    }

    default GeometryMetadata geometryMetadata(O observer, UUID portal, GeometryMetadataContext context) {
        return GeometryMetadata.NONE;
    }

    ViewPlate<B> plate(O observer, UUID portal, boolean firstAttendance);

    default int meshDistanceBlocks(O observer) {
        return 0;
    }

    default Vec3d meshEye(O observer) {
        return null;
    }

    /** The eye a root view's sections are planned from: the observer's, unless the endpoint sees that view from elsewhere. */
    default Vec3d meshEye(O observer, UUID portal) {
        return meshEye(observer);
    }

    default void prepareNested(O observer, UUID context, UUID parentContext, UUID portal) {
    }

    default void releaseNested(O observer, UUID context) {
    }

    default Vec3d nestedEye(O observer, UUID context) {
        return null;
    }

    default WorldChangeTracker meshChanges(O observer) {
        return null;
    }

    /** Whether the observer's client holds the level {@code context}'s content comes from, so it may build those sections itself. */
    default boolean localMeshWorld(O observer, UUID context) {
        return false;
    }

    default ViewPlate<B> meshSection(O observer, UUID portal, BlockBox clip, int distance) {
        return null;
    }

    default ViewPlate<B> nestedMeshSection(O observer, UUID parent, UUID child, BlockBox clip, int distance) {
        return null;
    }

    /**
     * Keeps a section plate the observer's view holds, and every plate that replaces it, until the lease is closed. The
     * stream takes one lease per held section and closes it when the view lets the section go, so an endpoint whose
     * plates come from a cache returns that cache's lease.
     */
    default PlateLease holdMeshSection(O observer, ViewPlate<B> plate) {
        return PlateLease.NONE;
    }

    /** Where the endpoint's sections can hold content, in the coordinates of its section clips. */
    default MeshPlan.Extent meshExtent(O observer, UUID portal) {
        return MeshPlan.Extent.NONE;
    }

    default MeshPlan.Extent nestedMeshExtent(O observer, UUID parent, UUID child) {
        return MeshPlan.Extent.NONE;
    }

    default boolean meshSectionQueued(O observer, UUID portal, BlockBox clip) {
        return false;
    }

    default boolean nestedMeshSectionQueued(O observer, UUID parent, UUID child, BlockBox clip) {
        return meshSectionQueued(observer, child, clip);
    }

    /**
     * The box, in the same coordinates as the mesh section clips, whose content is real; the planned volume outside it
     * holds only filler. Null when everything planned is real.
     */
    default BlockBox contentBounds(O observer, UUID portal) {
        return null;
    }

    default BlockBox nestedContentBounds(O observer, UUID parent, UUID child) {
        return null;
    }

    default SectionBiomes meshBiomes(O observer, UUID portal, ViewPlate<B> plate) {
        return SectionBiomes.NONE;
    }

    /**
     * True when this endpoint builds no plate for the portal at all (plates are switched off in its configuration, or
     * the portal is not one it serves plates for), so a session without mesh rendering leaves it to the vanilla path.
     */
    boolean plateless(O observer, UUID portal);

    ViewPlate<B> standbyPlate(O observer, UUID portal);

    BrickLightSource lightBaseline(O observer, UUID portal, ViewPlate<B> plate);

    void releaseVanilla(O observer, UUID portal);

    void nested(O observer, UUID parent, ApertureDescriptor parentGeometry, List<UUID> out);

    long nestedGeometryRevision(O observer, UUID parent, UUID child);

    ApertureDescriptor nestedGeometry(O observer, UUID parent, UUID child, SessionPalette palette);

    ViewPlate<B> nestedPlate(O observer, UUID parent, UUID child);

    void effects(O observer, List<UUID> out);

    long effectGeometryRevision(O observer, UUID portal);

    ApertureDescriptor effectGeometry(O observer, UUID portal, SessionPalette palette);

    @FunctionalInterface
    interface GeometryMetadata {
        GeometryMetadata NONE = revision -> List.of();

        List<ViewStreamMessage> messages(int geometryRevision);
    }

    record GeometryMetadataContext(int portalKey, ApertureDescriptor geometry, long caps) {
    }
}
