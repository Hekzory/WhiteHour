package dev.hekzory.whitehour.illusion.mixin.memory;

import dev.hekzory.whitehour.illusion.ActionRecorder;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class NearbySoundMixin {
    @Inject(method = "handleSoundEvent", at = @At("RETURN"))
    private void whitehour$observeAction(ClientboundSoundPacket packet, CallbackInfo ci) {
        ActionRecorder.observed(packet);
    }
}
