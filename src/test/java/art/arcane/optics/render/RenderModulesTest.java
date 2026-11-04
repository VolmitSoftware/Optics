package art.arcane.optics.render;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RenderModulesTest {
    private static final String SODIUM_MARKER = "net/caffeinemc/mods/sodium/client/render/SodiumWorldRenderer.class";
    private static final String IRIS_MARKER = "net/irisshaders/iris/Iris.class";
    private static final String DH_MARKER = "com/seibel/distanthorizons/core/api/internal/ClientApi.class";
    private static final String METAL_MARKER = "mcopt/metal/Preload.class";

    private static RenderModules wormholes() {
        return new RenderModules()
            .register(RenderModule.of("sodium", SODIUM_MARKER, true, RenderRole.TERRAIN))
            .register(RenderModule.of("iris", IRIS_MARKER, false, RenderRole.SHADING))
            .register(RenderModule.of("distant_horizons", DH_MARKER, false, RenderRole.LOD))
            .register(RenderModule.of("iris_distant_horizons", "net/irisshaders/iris/compat/dh/LodRendererEvents.class", false))
            .register(RenderModule.of("metal_shaders", METAL_MARKER, false, RenderRole.TERRAIN, RenderRole.SHADING))
            .register(RenderModule.builtin("vanilla", true, RenderRole.TERRAIN));
    }

    @Test
    void builtinModuleIsPresentWithoutAnyMarker() {
        RenderEnvironment environment = wormholes().resolve(new FakeRenderProbe().device("OpenGL"));
        assertEquals(List.of("vanilla"), environment.present().stream().map(RenderModule::id).toList());
        assertEquals(Optional.of("vanilla"), environment.owner(RenderRole.TERRAIN).map(RenderModule::id));
        assertTrue(environment.owner(RenderRole.SHADING).isEmpty());
        assertTrue(environment.owner(RenderRole.LOD).isEmpty());
        assertTrue(environment.clipsTerrain());
        assertEquals("opengl/vanilla/none", environment.describe());
    }

    @Test
    void firstRegisteredPresentModuleOwnsEachRole() {
        RenderEnvironment environment = wormholes().resolve(new FakeRenderProbe().with(SODIUM_MARKER, IRIS_MARKER, DH_MARKER).device("OpenGL"));
        assertEquals(Optional.of("sodium"), environment.owner(RenderRole.TERRAIN).map(RenderModule::id));
        assertEquals(Optional.of("iris"), environment.owner(RenderRole.SHADING).map(RenderModule::id));
        assertEquals(Optional.of("distant_horizons"), environment.owner(RenderRole.LOD).map(RenderModule::id));
        assertTrue(environment.installed("sodium"));
        assertTrue(environment.installed("vanilla"));
        assertFalse(environment.installed("iris_distant_horizons"));
        assertFalse(environment.installed("metal_shaders"));
        assertEquals("opengl/sodium/iris", environment.describe());
    }

    @Test
    void markerOnlyModuleIsInstalledWithoutOwningARole() {
        RenderEnvironment environment = wormholes().resolve(new FakeRenderProbe()
            .with(IRIS_MARKER, DH_MARKER, "net/irisshaders/iris/compat/dh/LodRendererEvents.class"));
        assertTrue(environment.installed("iris_distant_horizons"));
        assertEquals(Optional.of("iris"), environment.owner(RenderRole.SHADING).map(RenderModule::id));
    }

    @Test
    void metalShadersOwnsTerrainAndShadingAndCannotBeClipped() {
        RenderEnvironment environment = wormholes().resolve(new FakeRenderProbe().with(METAL_MARKER).device("Metal"));
        assertEquals(Optional.of("metal_shaders"), environment.owner(RenderRole.TERRAIN).map(RenderModule::id));
        assertEquals(Optional.of("metal_shaders"), environment.owner(RenderRole.SHADING).map(RenderModule::id));
        assertFalse(environment.clipsTerrain());
        assertEquals(RenderDevice.METAL, environment.device());
        assertEquals("metal/metal_shaders/metal_shaders", environment.describe());
    }

    @Test
    void withDeviceKeepsModulesAndSwapsTheDevice() {
        RenderEnvironment before = wormholes().resolve(new FakeRenderProbe().with(SODIUM_MARKER));
        assertEquals(RenderDevice.UNKNOWN, before.device());
        RenderEnvironment after = before.withDevice(RenderDevice.OPENGL);
        assertEquals(RenderDevice.OPENGL, after.device());
        assertEquals(before.present(), after.present());
        assertEquals(before.owner(RenderRole.TERRAIN), after.owner(RenderRole.TERRAIN));
    }

    @Test
    void registryRejectsDuplicateIdsAndClipClaimsWithoutTerrain() {
        RenderModules modules = new RenderModules().register(RenderModule.builtin("vanilla", true, RenderRole.TERRAIN));
        assertThrows(IllegalArgumentException.class, () -> modules.register(RenderModule.builtin("vanilla", true, RenderRole.TERRAIN)));
        assertThrows(IllegalArgumentException.class, () -> RenderModule.of("iris", IRIS_MARKER, true, RenderRole.SHADING));
        assertThrows(IllegalArgumentException.class, () -> RenderModule.of(" ", IRIS_MARKER, false, RenderRole.SHADING));
        assertThrows(IllegalArgumentException.class, () -> RenderModule.of("iris", "", false, RenderRole.SHADING));
    }

    @Test
    void environmentCollectionsAreUnmodifiable() {
        RenderEnvironment environment = wormholes().resolve(new FakeRenderProbe().with(SODIUM_MARKER));
        assertThrows(UnsupportedOperationException.class, () -> environment.present().clear());
        assertThrows(UnsupportedOperationException.class, () -> environment.owners().clear());
    }
}
