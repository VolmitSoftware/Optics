package art.arcane.optics.gravity.mixin.client;

import art.arcane.optics.crossing.GravityFrame;
import art.arcane.optics.gravity.MinecraftGravity;
import art.arcane.optics.gravity.client.GravityRenderTransform;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EntityRenderer.class)
public abstract class GravityEntityRendererMixin {
    @WrapOperation(method = "renderNameTag", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(DDD)V"))
    private void optics$gravityNameTag(PoseStack poseStack, double x, double y, double z, Operation<Void> original,
                                          @Local(argsOnly = true) Entity entity) {
        GravityFrame frame = MinecraftGravity.frame(entity);
        if (frame.equals(GravityFrame.WORLD)) {
            original.call(poseStack, x, y, z);
            return;
        }
        // y already holds the half block the game adds above the attachment.
        Vector3f plate = GravityRenderTransform.nameplate(GravityRenderTransform.orientation(frame), (float) x, (float) y - 0.5F, (float) z);
        original.call(poseStack, (double) plate.x, plate.y + 0.5D, (double) plate.z);
    }
}
