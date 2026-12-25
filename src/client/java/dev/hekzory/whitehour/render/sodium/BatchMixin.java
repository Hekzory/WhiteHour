package dev.hekzory.whitehour.render.sodium;

import dev.hekzory.whitehour.render.TerrainSections;
import net.caffeinemc.mods.sodium.client.SodiumClientMod;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = DefaultChunkRenderer.class, remap = false)
abstract class BatchMixin {
    // Re-evaluate even while the camera stands still. Sodium can reuse a
    // batch indefinitely across changes to the weather or the fog option.
    @Inject(method = "prepare", at = @At("HEAD"))
    private void whitehour$prepare(ChunkRenderListIterable lists, CameraTransform camera, boolean indexed, CallbackInfo ci) {
        var view = TerrainSections.sodiumView(SodiumClientMod.options().performance.useFogOcclusion);
        if (view != null) {
            var it = lists.iterator();
            while (!TerrainSections.BACKDROP.full() && it.hasNext()) {
                ((TerrainSections.Region) it.next()).whitehour$protect(view);
            }
        }
        var it = lists.iterator();
        while (it.hasNext()) ((TerrainSections.Region) it.next()).whitehour$prepare(view);
    }
}
