package dev.hekzory.whitehour.illusion.mixin;

import dev.hekzory.whitehour.NameVisibility;
import dev.hekzory.whitehour.illusion.XaeroMaps;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Both the minimap and World Map use the entity lists assembled by Minimap. */
@Pseudo
@Mixin(targets = "xaero.hud.minimap.radar.state.RadarList", remap = false)
abstract class RadarListMixin {
    @Inject(method = "add(Lnet/minecraft/world/entity/Entity;)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private void whitehour$hideExposedPlayer(Entity entity, CallbackInfoReturnable<Boolean> result) {
        XaeroMaps.observeRadar();
        if (entity instanceof RemotePlayer player && NameVisibility.isHidden(player)) result.setReturnValue(false);
    }
}
