package art.arcane.optics.render;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RenderPathDecisionTest {
    private static final RenderModules MODULES = new RenderModules()
        .register(RenderModule.of("sodium", "sodium.class", true, RenderRole.TERRAIN))
        .register(RenderModule.of("metal_shaders", "metal.class", false, RenderRole.TERRAIN, RenderRole.SHADING).withSharedTerrain())
        .register(RenderModule.builtin("vanilla", true, RenderRole.TERRAIN));

    @Test
    void stencilViewsWhenDeviceTerrainAndClipShadersAllAgree() {
        RenderEnvironment environment = MODULES.resolve(new FakeRenderProbe().with("sodium.class").device("OpenGL"));
        RenderPathDecision decision = RenderPathDecision.decide(environment, true);
        assertEquals(PortalRenderPath.STENCIL_VIEWS, decision.path());
        assertTrue(decision.stencilViews());
        assertEquals(List.of(), decision.reasons());
    }

    @Test
    void streamedMeshesNameEveryFailedCondition() {
        RenderEnvironment environment = MODULES.resolve(new FakeRenderProbe().with("metal.class").device("Metal"));
        RenderPathDecision decision = RenderPathDecision.decide(environment, false);
        assertEquals(PortalRenderPath.STREAMED_MESHES, decision.path());
        assertFalse(decision.stencilViews());
        assertEquals(List.of(
            "device Metal has no shader clip planes",
            "device Metal has no stencil attachment",
            "terrain owner metal_shaders cannot be clipped",
            "terrain owner metal_shaders keeps one terrain store for the client",
            "clip shaders are not ready"), decision.reasons());
    }

    @Test
    void sharedTerrainKeepsOneWorldRendererAndStreamsViewsEvenOnOpenGl() {
        RenderModules modules = new RenderModules()
            .register(RenderModule.of("shared", "shared.class", true, RenderRole.TERRAIN).withSharedTerrain())
            .register(RenderModule.builtin("vanilla", true, RenderRole.TERRAIN));
        RenderEnvironment shared = modules.resolve(new FakeRenderProbe().with("shared.class").device("OpenGL"));
        RenderEnvironment vanilla = modules.resolve(new FakeRenderProbe().device("OpenGL"));
        assertFalse(shared.worldRendererPerLevel());
        assertTrue(vanilla.worldRendererPerLevel());
        assertEquals(List.of("terrain owner shared keeps one terrain store for the client"), RenderPathDecision.decide(shared, true).reasons());
        assertTrue(RenderPathDecision.decide(vanilla, true).stencilViews());
    }

    @Test
    void onlyATerrainOwnerMayClaimASharedTerrainStore() {
        assertThrows(IllegalArgumentException.class, () -> RenderModule.of("shading", "shading.class", false, RenderRole.SHADING).withSharedTerrain());
    }

    @Test
    void clipShadersAloneDecideOnAnOpenGlVanillaClient() {
        RenderEnvironment environment = MODULES.resolve(new FakeRenderProbe().device("OpenGL"));
        assertEquals(List.of("clip shaders are not ready"), RenderPathDecision.decide(environment, false).reasons());
        assertEquals(PortalRenderPath.STENCIL_VIEWS, RenderPathDecision.decide(environment, true).path());
    }

    @Test
    void missingDeviceAndMissingTerrainOwnerAreReasonsToo() {
        RenderEnvironment environment = new RenderModules().resolve(new FakeRenderProbe());
        RenderPathDecision decision = RenderPathDecision.decide(environment, true);
        assertEquals(List.of(
            "device unknown has no shader clip planes",
            "device unknown has no stencil attachment",
            "no module owns terrain"), decision.reasons());
    }

    @Test
    void decisionRecordIsConsistentAndUnmodifiable() {
        assertThrows(IllegalArgumentException.class, () -> new RenderPathDecision(PortalRenderPath.STENCIL_VIEWS, List.of("x")));
        assertThrows(IllegalArgumentException.class, () -> new RenderPathDecision(PortalRenderPath.STREAMED_MESHES, List.of()));
        RenderPathDecision decision = new RenderPathDecision(PortalRenderPath.STREAMED_MESHES, new java.util.ArrayList<String>(List.of("x")));
        assertThrows(UnsupportedOperationException.class, () -> decision.reasons().clear());
        assertEquals("streamed meshes: x", decision.describe());
        assertEquals("stencil views", new RenderPathDecision(PortalRenderPath.STENCIL_VIEWS, List.of()).describe());
    }
}
