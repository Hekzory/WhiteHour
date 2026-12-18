package dev.hekzory.whitehour.render.mixin;

import dev.hekzory.whitehour.NameVisibility;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AvatarRenderer.class)
abstract class AvatarRendererMixin {
    @Inject(method = "shouldShowName(Lnet/minecraft/world/entity/Avatar;D)Z", at = @At("HEAD"), cancellable = true)
    private void whitehour$hideExposedName(Avatar avatar, double distanceSquared, CallbackInfoReturnable<Boolean> result) {
        if (avatar instanceof RemotePlayer target && NameVisibility.isHidden(target)) result.setReturnValue(false);
    }
}
