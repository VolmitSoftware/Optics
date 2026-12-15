package art.arcane.optics.crossing;

import art.arcane.optics.frame.AxisPermutation;
import art.arcane.optics.math.Angles;
import art.arcane.optics.math.Face;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.transform.Affine;
import art.arcane.optics.transform.Quaternion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class PlacedOrientationTest {
    @Test
    void bothSidesUseTheExitNormalAndRespectGravityAndLookRules() {
        var from = new GravityFrame(AxisPermutation.of(Face.U, Face.W, Face.S));
        var to = new GravityFrame(AxisPermutation.of(Face.N, Face.U, Face.E));
        var rotation = Quaternion.axisAngleDegrees(new Vec3d(1, 3, -4).normalize(), 127.1);
        var toward = Affine.trs(new Vec3d(220, -72, 137), rotation, new Vec3d(2, 2, 2));
        var normal = rotation.rotate(Vec3d.UNIT_Z);
        for (boolean front : new boolean[] {false, true}) {
            for (float pitch : new float[] {-90, -89.99F, -12, 0, 89.99F, 90}) {
                Angles.Look look = new Angles.Look(175, pitch);
                Vec3d forward = from.toWorld(Angles.direction(look.yaw(), look.pitch()));
                for (OrientationRule rule : OrientationRule.values()) {
                    var actual = ArrivalOrientation.transfer(toward, normal, front, rule, from, to, look);
                    Vec3d expected = switch (rule) {
                        case FRAME -> rotation.rotate(forward);
                        case MIRROR -> Angles.reflect(rotation.rotate(forward), normal);
                        case LOOK -> forward;
                        case SNAP -> normal.multiply(front ? -1 : 1);
                    };
                    assertEquals(0, expected.distance(to.toWorld(Angles.direction(actual.yaw(), actual.pitch()))), 1e-6);
                    if (rule == OrientationRule.SNAP) {
                        assertEquals(0, actual.roll());
                    }
                }
            }
        }
    }

    @Test
    void lookingStraightUpOrDownPreservesYawWhenKeepingWorldLook() {
        for (float pitch : new float[] {-90, 90}) {
            var looking = new Angles.Look(124, pitch);
            var same = ArrivalOrientation.transfer(Affine.IDENTITY, Vec3d.UNIT_Z, false, OrientationRule.LOOK,
                GravityFrame.WORLD, GravityFrame.WORLD, looking);
            assertEquals(looking.yaw(), same.yaw(), 0.0001);
            assertEquals(looking.pitch(), same.pitch(), 0.0001);
            assertEquals(0, same.roll(), 0.0001);
        }
    }
}
