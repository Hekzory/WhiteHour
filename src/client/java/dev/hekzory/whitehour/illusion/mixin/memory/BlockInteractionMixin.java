package dev.hekzory.whitehour.illusion.mixin.memory;

import dev.hekzory.whitehour.illusion.ActionRecorder;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class BlockInteractionMixin {
    @Inject(method = "useWithoutItem", at = @At("RETURN"))
    private void whitehour$rememberUse(Level level, Player player, BlockHitResult hit,
                                       CallbackInfoReturnable<InteractionResult> result) {
        if (player instanceof LocalPlayer local && result.getReturnValue().consumesAction()) {
            ActionRecorder.used(local, hit.getBlockPos(), (BlockState) (Object) this);
        }
    }
}
