package dev.hekzory.whitehour.knowledge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.hekzory.whitehour.knowledge.RecipeKnowledge;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(CraftingMenu.class)
abstract class CraftingMenuMixin {
    // InventoryMenu uses the same method. Deny before assembly so normal and quick moves see an empty slot.
    @WrapOperation(method = "slotChangedCraftingGrid", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/ResultContainer;setRecipeUsed("
                    + "Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/item/crafting/RecipeHolder;)Z"))
    private static boolean whitehour$requireKnowledge(ResultContainer result, ServerPlayer player,
                                                       RecipeHolder<?> recipe, Operation<Boolean> original) {
        return RecipeKnowledge.canCraft(player.getRecipeBook(), recipe.id())
                && original.call(result, player, recipe);
    }
}
