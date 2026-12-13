package dev.hekzory.whitehour.illusion.mixin;

import dev.hekzory.whitehour.client.ClientFog;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "xaero.hud.minimap.waypoint.render.world.WaypointWorldRenderer", remap = false)
abstract class WaypointMixin {
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true, require = 0)
    private void whitehour$hideMarkers(CallbackInfoReturnable<Boolean> cir) {
        if (ClientFog.obscureMaps()) cir.setReturnValue(false);
    }
}
