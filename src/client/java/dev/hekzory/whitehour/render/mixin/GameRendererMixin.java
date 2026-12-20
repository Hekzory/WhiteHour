package dev.hekzory.whitehour.render.mixin;

import dev.hekzory.whitehour.render.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void whitehour$prepareMist(CallbackInfo ci) {
        FogRenderer.begin((GameRenderer) (Object) this);
    }

    // Fabric AFTER_RENDER_PASS fires before the optional OIT pass. Wait until
    // both transparency modes have finished, but leave the hand and HUD clear.
    @Inject(method = "render3dHud", at = @At("HEAD"))
    private void whitehour$drawValleyFog(CallbackInfo ci) {
        FogRenderer.render((GameRenderer) (Object) this);
    }
}
