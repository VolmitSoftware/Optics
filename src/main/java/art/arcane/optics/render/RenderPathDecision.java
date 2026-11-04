package art.arcane.optics.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The portal render path chosen for a client and, when it is not stencil views, every condition that ruled them out.
 * Stencil views need a device with shader clip planes and a stencil attachment, a terrain owner that honours the clip
 * plane, and compiled clip shaders; failing any one of them sends the client to streamed meshes.
 */
public record RenderPathDecision(PortalRenderPath path, List<String> reasons) {
    public RenderPathDecision {
        Objects.requireNonNull(path, "path");
        reasons = List.copyOf(Objects.requireNonNull(reasons, "reasons"));
        if (path == PortalRenderPath.STENCIL_VIEWS && !reasons.isEmpty()) {
            throw new IllegalArgumentException("stencil views cannot carry reasons against them: " + reasons);
        }
        if (path == PortalRenderPath.STREAMED_MESHES && reasons.isEmpty()) {
            throw new IllegalArgumentException("streamed meshes need at least one reason");
        }
    }

    public static RenderPathDecision decide(RenderEnvironment environment, boolean clipShadersReady) {
        Objects.requireNonNull(environment, "environment");
        List<String> reasons = new ArrayList<String>();
        RenderDevice device = environment.device();
        if (!device.shaderClipPlanes()) {
            reasons.add("device " + device.name() + " has no shader clip planes");
        }
        if (!device.stencilAttachment()) {
            reasons.add("device " + device.name() + " has no stencil attachment");
        }
        environment.owner(RenderRole.TERRAIN).ifPresentOrElse(terrain -> {
            if (!terrain.clipsTerrain()) {
                reasons.add("terrain owner " + terrain.id() + " cannot be clipped");
            }
            if (terrain.sharedTerrain()) {
                reasons.add("terrain owner " + terrain.id() + " keeps one terrain store for the client");
            }
        }, () -> reasons.add("no module owns terrain"));
        if (!clipShadersReady) {
            reasons.add("clip shaders are not ready");
        }
        return new RenderPathDecision(reasons.isEmpty() ? PortalRenderPath.STENCIL_VIEWS : PortalRenderPath.STREAMED_MESHES, reasons);
    }

    public boolean stencilViews() {
        return path == PortalRenderPath.STENCIL_VIEWS;
    }

    /** The path's label, followed by the reasons when there are any. */
    public String describe() {
        return reasons.isEmpty() ? path.label() : path.label() + ": " + String.join(", ", reasons);
    }
}
