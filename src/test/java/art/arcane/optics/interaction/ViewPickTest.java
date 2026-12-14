package art.arcane.optics.interaction;

import java.util.List;
import java.util.UUID;

import art.arcane.optics.aperture.ApertureDescriptor;
import art.arcane.optics.frame.AxisPermutation;
import art.arcane.optics.frame.OpticTransform;
import art.arcane.optics.frame.Similarity;
import art.arcane.optics.interaction.ViewPick.Opening;
import art.arcane.optics.interaction.ViewPick.Outcome;
import art.arcane.optics.interaction.ViewPick.Reach;
import art.arcane.optics.interaction.ViewPick.Segment;
import art.arcane.optics.math.Face;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.shape.ShapeDescriptor;
import art.arcane.optics.stream.ViewStreamMessage;
import art.arcane.optics.transform.Affine;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ViewPickTest {
    private static final Vec3d EYE = new Vec3d(0.5, 0.5, -1.5);
    private static final Reach REACH = new Reach(5, 3);
    private static final Segment<String> EMPTY = new Segment<>(true, null);

    private static Opening<String> opening(int z, int id) {
        var aperture = new ApertureDescriptor(0, 0, z, Face.N.ordinal(), true, 0, false, 1, 1, new long[] {1},
            null, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, null);
        return new Opening<>(new UUID(0, id), 8, aperture, Similarity.of(OpticTransform.IDENTITY, 2), "level" + id);
    }

    @Test
    void closestThenStableIdAndSeparateScaledRanges() {
        var first = opening(0, 2);
        var result = ViewPick.trace(EYE, Vec3d.UNIT_Z, REACH, List.of(opening(1, 1), opening(0, 3), first),
            (route, from, to, reach) -> {
                if (route == null) {
                    assertEquals(EYE, from);
                    assertEquals(new Vec3d(0.5, 0.5, 0.5), to);
                    return EMPTY;
                }
                assertEquals("level2", route);
                assertEquals(new Vec3d(1, 1, 1), from);
                assertEquals(new Vec3d(1, 1, 7), to);
                assertEquals(new Reach(6, 2), reach);
                return new Segment<>(true, "north face");
            });
        assertEquals(Outcome.HIT, result.outcome());
        assertEquals("north face", result.hit());
        assertSame(first, result.opening());
        assertEquals(Vec3d.UNIT_Z, result.look());
    }

    @Test
    void rotatedViewMapsEntryAndNormalizesLookWithoutExtendingEntityReach() {
        var original = opening(0, 1);
        var turn = OpticTransform.of(AxisPermutation.of(Face.N, Face.U, Face.E), 10, 0, 1);
        var view = new Opening<>(original.id(), 8, original.surface(), Similarity.of(turn, 1), original.route());
        var pick = ViewPick.trace(EYE, Vec3d.UNIT_Z.multiply(3), new Reach(5, 1), List.of(view),
            (route, from, to, reach) -> {
                if (route != null) {
                    assertEquals(new Vec3d(10.5, 0.5, 0.5), from);
                    assertEquals(new Vec3d(13.5, 0.5, 0.5), to);
                    assertEquals(new Reach(3, 0), reach);
                }
                return EMPTY;
            });
        assertEquals(Outcome.EMPTY, pick.outcome());
        assertEquals(0, pick.look().distance(Vec3d.UNIT_X), 1e-12);
    }

    @Test
    void animatedPlaneUsesTheLiveRayAndDirectionalStretchWithStableIdentity() {
        var original = opening(10, 1);
        assertSame(original, original.withAffine(null));
        var plane = Affine.translation(0.5, 0.5, 0.5).compose(Affine.scale(1, 1, -1));
        var toward = Affine.of(0, 0, 3, 8, 0, 2, 0, 0, -1, 0, 0, 1);
        var sample = new ViewStreamMessage.PortalAffine(7, 90, plane, toward, ShapeDescriptor.FULL);
        var view = original.withAffine(sample);
        assertEquals(original.id(), view.id());
        assertEquals(original.revision(), view.revision());
        assertSame(original.route(), view.route());
        var result = ViewPick.trace(EYE, Vec3d.UNIT_Z, REACH, List.of(view), (route, from, to, reach) -> {
            if (route == null) {
                assertEquals(new Vec3d(0.5, 0.5, 0.5), to);
                return EMPTY;
            }
            assertEquals(new Vec3d(9.5, 1, 0.5), from);
            assertEquals(new Vec3d(18.5, 1, 0.5), to);
            assertEquals(new Reach(9, 3), reach);
            return new Segment<>(true, "block");
        });
        assertEquals(Outcome.HIT, result.outcome());
        assertEquals(Vec3d.UNIT_X, result.look());
        assertEquals(result.look(), view.targetLook(Vec3d.UNIT_Z.multiply(2)));
        assertEquals(new Vec3d(9.5, 1, 0.5), view.targetPoint(result.entry()));
    }

    @Test
    void rotatedReadOnlyOpeningBlocksFartherTargetsExceptThroughHoles() {
        var surface = new ApertureDescriptor(0, 0, 0, Face.N.ordinal(), true, 0, false, 2, 2, new long[]{13},
            null, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, null);
        var plane = Affine.of(0, 0, -1, 3, 0, 1, 0, 0, 1, 0, 0, 0);
        var sample = new ViewStreamMessage.PortalAffine(1, 2, plane, Affine.IDENTITY, ShapeDescriptor.parse("circle"));
        var barrier = Opening.<String>readOnly(new UUID(0, 1), 8, surface).withAffine(sample);
        var farther = opening(3, 3).withAffine(new ViewStreamMessage.PortalAffine(2, 2,
            Affine.translation(1, 0, 0).compose(plane), Affine.IDENTITY, ShapeDescriptor.FULL));
        var blocked = ViewPick.trace(new Vec3d(0, 0.2, 0.2), Vec3d.UNIT_X, REACH, List.of(farther, barrier),
            (route, from, to, reach) -> {
                assertNull(route);
                assertEquals(3, to.x());
                return EMPTY;
            });
        assertEquals(Outcome.READ_ONLY, blocked.outcome());
        assertSame(barrier, blocked.opening());
        for (Vec3d eye : List.of(new Vec3d(0, -0.2, 0.2), new Vec3d(0, 0.9, 0.9))) {
            var pick = ViewPick.trace(eye, Vec3d.UNIT_X, REACH, List.of(barrier, farther), (r, a, b, d) -> EMPTY);
            assertEquals(Outcome.EMPTY, pick.outcome());
            assertSame(farther, pick.opening());
        }
        assertEquals(Outcome.LOCAL, ViewPick.trace(new Vec3d(4, 0.2, 0.2), Vec3d.UNIT_X.negate(), REACH,
            List.of(barrier), (r, a, b, d) -> fail()).outcome());
    }

    @Test
    void localOcclusionAndOpeningMissStayLocal() {
        var openings = List.of(opening(0, 1));
        assertEquals(Outcome.LOCAL, ViewPick.trace(EYE, Vec3d.UNIT_Z, REACH, openings, (route, a, b, reach) -> {
            assertNull(route);
            return new Segment<>(true, "door");
        }).outcome());
        assertEquals(Outcome.LOCAL, ViewPick.trace(EYE.add(Vec3d.UNIT_X), Vec3d.UNIT_Z, REACH, openings,
            (route, a, b, reach) -> fail()).outcome());
    }

    @Test
    void missingEmptyAndReadOnlyNeverFallThrough() {
        var opening = opening(0, 1);
        var views = List.of(opening);
        assertEquals(Outcome.EMPTY, ViewPick.trace(EYE, Vec3d.UNIT_Z, REACH, views, (r,a,b,d) -> EMPTY).outcome());
        assertEquals(Outcome.UNAVAILABLE, ViewPick.trace(EYE, Vec3d.UNIT_Z, REACH, views,
            (r,a,b,d) -> r == null ? EMPTY : Segment.unavailable()).outcome());
        var barrier = Opening.<String>readOnly(opening.id(), 1, opening.surface());
        assertEquals(Outcome.READ_ONLY, ViewPick.trace(EYE, Vec3d.UNIT_Z, REACH, List.of(opening(1, 2), barrier),
            (r,a,b,d) -> { assertNull(r); return EMPTY; }).outcome());
    }

    @Test
    void inputsCannotResumeAnExpiredTargetOrCancelANewerOne() {
        var held = new HeldAction<String>();
        assertTrue(held.start(1, "revision 1", 0));
        assertTrue(held.hold(1, 1, "revision 1", 1));
        assertFalse(held.hold(1, 1, "revision 1", 2));
        assertTrue(held.expired(7, 5));
        assertFalse(held.hold(1, 2, "revision 2", 7));
        assertNull(held.target());
        assertFalse(held.start(1, "revision 1", 8));
        assertTrue(held.start(2, "revision 2", 8));
        assertFalse(held.cancel(1, 3));
        assertTrue(held.cancel(2, 1));
        assertFalse(held.hold(2, 2, "revision 2", 9));
    }
}
