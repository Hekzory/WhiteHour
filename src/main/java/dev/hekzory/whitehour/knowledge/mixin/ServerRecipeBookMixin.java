package dev.hekzory.whitehour.knowledge.mixin;

import dev.hekzory.whitehour.knowledge.RecipeKnowledge;
import java.util.Collection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.ServerRecipeBook;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerRecipeBook.class)
abstract class ServerRecipeBookMixin {
    @Inject(method = {"addRecipes", "removeRecipes"}, at = @At("RETURN"))
    private void whitehour$recipeChange(Collection<RecipeHolder<?>> recipes, ServerPlayer player,
                                        CallbackInfoReturnable<Integer> count) {
        if (count.getReturnValueI() > 0) RecipeKnowledge.bookChanged(player, recipes);
    }
}
