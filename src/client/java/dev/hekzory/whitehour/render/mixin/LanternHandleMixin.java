package dev.hekzory.whitehour.render.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.hekzory.whitehour.render.LanternPose;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerModel.class)
abstract class LanternHandleMixin {
    @Inject(method = "translateToHand(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;"
            + "Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;)V", at = @At("TAIL"))
    private void whitehour$hangFromPalm(AvatarRenderState avatar, HumanoidArm arm, PoseStack pose, CallbackInfo ci) {
        var signal = LanternPose.get(avatar);
        if (signal != null && signal.arm() == arm) {
            pose.rotateAround(Axis.XP.rotation(signal.pitch(avatar.isCrouching)), 0, LanternPose.PALM, -LanternPose.GRIP);
        }
    }
}
