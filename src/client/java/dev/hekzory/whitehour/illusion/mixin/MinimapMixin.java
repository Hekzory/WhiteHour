package dev.hekzory.whitehour.illusion.mixin;

import dev.hekzory.whitehour.client.ClientFog;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "xaero.hud.minimap.module.MinimapRenderer", remap = false)
abstract class MinimapMixin {
    // Cancel the module before it submits the normal or enlarged map and its compass.
    @Inject(method = "render(Lxaero/hud/minimap/module/MinimapSession;"
            + "Lxaero/hud/render/module/ModuleRenderContext;"
            + "Lnet/minecraft/client/gui/GuiGraphicsExtractor;F)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void whitehour$hideMinimap(CallbackInfo ci) {
        if (ClientFog.obscureMaps()) ci.cancel();
    }
}
