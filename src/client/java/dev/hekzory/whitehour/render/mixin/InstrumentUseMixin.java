package dev.hekzory.whitehour.render.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.hekzory.whitehour.knowledge.Discovery;
import dev.hekzory.whitehour.render.InstrumentGrip;
import dev.hekzory.whitehour.world.WardSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Inspect once per press without suppressing the normal held-use loop for block placement. */
@Mixin(Minecraft.class)
abstract class InstrumentUseMixin {
    @Shadow public LocalPlayer player;
    @Unique private boolean whitehour$repeating;

    // The first call consumes queued clicks. The second runs only while the key stays down.
    @WrapOperation(method = "handleKeybinds", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Minecraft;startUseItem()V", ordinal = 1))
    private void whitehour$repeatUse(Minecraft client, Operation<Void> original) {
        whitehour$repeating = true;
        try {
            original.call(client);
        } finally {
            whitehour$repeating = false;
        }
    }

    // By this point entity interaction, block interaction and placement have had their turn.
    @Inject(method = "startUseItem", cancellable = true, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;useItem("
                    + "Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)"
                    + "Lnet/minecraft/world/InteractionResult;"))
    private void whitehour$skipRepeatedReading(CallbackInfo ci, @Local ItemStack heldItem) {
        if (whitehour$repeating && !player.isSpectator()
                && (InstrumentGrip.clock(heldItem) || InstrumentGrip.gauge(heldItem)
                    || heldItem.getItem() instanceof Discovery.RecordItem)) ci.cancel();
    }

    @Inject(method = "startUseItem", cancellable = true, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;useItemOn("
                    + "Lnet/minecraft/client/player/LocalPlayer;Lnet/minecraft/world/InteractionHand;"
                    + "Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;"))
    private void whitehour$skipRepeatedInspection(CallbackInfo ci, @Local InteractionHand hand,
                                                  @Local BlockHitResult hit) {
        if (!whitehour$repeating || hand != InteractionHand.MAIN_HAND || player.isSpectator()) return;
        // Match vanilla's bypass of useWithoutItem when sneaking with an item in either hand.
        if (player.isSecondaryUseActive() && (!player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty())) return;
        var state = player.level().getBlockState(hit.getBlockPos());
        if (WardSystem.instrument(state) != null || state.getBlock() instanceof Discovery.Inscription) ci.cancel();
    }
}
