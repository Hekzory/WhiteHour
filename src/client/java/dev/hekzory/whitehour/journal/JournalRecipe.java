package dev.hekzory.whitehour.journal;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import net.minecraft.world.level.Level;

/** Use the player's current recipe book so data packs can replace the layout and output count. */
record JournalRecipe(int width, int height, boolean shaped, List<ItemStack> inputs, ItemStack result) {
    static JournalRecipe find(int displayId) {
        var client = Minecraft.getInstance();
        if (displayId < 0 || client.player == null || client.level == null) return null;
        for (var group : client.player.getRecipeBook().getCollections()) {
            for (var entry : group.getRecipes()) {
                if (entry.id().index() == displayId) return resolve(entry.display(), client.level);
            }
        }
        return null;
    }

    private static JournalRecipe resolve(RecipeDisplay display, Level level) {
        int width, height;
        List<SlotDisplay> slots;
        if (display instanceof ShapedCraftingRecipeDisplay grid) {
            width = grid.width();
            height = grid.height();
            slots = grid.ingredients();
            if (slots.size() != width * height) return null;
        } else if (display instanceof ShapelessCraftingRecipeDisplay mix) {
            slots = mix.ingredients();
            width = height = slots.size() <= 4 ? 2 : 3;
        } else return null;
        if (width < 1 || width > 3 || height < 1 || height > 3 || slots.isEmpty() || slots.size() > 9) return null;

        var context = SlotDisplayContext.fromLevel(level);
        var result = display.result().resolveForFirstStack(context);
        if (result.isEmpty()) return null;
        var inputs = new ArrayList<ItemStack>(width * height);
        for (var slot : slots) {
            var stack = slot.resolveForFirstStack(context);
            if (stack.isEmpty() && !(slot instanceof SlotDisplay.Empty)) return null;
            inputs.add(stack);
        }
        while (inputs.size() < width * height) inputs.add(ItemStack.EMPTY);
        return new JournalRecipe(width, height, display instanceof ShapedCraftingRecipeDisplay, List.copyOf(inputs), result);
    }
}
