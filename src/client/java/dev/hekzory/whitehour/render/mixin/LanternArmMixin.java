package dev.hekzory.whitehour.render.mixin;

import dev.hekzory.whitehour.render.LanternPose;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HumanoidModel.class)
abstract class LanternArmMixin {
    @Shadow
    public abstract ModelPart getArm(HumanoidArm arm);

    // The base model and the armour layers share this pose.
    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V", at = @At("TAIL"))
    private void whitehour$raiseLantern(HumanoidRenderState state, CallbackInfo ci) {
        if (!(state instanceof AvatarRenderState avatar)) return;
        var signal = LanternPose.get(avatar);
        if (signal == null) return;
        ModelPart arm = getArm(signal.arm());
        arm.xRot -= signal.pitch(state.isCrouching);
        arm.yRot += signal.outward();
    }
}
