package dev.hekzory.whitehour.render.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.hekzory.whitehour.render.TerrainSections;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelRenderer.class)
abstract class TerrainMixin {
    @Unique private final ObjectArrayList<RenderSection> whitehour$draws = new ObjectArrayList<>();

    // Both direct and indirect draws pass here. Never mutate the list used
    // by mesh compilation, block entities or transparency sorting.
    @ModifyExpressionValue(method = "extractSectionDrawGroups", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;visibleSections:Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"))
    private ObjectArrayList<RenderSection> whitehour$filter(ObjectArrayList<RenderSection> sections) {
        var view = TerrainSections.current();
        if (view == null || TerrainSections.SODIUM) return sections;
        for (var section : sections) {
            if (section.getSectionMesh().getSectionDraw(ChunkSectionLayer.TRANSLUCENT) == null) continue;
            var pos = section.getRenderOrigin();
            TerrainSections.BACKDROP.include(view, pos.getX(), pos.getY(), pos.getZ());
            if (TerrainSections.BACKDROP.full()) {
                TerrainSections.count(sections.size(), 0);
                return sections;
            }
        }
        for (var section : sections) {
            var pos = section.getRenderOrigin();
            if (!TerrainSections.BACKDROP.hides(view, pos.getX(), pos.getY(), pos.getZ())) whitehour$draws.add(section);
        }
        TerrainSections.count(sections.size(), sections.size() - whitehour$draws.size());
        return whitehour$draws;
    }

    @Inject(method = "extractSectionDrawGroups", at = @At("RETURN"))
    private void whitehour$release(CallbackInfoReturnable<Integer> result) {
        whitehour$draws.clear();
    }
}
