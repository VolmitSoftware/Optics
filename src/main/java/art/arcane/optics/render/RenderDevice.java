package art.arcane.optics.render;

import java.util.Locale;
import java.util.Objects;

/**
 * The GPU device backend the client renders through, and the two facts about it a portal renderer depends on: whether
 * shaders can clip against a user plane, and whether the main framebuffer carries a stencil attachment. Both are
 * required for stencil views; a device that promises neither falls back to streamed meshes.
 */
public record RenderDevice(String name, boolean shaderClipPlanes, boolean stencilAttachment) {
    public static final RenderDevice OPENGL = new RenderDevice("OpenGL", true, true);
    public static final RenderDevice VULKAN = new RenderDevice("Vulkan", false, false);
    public static final RenderDevice METAL = new RenderDevice("Metal", false, false);
    public static final RenderDevice UNKNOWN = new RenderDevice("unknown", false, false);

    public RenderDevice {
        Objects.requireNonNull(name, "name");
    }

    /** Resolves a backend name as the client reports it; unknown names are devices that promise nothing. */
    public static RenderDevice named(String name) {
        if (name == null || name.isBlank()) {
            return UNKNOWN;
        }
        if (name.equals(OPENGL.name)) {
            return OPENGL;
        }
        if (name.equals(VULKAN.name)) {
            return VULKAN;
        }
        if (name.equals(METAL.name)) {
            return METAL;
        }
        return new RenderDevice(name, false, false);
    }

    public boolean stencilViews() {
        return shaderClipPlanes && stencilAttachment;
    }

    public String key() {
        return name.toLowerCase(Locale.ROOT);
    }
}
