package dev.hekzory.whitehour.illusion.mixin.memory;

import dev.hekzory.whitehour.illusion.ActionRecorder;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BowItem.class)
abstract class BowReleaseMixin {
    @Inject(method = "releaseUsing", at = @At("RETURN"))
    private void whitehour$rememberShot(ItemStack bow, Level level, LivingEntity entity, int remaining,
                                        CallbackInfoReturnable<Boolean> result) {
        if (entity instanceof LocalPlayer local && result.getReturnValueZ()) ActionRecorder.shot(local);
    }
}
