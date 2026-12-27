package dev.hekzory.whitehour.knowledge.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.hekzory.whitehour.knowledge.RecipeKnowledge;
import java.util.Optional;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.CrafterBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(CrafterBlock.class)
abstract class CrafterBlockMixin {
    // Filter after the vanilla cache lookup. The same inputs may become legal on the next pulse.
    @ModifyReturnValue(method = "getPotentialResults", at = @At("RETURN"))
    private static Optional<RecipeHolder<CraftingRecipe>> whitehour$requireDiscovery(
            Optional<RecipeHolder<CraftingRecipe>> recipe, ServerLevel level) {
        if (recipe.isPresent() && !RecipeKnowledge.canAutomate(level, recipe.get().id())) return Optional.empty();
        return recipe;
    }
}
