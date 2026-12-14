package art.arcane.optics.interaction;

import art.arcane.optics.frame.AxisPermutation;
import art.arcane.optics.frame.OpticTransform;
import art.arcane.optics.frame.Similarity;
import art.arcane.optics.math.Angles;
import art.arcane.optics.math.Face;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.transform.Affine;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class InteractionContextTest {
    @Test
    void rotatedScaledBodyAndEyeKeepTheirSeparationAndShareTheRayBudget() {
        var turn = OpticTransform.of(AxisPermutation.of(Face.N, Face.U, Face.E), 10, 0, 1);
        var transform = Similarity.of(turn, 2);
        var view = InteractionContext.map("remote", "face", transform, Vec3d.ZERO, new Vec3d(0, 1.5, 0),
            new Angles.Look(0, 0), new Vec3d(0, 1.5, 2), new ViewPick.Reach(5, 1));
        assertSame(transform, view.transform());
        assertEquals(view.entry(), view.affine().point(new Vec3d(0, 1.5, 2)));
        assertEquals(3, view.position().distance(view.eye()), 1e-9);
        assertEquals(4, view.entry().distance(view.eye()), 1e-9);
        assertEquals(0, Angles.direction(view.look().yaw(), view.look().pitch()).distance(Vec3d.UNIT_X), 1e-6);
        assertEquals(new ViewPick.Reach(10, 2), view.reach());
        assertEquals(new ViewPick.Reach(6, 0), view.remaining());
        assertEquals(new Vec3d(0, 1.5, 2), view.toSource(view.entry()));
    }

    @Test
    void affineMappingUsesStretchAlongTheRayAndInvertsFeedback() {
        var transform = Affine.of(1, 0, 3, 9, 0, 2, 0, 4, 0, 0, 4, 0);
        Vec3d eye = new Vec3d(0, 1, 0);
        Vec3d entry = new Vec3d(0, 1, 2);
        var view = InteractionContext.map("destination", "hit", transform, Vec3d.ZERO, eye,
            new Angles.Look(0, 0), entry, new ViewPick.Reach(5, 1));
        assertSame(transform, view.affine());
        assertEquals(transform.point(eye), view.eye());
        assertEquals(transform.point(Vec3d.ZERO), view.position());
        assertEquals(new ViewPick.Reach(25, 5), view.reach());
        assertEquals(new ViewPick.Reach(15, 0), view.remaining());
        assertEquals(0, view.toSource(view.entry()).distance(entry), 1e-9);
        assertEquals(0, Angles.direction(view.look().yaw(), view.look().pitch()).distance(new Vec3d(0.6, 0, 0.8)), 1e-6);
    }

    @Test
    void scopeIsIsolatedByIdentityAndRestoresOuterCallbackAfterFailure() {
        var scope = new InteractionScope<String, String>();
        String actor = new String("actor");
        assertNull(scope.current(actor));
        scope.run(actor, "outer", () -> {
            assertNull(scope.current(new String("actor")));
            assertNull(java.util.concurrent.CompletableFuture.supplyAsync(() -> scope.current(actor)).join());
            assertThrows(IllegalStateException.class, () -> scope.run(actor, "inner", () -> {
                assertEquals("inner", scope.current(actor));
                throw new IllegalStateException();
            }));
            assertEquals("outer", scope.current(actor));
        });
        assertNull(scope.current(actor));
    }

    @Test
    void aBurstCannotBuyTicksAndInputGapsPauseThenExpire() {
        var held = new HeldAction<String>();
        assertTrue(held.start(1, "stone", 3));
        assertTrue(held.hold(1, 1, "stone", 3));
        assertTrue(held.hold(1, 2, "stone", 3));
        assertEquals(HeldAction.Step.ADVANCE, held.step(3, 5));
        assertEquals(HeldAction.Step.IDLE, held.step(3, 5));
        assertEquals(HeldAction.Step.PAUSED, held.step(4, 5));
        assertEquals(HeldAction.Step.EXPIRED, held.step(9, 5));
        assertFalse(held.hold(1, 3, "stone", 10));
        assertTrue(held.start(2, "stone", 10));
        assertFalse(held.start(3, "stone", 10));
        assertNull(held.target());
    }

    @Test
    void predictionNeverFinishesAnActionAndClearsOnDenial() {
        var preview = new ProgressPreview(10);
        assertEquals(-1, preview.stage());
        preview.advance(0.05f);
        assertEquals(0, preview.stage());
        assertFalse(preview.acknowledged());
        preview.advance(2f);
        assertEquals(0, preview.stage());
        preview.confirm(3);
        assertEquals(3, preview.stage());
        preview.advance(0.8f);
        assertEquals(4, preview.stage());
        preview.confirm(9);
        preview.advance(1f);
        assertEquals(9, preview.stage());
        preview.reset();
        assertEquals(-1, preview.stage());
        assertFalse(preview.acknowledged());
    }
}
