package art.arcane.optics.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RenderDeviceTest {
    @Test
    void openGlIsTheOnlyKnownDeviceWithStencilViews() {
        assertTrue(RenderDevice.OPENGL.shaderClipPlanes());
        assertTrue(RenderDevice.OPENGL.stencilAttachment());
        assertTrue(RenderDevice.OPENGL.stencilViews());
        assertFalse(RenderDevice.VULKAN.stencilViews());
        assertFalse(RenderDevice.METAL.stencilViews());
        assertFalse(RenderDevice.UNKNOWN.stencilViews());
    }

    @Test
    void namedResolvesKnownBackendNamesExactly() {
        assertSame(RenderDevice.OPENGL, RenderDevice.named("OpenGL"));
        assertSame(RenderDevice.VULKAN, RenderDevice.named("Vulkan"));
        assertSame(RenderDevice.METAL, RenderDevice.named("Metal"));
    }

    @Test
    void namedPromisesNothingForUnknownEmptyOrMissingNames() {
        assertSame(RenderDevice.UNKNOWN, RenderDevice.named(null));
        assertSame(RenderDevice.UNKNOWN, RenderDevice.named(""));
        RenderDevice other = RenderDevice.named("WebGPU");
        assertEquals("WebGPU", other.name());
        assertFalse(other.shaderClipPlanes());
        assertFalse(other.stencilAttachment());
    }

    @Test
    void keyIsLowerCaseAndNamesTheUnknownDevice() {
        assertEquals("opengl", RenderDevice.OPENGL.key());
        assertEquals("metal", RenderDevice.METAL.key());
        assertEquals("unknown", RenderDevice.UNKNOWN.key());
    }
}
