package dev.hekzory.whitehour.worldgen.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.hekzory.whitehour.worldgen.VillageWorkshops;
import java.util.List;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement$Placer")
abstract class VillagePlacementMixin {
    @Shadow @Final private List<? super PoolElementStructurePiece> pieces;
    @Shadow @Final private RandomSource random;

    @ModifyExpressionValue(method = "tryPlacingChildren", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/level/levelgen/structure/pools/StructureTemplatePool;getShuffledTemplates(Lnet/minecraft/util/RandomSource;)Ljava/util/List;"))
    private List<StructurePoolElement> whitehour$offerWorkshop(List<StructurePoolElement> shuffled,
                                                             @Local ResourceKey<StructureTemplatePool> pool) {
        return VillageWorkshops.candidates(pool.identifier(), shuffled, pieces, random);
    }
}
