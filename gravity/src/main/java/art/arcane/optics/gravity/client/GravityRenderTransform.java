package art.arcane.optics.gravity.client;

import art.arcane.optics.crossing.GravityFrame;
import art.arcane.optics.frame.AxisPermutation;
import art.arcane.optics.transform.Quaternion;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class GravityRenderTransform {
    /** Twice the height of a nameplate's middle above its attachment. */
    private static final float NAMEPLATE_MIRROR = 0.8F;

    private GravityRenderTransform() {
    }

    public static Quaternionf orientation(GravityFrame frame) {
        return rotation(frame.orientation());
    }

    public static Quaternionf rotation(AxisPermutation permutation) {
        Quaternion rotation = Quaternion.of(permutation);
        return new Quaternionf((float) rotation.x(), (float) rotation.y(), (float) rotation.z(), (float) rotation.w());
    }

    public static Quaternionf camera(GravityFrame frame, float yaw, float pitch) {
        Quaternionf local = new Quaternionf().rotationYXZ((float) Math.PI - (float) Math.toRadians(yaw),
            -(float) Math.toRadians(pitch), 0.0F);
        return orientation(frame).mul(local);
    }

    /** Turns a nameplate attachment with the body and mirrors the half block the game adds upward for a body hanging down. */
    public static Vector3f nameplate(Quaternionf model, float x, float y, float z) {
        float up = model.transform(new Vector3f(0.0F, 1.0F, 0.0F)).y;
        return model.transform(new Vector3f(x, y, z)).add(0.0F, NAMEPLATE_MIRROR * Math.min(0.0F, up), 0.0F);
    }

    public static Quaternionf through(AxisPermutation portalRotation, Quaternionf camera) {
        return rotation(portalRotation).mul(camera);
    }
}
