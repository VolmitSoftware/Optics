package art.arcane.optics.crossing;

import art.arcane.optics.math.Angles;
import art.arcane.optics.math.Vec3d;
import art.arcane.optics.transform.Affine;
import art.arcane.optics.transform.Quaternion;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PoseTransformRebaseTest {
    @Test
    void tiltedScaledTravelKeepsBothPositionHistoriesRelativeToTheSelectedLanding() {
        Random random = new Random(421942);
        for (int i = 0; i < 4096; i++) {
            Vec3d feet = new Vec3d(-19584299.0, 32, 10103344);
            Vec3d target = new Vec3d(22754351, random.nextDouble() * 270, -5883187.5);
            Vec3d speed = new Vec3d(random.nextDouble(), random.nextDouble(), -0.7);
            Pose from = new Pose(feet, feet.subtract(speed), feet.subtract(speed.multiply(1.25)), speed,
                -179, -15, 179, -10, 170, 168, -178, 179);
            double scale = Math.pow(2, random.nextInt(9) - 4);
            Affine through = Affine.trs(new Vec3d(8, 70, -11),
                Quaternion.axisAngleDegrees(new Vec3d(1, -2, 3).normalize(), random.nextDouble() * 360),
                new Vec3d(scale, scale, scale));
            Vec3d velocity = through.vector(speed).add(Vec3d.UNIT_Y);
            Pose landed = PoseTransform.rebase(from, through, target, velocity, new Angles.Look(157, 86));
            assertEquals(target, landed.position());
            assertEquals(velocity, landed.velocity());
            assertTrue(target.subtract(landed.previousPosition()).distance(through.vector(speed)) < 1e-7);
            assertTrue(target.subtract(landed.oldPosition()).distance(through.vector(speed.multiply(1.25))) < 1e-7);
            assertEquals(-203, landed.yaw(), 0.0);
            assertEquals(2, landed.yaw() - landed.previousYaw(), 0.0);
            assertEquals(2, landed.bodyYaw() - landed.previousBodyYaw(), 0.0);
            assertEquals(3, landed.headYaw() - landed.previousHeadYaw(), 0.0);
            assertEquals(90, landed.previousPitch(), 0.0);
        }
    }
}
