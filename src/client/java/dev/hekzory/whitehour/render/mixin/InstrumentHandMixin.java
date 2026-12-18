package dev.hekzory.whitehour.render.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.hekzory.whitehour.render.FieldInstruments;
import dev.hekzory.whitehour.render.InstrumentGrip;
import dev.hekzory.whitehour.render.LanternPose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
abstract class InstrumentHandMixin {
    @Shadow
    protected abstract void submitPlayerHand(PoseStack pose, SubmitNodeCollector collector, int light,
                                             HumanoidArm arm, PlayerRenderState player);

    // At submission the pose already includes the current equip and swing animations.
    @Inject(method = "submitArmWithItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit("
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V"))
    private void whitehour$holdInstrument(PlayerRenderState player, FirstPersonHandsAndItemsRenderState hands,
            float partialTick, float pitch, InteractionHand hand, float swing, ItemStack stack, float equip,
            PoseStack pose, SubmitNodeCollector collector, int light, CallbackInfo ci) {
        var avatar = player.avatarRenderState;
        if (avatar == null || avatar.isInvisible) return;
        var grip = InstrumentGrip.forItem(stack);
        if (grip == null) return;
        var model = hand == InteractionHand.MAIN_HAND ? hands.mainHandRenderState : hands.offHandRenderState;
        if (model.isEmpty()) return;

        var arm = hand.asArm(avatar.mainArm);
        var camera = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        var bounds = model.getModelBoundingBox();
        var signal = LanternPose.get(avatar);
        float lift = signal != null && signal.arm() == arm ? signal.lift() : 0;
        if (lift > 0) {
            pose.translate((arm == HumanoidArm.RIGHT ? -0.07f : 0.07f) * lift, 0.29f * lift, -0.04f * lift);
        }
        if (swing > 0) grip.steadyLantern(pose, bounds, arm, camera);
        grip.sway(pose, bounds, arm, partialTick, lift);
        float inspect = FieldInstruments.inspection(hand, partialTick);
        if (inspect > 0) pose.translate((arm == HumanoidArm.RIGHT ? -0.07f : 0.07f) * inspect, 0.08f * inspect, 0.04f * inspect);
        pose.pushPose();
        try {
            grip.apply(pose, bounds, arm, avatar.skin.model(), camera);
            submitPlayerHand(pose, collector, light, arm, player);
        } finally {
            pose.popPose();
        }
    }
}
