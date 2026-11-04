package art.arcane.optics.render;

/** How a portal's far side is drawn on a given client. */
public enum PortalRenderPath {
    /** The world behind the portal is rendered through a stencil mask with the terrain clipped at the portal plane. */
    STENCIL_VIEWS("stencil views"),
    /** The server streams meshes of the far side and the client draws them as ordinary geometry. */
    STREAMED_MESHES("streamed meshes");

    private final String label;

    PortalRenderPath(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
